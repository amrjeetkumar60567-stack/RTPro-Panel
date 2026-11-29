package com.rt.propanel;

import android.app.ActivityManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
import android.hardware.display.DisplayManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Choreographer;
import android.view.ContextThemeWrapper;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import java.util.Locale;

/**
 * Foreground service that owns every overlay window:
 *  - floating RT bubble (drag / tap to open menu)
 *  - menu panel (switches, sliders, colours)
 *  - one full-screen, NON-touchable visual layer that draws crosshair,
 *    FOV circle and the performance HUD (touches pass through to the game).
 *
 * The class name is lower-case on purpose (requested file name aipanel.java).
 */
public class aipanel extends Service {

    public static final String ACTION_STOP = "com.rt.propanel.action.STOP";
    private static final String CHANNEL_ID = "rt_panel_overlay";
    private static final int NOTIF_ID = 1771;

    /** True while the service is alive. Read by MainActivity for its status text. */
    public static volatile boolean running = false;

    private WindowManager wm;
    private Context ui;
    private SharedPreferences sp;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean isForeground = false;

    // Windows
    private TextView bubble;
    private WindowManager.LayoutParams bubbleLp;
    private View menu;
    private VisualLayer layer;

    // Cached settings
    private boolean chOn, fovOn, hudOn;
    private int chStyle, chSize, chThick, chColor;
    private int fovR, fovThick, fovColor;

    // HUD measurement state
    private Choreographer.FrameCallback frameCb;
    private Runnable hudTick;
    private long lastFrameNs;
    private long expectedFrameNs = 16666667L;
    private int frameCount;
    private int jankCount;
    private long tickStartMs;
    private long lastCpuMs;
    private long lastWallMs;
    private String[] hudLines;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        sp = getSharedPreferences(Ui.PREFS, MODE_PRIVATE);
        Context base = this;
        if (Build.VERSION.SDK_INT >= 30) {
            // Correct way to show overlays from a Service on Android 11+.
            DisplayManager dm = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
            Display d = dm.getDisplay(Display.DEFAULT_DISPLAY);
            base = createDisplayContext(d).createWindowContext(
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null);
        }
        ui = new ContextThemeWrapper(base, android.R.style.Theme_Material_NoActionBar);
        wm = (WindowManager) base.getSystemService(Context.WINDOW_SERVICE);
        createChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            quit();
            return START_NOT_STICKY;
        }
        if (!Settings.canDrawOverlays(this) || !sp.getBoolean(Ui.K_LOGGED_IN, false)) {
            quit();
            return START_NOT_STICKY;
        }
        // Add the visible bubble FIRST: on Android 15 an app with overlay permission
        // may only (re)start a foreground service while it shows an overlay window.
        try {
            if (bubble == null) {
                addBubble();
            }
        } catch (Exception e) {
            quit();
            return START_NOT_STICKY;
        }
        if (!isForeground) {
            try {
                goForeground();
            } catch (Exception e) {
                removeAllWindows();
                stopSelf();
                return START_NOT_STICKY;
            }
        }
        applyFeatures();
        running = true;
        return START_STICKY;
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // Rotation: keep bubble on screen, close menu (re-opens with new size), redraw center.
        if (bubble != null) {
            clampBubble();
            safeUpdate(bubble, bubbleLp);
        }
        hideMenu();
        if (layer != null) {
            layer.postInvalidate();
        }
    }

    @Override
    public void onDestroy() {
        running = false;
        stopHud();
        handler.removeCallbacksAndMessages(null);
        removeAllWindows();
        if (isForeground) {
            stopForeground(STOP_FOREGROUND_REMOVE);
            isForeground = false;
        }
        super.onDestroy();
    }

    /** Stop safely even if we were started with startForegroundService(). */
    private void quit() {
        if (!isForeground) {
            try {
                goForeground();
            } catch (Exception ignored) {
                // not allowed right now; stopping anyway
            }
        }
        removeAllWindows();
        stopSelf();
    }

    // ----------------------------------------------------------- notification

    private void createChannel() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null && nm.getNotificationChannel(CHANNEL_ID) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "RT Panel overlay",
                    NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Shown while the floating RT panel is active");
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
    }

    private void goForeground() {
        Intent open = new Intent(this, MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openPi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        Intent stop = new Intent(this, aipanel.class);
        stop.setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 1, stop,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        Notification.Action stopAction = new Notification.Action.Builder(
                Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel),
                "STOP PANEL", stopPi).build();

        Notification n = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setContentTitle("RT PRO PANEL is active")
                .setContentText("Floating panel is running. Tap to open the app.")
                .setContentIntent(openPi)
                .addAction(stopAction)
                .setOngoing(true)
                .setColor(Ui.RED)
                .build();

        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIF_ID, n);
        }
        isForeground = true;
    }

    // ---------------------------------------------------------------- windows

    private WindowManager.LayoutParams overlayParams(int w, int h, int flags) {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(w, h,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT);
        if (Build.VERSION.SDK_INT >= 30) {
            p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            p.setFitInsetsTypes(0);
        } else if (Build.VERSION.SDK_INT >= 28) {
            p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        return p;
    }

    private void safeAdd(View v, WindowManager.LayoutParams lp) {
        try {
            wm.addView(v, lp);
        } catch (Exception e) {
            // permission revoked or window already added
        }
    }

    private void safeUpdate(View v, WindowManager.LayoutParams lp) {
        if (v == null || !v.isAttachedToWindow()) {
            return;
        }
        try {
            wm.updateViewLayout(v, lp);
        } catch (Exception ignored) {
        }
    }

    private void safeRemove(View v) {
        if (v == null) {
            return;
        }
        try {
            if (v.isAttachedToWindow()) {
                wm.removeViewImmediate(v);
            }
        } catch (Exception ignored) {
        }
    }

    private void removeAllWindows() {
        safeRemove(menu);
        menu = null;
        safeRemove(layer);
        layer = null;
        safeRemove(bubble);
        bubble = null;
    }

    // ----------------------------------------------------------------- bubble

    private void addBubble() {
        int size = Ui.dp(ui, 56);
        bubble = Ui.text(ui, "RT", 18, Ui.CYAN, true);
        bubble.setGravity(Gravity.CENTER);
        bubble.setLetterSpacing(0.05f);
        bubble.setBackground(Ui.oval(ui, 0xE60A0A0F, Ui.RED, 2.5f));
        bubble.setElevation(Ui.dp(ui, 6));

        bubbleLp = overlayParams(size, size,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN);
        bubbleLp.gravity = Gravity.TOP | Gravity.START;
        bubbleLp.x = sp.getInt(Ui.K_BX, Ui.dp(ui, 12));
        bubbleLp.y = sp.getInt(Ui.K_BY, Ui.dp(ui, 160));
        clampBubble();

        bubble.setOnTouchListener(new BubbleTouch());
        wm.addView(bubble, bubbleLp); // let exceptions reach onStartCommand

        bubble.setScaleX(0.3f);
        bubble.setScaleY(0.3f);
        bubble.animate().scaleX(1f).scaleY(1f).setDuration(250).start();
    }

    private void clampBubble() {
        if (bubbleLp == null) {
            return;
        }
        int[] s = Ui.screenSize(wm);
        int size = bubbleLp.width;
        bubbleLp.x = Math.max(0, Math.min(bubbleLp.x, s[0] - size));
        bubbleLp.y = Math.max(0, Math.min(bubbleLp.y, s[1] - size));
    }

    private class BubbleTouch implements View.OnTouchListener {
        private int startX, startY;
        private float downX, downY;
        private boolean moved;
        private final int slop = ViewConfiguration.get(ui).getScaledTouchSlop();

        @Override
        public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    startX = bubbleLp.x;
                    startY = bubbleLp.y;
                    downX = e.getRawX();
                    downY = e.getRawY();
                    moved = false;
                    v.animate().scaleX(0.9f).scaleY(0.9f).setDuration(80).start();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    int dx = (int) (e.getRawX() - downX);
                    int dy = (int) (e.getRawY() - downY);
                    if (!moved && (Math.abs(dx) > slop || Math.abs(dy) > slop)) {
                        moved = true;
                    }
                    if (moved) {
                        bubbleLp.x = startX + dx;
                        bubbleLp.y = startY + dy;
                        clampBubble();
                        safeUpdate(bubble, bubbleLp);
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    v.animate().scaleX(1f).scaleY(1f).setDuration(120).start();
                    if (moved) {
                        sp.edit().putInt(Ui.K_BX, bubbleLp.x).putInt(Ui.K_BY, bubbleLp.y).apply();
                    } else {
                        v.performClick();
                        toggleMenu();
                    }
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    v.animate().scaleX(1f).scaleY(1f).setDuration(120).start();
                    return true;
                default:
                    return false;
            }
        }
    }

    // ------------------------------------------------------------------- menu

    private void toggleMenu() {
        if (menu == null) {
            showMenu();
        } else {
            hideMenu();
        }
    }

    private void showMenu() {
        if (menu != null) {
            return;
        }
        int[] s = Ui.screenSize(wm);
        int w = Math.min(s[0] - Ui.dp(ui, 24), Ui.dp(ui, 360));
        int h = Math.min(s[1] - Ui.dp(ui, 48), Ui.dp(ui, 620));
        WindowManager.LayoutParams lp = overlayParams(w, h,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN);
        lp.gravity = Gravity.CENTER;
        menu = buildMenu();
        menu.setAlpha(0f);
        menu.setScaleX(0.92f);
        menu.setScaleY(0.92f);
        safeAdd(menu, lp);
        menu.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180).start();
    }

    private void hideMenu() {
        final View m = menu;
        if (m == null) {
            return;
        }
        menu = null; // prevents double-hide / duplicate windows
        m.animate().alpha(0f).scaleX(0.92f).scaleY(0.92f).setDuration(140).withEndAction(new Runnable() {
            @Override
            public void run() {
                safeRemove(m);
            }
        }).start();
    }

    private View buildMenu() {
        LinearLayout outer = new LinearLayout(ui);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setBackground(Ui.box(ui, 0xEB0B0B10, Ui.RED, 18, 1.5f));
        int p = Ui.dp(ui, 14);
        outer.setPadding(p, p, p, p);

        // Header
        LinearLayout header = new LinearLayout(ui);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = Ui.text(ui, "RT PRO PANEL", 17, Ui.CYAN, true);
        title.setLetterSpacing(0.12f);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView vip = Ui.text(ui, "VIP", 11, Ui.RED, true);
        vip.setBackground(Ui.box(ui, 0x26FF1744, Ui.RED, 10, 1));
        int vp = Ui.dp(ui, 6);
        vip.setPadding(vp + 2, vp / 2, vp + 2, vp / 2);
        header.addView(vip);
        TextView close = Ui.text(ui, "✕", 20, Ui.TEXT, true);
        close.setGravity(Gravity.CENTER);
        int cs = Ui.dp(ui, 44);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(cs, cs);
        clp.leftMargin = Ui.dp(ui, 6);
        header.addView(close, clp);
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideMenu();
            }
        });
        outer.addView(header);

        View line = new View(ui);
        line.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Ui.RED, Ui.CYAN}));
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-1, Ui.dp(ui, 2));
        llp.topMargin = Ui.dp(ui, 6);
        llp.bottomMargin = Ui.dp(ui, 6);
        outer.addView(line, llp);

        ScrollView sv = new ScrollView(ui);
        sv.setVerticalScrollBarEnabled(true);
        sv.setScrollbarFadingEnabled(false);
        LinearLayout c = new LinearLayout(ui);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(0, 0, Ui.dp(ui, 6), Ui.dp(ui, 6));
        sv.addView(c, new ScrollView.LayoutParams(-1, -2));
        outer.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));

        // Crosshair
        c.addView(section("CROSSHAIR"));
        c.addView(switchRow("Crosshair", Ui.K_CH_ON));
        c.addView(cycleRow("Style", Ui.K_CH_STYLE, Ui.D_CH_STYLE, Ui.CH_STYLES));
        c.addView(sliderRow("Size", Ui.K_CH_SIZE, 8, 120, Ui.D_CH_SIZE));
        c.addView(sliderRow("Thickness", Ui.K_CH_THICK, 1, 10, Ui.D_CH_THICK));
        c.addView(colorRow("Color", Ui.K_CH_COLOR, Ui.D_CH_COLOR));

        // FOV
        c.addView(section("FOV CIRCLE"));
        c.addView(switchRow("FOV circle", Ui.K_FOV_ON));
        c.addView(sliderRow("Radius", Ui.K_FOV_R, 30, 400, Ui.D_FOV_R));
        c.addView(sliderRow("Thickness", Ui.K_FOV_THICK, 1, 8, Ui.D_FOV_THICK));
        c.addView(colorRow("Color", Ui.K_FOV_COLOR, Ui.D_FOV_COLOR));

        // HUD
        c.addView(section("PERFORMANCE HUD"));
        c.addView(switchRow("Show HUD", Ui.K_HUD_ON));
        c.addView(note("Shows real phone metrics (refresh rate, RAM, battery temp, thermal) "
                + "and this app's own UI speed. Game FPS / ping are NOT shown because the game "
                + "does not share them."));

        // Training
        c.addView(section("AIM TRAINING"));
        c.addView(actionRow("Open aim trainer", Ui.CYAN, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideMenu();
                try {
                    Intent i = new Intent(aipanel.this, TrainingActivity.class);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                } catch (Exception ignored) {
                }
            }
        }));

        // Panel
        c.addView(section("PANEL"));
        c.addView(actionRow("Reset button position", Ui.MUTED, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (bubbleLp != null) {
                    bubbleLp.x = Ui.dp(ui, 12);
                    bubbleLp.y = Ui.dp(ui, 160);
                    clampBubble();
                    safeUpdate(bubble, bubbleLp);
                    sp.edit().putInt(Ui.K_BX, bubbleLp.x).putInt(Ui.K_BY, bubbleLp.y).apply();
                }
            }
        }));
        c.addView(actionRow("Close panel", Ui.RED, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                stopSelf();
            }
        }));
        c.addView(note("Overlay only • does not read or modify any game"));

        return outer;
    }

    private TextView section(String s) {
        TextView t = Ui.text(ui, s, 12, Ui.RED, true);
        t.setLetterSpacing(0.2f);
        t.setPadding(0, Ui.dp(ui, 14), 0, Ui.dp(ui, 4));
        return t;
    }

    private TextView note(String s) {
        TextView t = Ui.text(ui, s, 11, Ui.MUTED, false);
        t.setLineSpacing(0, 1.15f);
        t.setPadding(0, Ui.dp(ui, 4), 0, Ui.dp(ui, 4));
        return t;
    }

    private View switchRow(String label, final String key) {
        LinearLayout row = new LinearLayout(ui);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(Ui.dp(ui, 44));
        row.addView(Ui.text(ui, label, 14, Ui.TEXT, false), new LinearLayout.LayoutParams(0, -2, 1f));
        Switch s = Ui.toggle(ui);
        s.setChecked(sp.getBoolean(key, false));
        s.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean checked) {
                sp.edit().putBoolean(key, checked).apply();
                applyFeatures();
            }
        });
        row.addView(s);
        return row;
    }

    private View sliderRow(String label, final String key, int min, int max, int def) {
        LinearLayout box = new LinearLayout(ui);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, Ui.dp(ui, 4), 0, Ui.dp(ui, 4));
        LinearLayout top = new LinearLayout(ui);
        top.addView(Ui.text(ui, label, 13, Ui.TEXT, false), new LinearLayout.LayoutParams(0, -2, 1f));
        int value = sp.getInt(key, def);
        final TextView val = Ui.text(ui, value + " dp", 13, Ui.CYAN, true);
        top.addView(val);
        box.addView(top);
        SeekBar sb = Ui.slider(ui, min, max, value);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                val.setText(progress + " dp");
                if (fromUser) {
                    sp.edit().putInt(key, progress).apply();
                    refreshVisuals();
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                sp.edit().putInt(key, seekBar.getProgress()).apply();
                refreshVisuals();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Ui.dp(ui, 36));
        box.addView(sb, lp);
        return box;
    }

    private View colorRow(String label, final String key, int def) {
        LinearLayout row = new LinearLayout(ui);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(ui, 4), 0, Ui.dp(ui, 4));
        row.addView(Ui.text(ui, label, 13, Ui.TEXT, false), new LinearLayout.LayoutParams(0, -2, 1f));
        final View[] dots = new View[Ui.PALETTE.length];
        final int selected = sp.getInt(key, def);
        int size = Ui.dp(ui, 28);
        for (int i = 0; i < Ui.PALETTE.length; i++) {
            final int idx = i;
            View d = new View(ui);
            d.setBackground(Ui.oval(ui, Ui.PALETTE[i], i == selected ? 0xFFFFFFFF : 0x66000000,
                    i == selected ? 3f : 1f));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
            lp.leftMargin = Ui.dp(ui, 6);
            row.addView(d, lp);
            dots[i] = d;
            d.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    sp.edit().putInt(key, idx).apply();
                    for (int j = 0; j < dots.length; j++) {
                        dots[j].setBackground(Ui.oval(ui, Ui.PALETTE[j],
                                j == idx ? 0xFFFFFFFF : 0x66000000, j == idx ? 3f : 1f));
                    }
                    refreshVisuals();
                }
            });
        }
        return row;
    }

    private View cycleRow(String label, final String key, int def, final String[] options) {
        LinearLayout row = new LinearLayout(ui);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(Ui.dp(ui, 44));
        row.addView(Ui.text(ui, label, 13, Ui.TEXT, false), new LinearLayout.LayoutParams(0, -2, 1f));
        int cur = sp.getInt(key, def);
        if (cur < 0 || cur >= options.length) {
            cur = 0;
        }
        final TextView btn = Ui.text(ui, options[cur] + "  ›", 13, Ui.CYAN, true);
        btn.setBackground(Ui.box(ui, 0x1A00E5FF, Ui.CYAN, 10, 1));
        int bp = Ui.dp(ui, 10);
        btn.setPadding(bp, bp / 2 + 2, bp, bp / 2 + 2);
        btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                int next = (sp.getInt(key, 0) + 1) % options.length;
                sp.edit().putInt(key, next).apply();
                btn.setText(options[next] + "  ›");
                refreshVisuals();
            }
        });
        row.addView(btn);
        return row;
    }

    private View actionRow(String label, int color, View.OnClickListener l) {
        TextView t = Ui.text(ui, label, 14, color, true);
        t.setGravity(Gravity.CENTER);
        t.setAllCaps(true);
        t.setBackground(Ui.box(ui, 0x1A000000 | (color & 0x00FFFFFF), color, 12, 1.2f));
        t.setMinHeight(Ui.dp(ui, 44));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dp(ui, 6);
        t.setLayoutParams(lp);
        t.setOnClickListener(l);
        return t;
    }

    // --------------------------------------------------------------- features

    private void loadSettings() {
        chOn = sp.getBoolean(Ui.K_CH_ON, false);
        chStyle = sp.getInt(Ui.K_CH_STYLE, Ui.D_CH_STYLE);
        chSize = sp.getInt(Ui.K_CH_SIZE, Ui.D_CH_SIZE);
        chThick = sp.getInt(Ui.K_CH_THICK, Ui.D_CH_THICK);
        chColor = Ui.paletteColor(sp.getInt(Ui.K_CH_COLOR, Ui.D_CH_COLOR));
        fovOn = sp.getBoolean(Ui.K_FOV_ON, false);
        fovR = sp.getInt(Ui.K_FOV_R, Ui.D_FOV_R);
        fovThick = sp.getInt(Ui.K_FOV_THICK, Ui.D_FOV_THICK);
        fovColor = Ui.paletteColor(sp.getInt(Ui.K_FOV_COLOR, Ui.D_FOV_COLOR));
        hudOn = sp.getBoolean(Ui.K_HUD_ON, false);
    }

    /** Adds/removes the visual layer and HUD to match saved switches. Safe to call repeatedly. */
    private void applyFeatures() {
        loadSettings();
        boolean need = chOn || fovOn || hudOn;
        if (need && layer == null) {
            layer = new VisualLayer(ui);
            WindowManager.LayoutParams lp = overlayParams(
                    WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);
            // Android 12+ only lets touches pass through another app's overlay
            // when its opacity is <= 0.8. This keeps the game fully playable.
            lp.alpha = 0.8f;
            safeAdd(layer, lp);
            // Keep bubble/menu above the visual layer.
            if (bubble != null && bubble.isAttachedToWindow()) {
                safeRemove(bubble);
                safeAdd(bubble, bubbleLp);
            }
            // The menu is re-stacked after the current click finishes (we may be inside its callback).
            final View m = menu;
            if (m != null) {
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (m == menu && m.isAttachedToWindow()) {
                            WindowManager.LayoutParams mlp = (WindowManager.LayoutParams) m.getLayoutParams();
                            safeRemove(m);
                            safeAdd(m, mlp);
                        }
                    }
                });
            }
        } else if (!need && layer != null) {
            safeRemove(layer);
            layer = null;
        }
        if (hudOn) {
            startHud();
        } else {
            stopHud();
        }
        if (layer != null) {
            layer.invalidate();
        }
    }

    private void refreshVisuals() {
        loadSettings();
        if (layer != null) {
            layer.invalidate();
        }
    }

    // -------------------------------------------------------------------- HUD

    private void startHud() {
        if (hudTick != null) {
            return;
        }
        lastFrameNs = 0;
        frameCount = 0;
        jankCount = 0;
        tickStartMs = SystemClock.elapsedRealtime();
        lastWallMs = tickStartMs;
        lastCpuMs = Process.getElapsedCpuTime();
        hudLines = new String[]{"DEVICE", "measuring..."};

        frameCb = new Choreographer.FrameCallback() {
            @Override
            public void doFrame(long frameTimeNanos) {
                if (lastFrameNs != 0) {
                    long d = frameTimeNanos - lastFrameNs;
                    frameCount++;
                    if (d > expectedFrameNs * 3 / 2) {
                        jankCount++;
                    }
                }
                lastFrameNs = frameTimeNanos;
                if (frameCb != null) {
                    Choreographer.getInstance().postFrameCallback(this);
                }
            }
        };
        Choreographer.getInstance().postFrameCallback(frameCb);

        hudTick = new Runnable() {
            @Override
            public void run() {
                updateHudLines();
                if (layer != null) {
                    layer.invalidate();
                }
                if (hudTick != null) {
                    handler.postDelayed(this, 1000);
                }
            }
        };
        handler.postDelayed(hudTick, 1000);
    }

    private void stopHud() {
        if (hudTick != null) {
            handler.removeCallbacks(hudTick);
            hudTick = null;
        }
        if (frameCb != null) {
            Choreographer.getInstance().removeFrameCallback(frameCb);
            frameCb = null;
        }
        hudLines = null;
    }

    private void updateHudLines() {
        long nowMs = SystemClock.elapsedRealtime();

        // Display refresh rate (real, from the system)
        float hz = 0f, maxHz = 0f;
        try {
            DisplayManager dm = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
            Display d = dm.getDisplay(Display.DEFAULT_DISPLAY);
            hz = d.getRefreshRate();
            maxHz = hz;
            Display.Mode[] modes = d.getSupportedModes();
            for (int i = 0; i < modes.length; i++) {
                maxHz = Math.max(maxHz, modes[i].getRefreshRate());
            }
        } catch (Exception ignored) {
        }
        if (hz > 1f) {
            expectedFrameNs = (long) (1000000000L / hz);
        }

        // RAM
        float availGb = 0f, totalGb = 0f;
        try {
            ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            availGb = mi.availMem / 1073741824f;
            totalGb = mi.totalMem / 1073741824f;
        } catch (Exception ignored) {
        }

        // Battery
        float temp = -1f;
        int level = -1;
        try {
            Intent b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (b != null) {
                int t = b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1);
                if (t > 0) {
                    temp = t / 10f;
                }
                int lv = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int sc = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                if (lv >= 0 && sc > 0) {
                    level = lv * 100 / sc;
                }
            }
        } catch (Exception ignored) {
        }

        // Thermal status
        String thermal = "n/a";
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
                thermal = thermalName(pm.getCurrentThermalStatus());
            } catch (Exception ignored) {
            }
        }

        // This app's own UI thread frame rate + CPU
        long elapsed = Math.max(1, nowMs - tickStartMs);
        float uiFps = frameCount * 1000f / elapsed;
        int janks = jankCount;
        frameCount = 0;
        jankCount = 0;
        tickStartMs = nowMs;

        long cpuMs = Process.getElapsedCpuTime();
        long wall = Math.max(1, nowMs - lastWallMs);
        int cores = Math.max(1, Runtime.getRuntime().availableProcessors());
        float cpuPct = (cpuMs - lastCpuMs) * 100f / wall / cores;
        lastCpuMs = cpuMs;
        lastWallMs = nowMs;

        hudLines = new String[]{
                "DEVICE",
                String.format(Locale.US, "Display  %.0f Hz (max %.0f)", hz, maxHz),
                String.format(Locale.US, "RAM free %.1f / %.1f GB", availGb, totalGb),
                temp > 0 ? String.format(Locale.US, "Battery  %.1f°C  %d%%", temp, level)
                        : "Battery  n/a",
                "Thermal  " + thermal,
                "RT APP (this overlay)",
                String.format(Locale.US, "UI  %.0f fps  jank %d", uiFps, janks),
                String.format(Locale.US, "CPU %.1f%%", cpuPct),
                "GAME",
                "FPS / ping: not available",
                "(game does not share it)"
        };
    }

    private static String thermalName(int s) {
        switch (s) {
            case 0: return "NONE";
            case 1: return "LIGHT";
            case 2: return "MODERATE";
            case 3: return "SEVERE";
            case 4: return "CRITICAL";
            case 5: return "EMERGENCY";
            case 6: return "SHUTDOWN";
            default: return "n/a";
        }
    }

    // ------------------------------------------------------- visual layer view

    /** Full-screen, non-touchable view drawing crosshair, FOV circle and HUD. */
    private class VisualLayer extends View {
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint outline = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint hudBg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint hudBorder = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int[] loc = new int[2];
        private final RectF rect = new RectF();

        VisualLayer(Context c) {
            super(c);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            outline.setStyle(Paint.Style.STROKE);
            outline.setStrokeCap(Paint.Cap.ROUND);
            outline.setColor(0x99000000);
            fill.setStyle(Paint.Style.FILL);
            text.setTypeface(Typeface.MONOSPACE);
            text.setTextSize(Ui.dpf(c, 11));
            hudBg.setColor(0xB3000000);
            hudBorder.setStyle(Paint.Style.STROKE);
            hudBorder.setStrokeWidth(Ui.dpf(c, 1));
            hudBorder.setColor(Ui.RED);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            // Real screen centre, even if the window is offset by bars/cutouts.
            getLocationOnScreen(loc);
            int[] scr = Ui.screenSize(wm);
            float cx = scr[0] / 2f - loc[0];
            float cy = scr[1] / 2f - loc[1];

            if (fovOn) {
                stroke.setColor(fovColor);
                stroke.setStrokeWidth(Ui.dpf(getContext(), fovThick));
                canvas.drawCircle(cx, cy, Ui.dpf(getContext(), fovR), stroke);
            }
            if (chOn) {
                drawCrosshair(canvas, cx, cy);
            }
            String[] lines = hudLines;
            if (hudOn && lines != null) {
                drawHud(canvas, Ui.dpf(getContext(), 10) - loc[0], Ui.dpf(getContext(), 44) - loc[1], lines);
            }
        }

        private void drawCrosshair(Canvas c, float cx, float cy) {
            float half = Ui.dpf(getContext(), chSize) / 2f;
            float t = Ui.dpf(getContext(), chThick);
            float gap = Math.max(t * 1.5f, half * 0.28f);
            stroke.setColor(chColor);
            stroke.setStrokeWidth(t);
            outline.setStrokeWidth(t + Ui.dpf(getContext(), 2));
            float dotR = Math.max(t * 1.1f, Ui.dpf(getContext(), 2));

            switch (chStyle) {
                case 1: // dot
                    dot(c, cx, cy, dotR);
                    break;
                case 2: // cross + dot
                    cross(c, cx, cy, half, gap, true);
                    dot(c, cx, cy, dotR);
                    break;
                case 3: // circle + dot
                    c.drawCircle(cx, cy, half * 0.7f, outline);
                    c.drawCircle(cx, cy, half * 0.7f, stroke);
                    dot(c, cx, cy, dotR);
                    break;
                case 4: // T-shape
                    line(c, cx - half, cy, cx - gap, cy);
                    line(c, cx + gap, cy, cx + half, cy);
                    line(c, cx, cy + gap, cx, cy + half);
                    dot(c, cx, cy, dotR);
                    break;
                default: // cross
                    cross(c, cx, cy, half, gap, true);
                    break;
            }
        }

        private void cross(Canvas c, float cx, float cy, float half, float gap, boolean top) {
            line(c, cx - half, cy, cx - gap, cy);
            line(c, cx + gap, cy, cx + half, cy);
            line(c, cx, cy + gap, cx, cy + half);
            if (top) {
                line(c, cx, cy - half, cx, cy - gap);
            }
        }

        private void line(Canvas c, float x1, float y1, float x2, float y2) {
            c.drawLine(x1, y1, x2, y2, outline);
            c.drawLine(x1, y1, x2, y2, stroke);
        }

        private void dot(Canvas c, float cx, float cy, float r) {
            fill.setColor(0x99000000);
            c.drawCircle(cx, cy, r + Ui.dpf(getContext(), 1), fill);
            fill.setColor(chColor);
            c.drawCircle(cx, cy, r, fill);
        }

        private void drawHud(Canvas c, float x, float y, String[] lines) {
            float pad = Ui.dpf(getContext(), 8);
            float lh = text.getTextSize() * 1.35f;
            float w = 0;
            for (int i = 0; i < lines.length; i++) {
                w = Math.max(w, text.measureText(lines[i]));
            }
            rect.set(x, y, x + w + pad * 2, y + lh * lines.length + pad * 2);
            float r = Ui.dpf(getContext(), 10);
            c.drawRoundRect(rect, r, r, hudBg);
            c.drawRoundRect(rect, r, r, hudBorder);
            float ty = y + pad + text.getTextSize();
            for (int i = 0; i < lines.length; i++) {
                String s = lines[i];
                boolean header = "DEVICE".equals(s) || "GAME".equals(s) || s.startsWith("RT APP");
                text.setColor("GAME".equals(s) ? Ui.RED : (header ? Ui.CYAN : Ui.TEXT));
                text.setFakeBoldText(header);
                c.drawText(s, x + pad, ty, text);
                ty += lh;
            }
        }
    }
}
