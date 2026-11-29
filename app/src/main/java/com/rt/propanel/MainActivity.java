package com.rt.propanel;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/**
 * Launcher screen: VIP key login + dashboard (permission, start/stop panel,
 * aim training, logout).
 */
public class MainActivity extends Activity {

    /*
     * Keys are checked OFFLINE on the device: we compare the SHA-256 hash of what
     * the user types with this list. The plain keys are not stored in the app.
     * Demo keys (change them! see README):
     *   RT-VIP-7K2M-Q9XA   RT-VIP-4HZD-81PW   RT-VIP-Z3NC-6TRE
     * To add your own key: put its SHA-256 (of the UPPERCASE key) here.
     */
    private static final String[] VALID_KEY_HASHES = {
            "719f104224204a187c55b233ba150db6de223f04d8e650bba7b6835af08b0bf5",
            "385d1f76bdbe5b6ce261b8a889a311c8f2c5f42f168af57a10f3d953a241b508",
            "59e47aa3a423245680e235d1d8269c8eee7eae9e76c09264f428016007229d68"
    };

    /** Your own key page (Telegram / website). Leave empty to show an info dialog instead. */
    private static final String GET_KEY_URL = "";

    private static final int REQ_NOTIF = 77;
    private static final int MAX_ATTEMPTS = 5;
    private static final long LOCK_MS = 30000L;

    private SharedPreferences sp;
    private FrameLayout root;
    private boolean onDashboard;

    private TextView tvPerm;
    private TextView tvPanel;
    private Button btnPerm;
    private Button btnStart;

    private final Runnable refreshRunnable = new Runnable() {
        @Override
        public void run() {
            refreshStatus();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Ui.edgeToEdge(this);
        sp = getSharedPreferences(Ui.PREFS, MODE_PRIVATE);

        root = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF07070A, 0xFF0C0C12, 0xFF16040A});
        root.setBackground(bg);
        setContentView(root);
        Ui.padForSystemBars(root, 0);

        if (sp.getBoolean(Ui.K_LOGGED_IN, false)) {
            showDashboard();
        } else {
            showLogin();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (onDashboard) {
            refreshStatus();
        }
    }

    @Override
    protected void onDestroy() {
        if (root != null) {
            root.removeCallbacks(refreshRunnable);
        }
        super.onDestroy();
    }

    // ------------------------------------------------------------------ LOGIN

    private void showLogin() {
        onDashboard = false;
        root.removeAllViews();

        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        root.addView(sv, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.CENTER_VERTICAL);
        int pad = Ui.dp(this, 24);
        col.setPadding(pad, pad, pad, pad);
        sv.addView(col, new ScrollView.LayoutParams(-1, -1));

        TextView logo = Ui.text(this, "RT", 40, Ui.CYAN, true);
        logo.setGravity(Gravity.CENTER);
        logo.setBackground(Ui.oval(this, 0x26FF1744, Ui.RED, 2.5f));
        int ls = Ui.dp(this, 104);
        col.addView(logo, new LinearLayout.LayoutParams(ls, ls));

        TextView title = Ui.text(this, "RT PRO PANEL", 28, Ui.TEXT, true);
        title.setLetterSpacing(0.15f);
        title.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
        tlp.topMargin = Ui.dp(this, 18);
        col.addView(title, tlp);

        TextView sub = Ui.text(this, "VIP ACCESS", 12, Ui.RED, true);
        sub.setLetterSpacing(0.45f);
        col.addView(sub);

        View line = new View(this);
        line.setBackgroundColor(Ui.CYAN);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(Ui.dp(this, 120), Ui.dp(this, 2));
        llp.topMargin = Ui.dp(this, 12);
        llp.bottomMargin = Ui.dp(this, 22);
        col.addView(line, llp);
        ObjectAnimator glow = ObjectAnimator.ofFloat(line, "alpha", 0.25f, 1f);
        glow.setDuration(900);
        glow.setRepeatMode(ValueAnimator.REVERSE);
        glow.setRepeatCount(ValueAnimator.INFINITE);
        glow.start();

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.box(this, Ui.GLASS, Ui.GLASS_STROKE, 18, 1));
        int cp = Ui.dp(this, 20);
        card.setPadding(cp, cp, cp, cp);
        col.addView(card, new LinearLayout.LayoutParams(-1, -2));

        card.addView(Ui.text(this, "ACTIVATION KEY", 12, Ui.MUTED, true));

        final EditText key = new EditText(this);
        key.setHint("RT-VIP-XXXX-XXXX");
        key.setSingleLine(true);
        key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        key.setTextColor(Ui.TEXT);
        key.setHintTextColor(0x66FFFFFF);
        key.setTypeface(Typeface.MONOSPACE);
        key.setTextSize(16);
        final GradientDrawable keyBg = Ui.box(this, 0x40000000, 0x55FFFFFF, 10, 1);
        key.setBackground(keyBg);
        int kp = Ui.dp(this, 14);
        key.setPadding(kp, kp, kp, kp);
        key.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                keyBg.setStroke(Ui.dp(MainActivity.this, hasFocus ? 1.5f : 1f),
                        hasFocus ? Ui.CYAN : 0x55FFFFFF);
            }
        });
        LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(-1, -2);
        klp.topMargin = Ui.dp(this, 8);
        card.addView(key, klp);

        final TextView status = Ui.text(this, "", 13, Ui.MUTED, false);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.topMargin = Ui.dp(this, 10);
        card.addView(status, slp);

        Button login = Ui.button(this, "Login", Ui.RED);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
        blp.topMargin = Ui.dp(this, 14);
        card.addView(login, blp);
        login.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doLogin(key, status);
            }
        });

        Button getKey = Ui.button(this, "Get Key", Ui.CYAN);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(-1, -2);
        glp.topMargin = Ui.dp(this, 10);
        card.addView(getKey, glp);
        getKey.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openGetKey();
            }
        });

        TextView note = Ui.text(this,
                "Key is checked offline on this phone. No server is contacted.", 11, Ui.MUTED, false);
        note.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, -2);
        nlp.topMargin = Ui.dp(this, 14);
        card.addView(note, nlp);

        col.setAlpha(0f);
        col.setTranslationY(Ui.dp(this, 24));
        col.animate().alpha(1f).translationY(0).setDuration(450).start();
    }

    private void doLogin(EditText keyField, TextView status) {
        long now = System.currentTimeMillis();
        long lockUntil = sp.getLong("lock_until", 0L);
        if (now < lockUntil) {
            long secs = (lockUntil - now + 999) / 1000;
            setStatus(status, "Too many wrong attempts. Try again in " + secs + "s", Ui.RED);
            shake(keyField);
            return;
        }

        String k = keyField.getText().toString().trim().toUpperCase(Locale.US);
        if (k.length() == 0) {
            setStatus(status, "Please enter your activation key", Ui.RED);
            shake(keyField);
            return;
        }

        String hash = Ui.sha256(k);
        boolean ok = false;
        for (int i = 0; i < VALID_KEY_HASHES.length; i++) {
            if (VALID_KEY_HASHES[i].equals(hash)) {
                ok = true;
                break;
            }
        }

        if (ok) {
            sp.edit()
                    .putBoolean(Ui.K_LOGGED_IN, true)
                    .putString("key_tail", k.substring(Math.max(0, k.length() - 4)))
                    .putLong("login_time", now)
                    .putInt("fail_count", 0)
                    .remove("lock_until")
                    .apply();
            setStatus(status, "ACCESS GRANTED — welcome, VIP", Ui.GREEN);
            Toast.makeText(this, "Login successful", Toast.LENGTH_SHORT).show();
            root.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (!isFinishing()) {
                        showDashboard();
                    }
                }
            }, 600);
        } else {
            int fails = sp.getInt("fail_count", 0) + 1;
            SharedPreferences.Editor e = sp.edit();
            if (fails >= MAX_ATTEMPTS) {
                e.putLong("lock_until", now + LOCK_MS).putInt("fail_count", 0);
                setStatus(status, "Invalid key. Locked for 30 seconds.", Ui.RED);
            } else {
                e.putInt("fail_count", fails);
                setStatus(status, "Invalid key (" + fails + "/" + MAX_ATTEMPTS + ")", Ui.RED);
            }
            e.apply();
            shake(keyField);
        }
    }

    private void openGetKey() {
        if (GET_KEY_URL.length() > 0) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(GET_KEY_URL)));
                return;
            } catch (Exception ignored) {
                // fall through to dialog
            }
        }
        new AlertDialog.Builder(this)
                .setTitle("Get a VIP key")
                .setMessage("Activation keys are given by the app owner.\n\n"
                        + "Contact the developer who shared this app with you to receive your key.")
                .setPositiveButton("OK", null)
                .show();
    }

    private void setStatus(TextView tv, String msg, int color) {
        tv.setText(msg);
        tv.setTextColor(color);
    }

    private void shake(View v) {
        ObjectAnimator a = ObjectAnimator.ofFloat(v, "translationX", 0, 24, -24, 14, -14, 6, -6, 0);
        a.setDuration(400);
        a.start();
    }

    // -------------------------------------------------------------- DASHBOARD

    private void showDashboard() {
        onDashboard = true;
        root.removeAllViews();

        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        root.addView(sv, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 20);
        col.setPadding(pad, pad, pad, pad);
        sv.addView(col, new ScrollView.LayoutParams(-1, -2));

        // Header
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = Ui.text(this, "RT PRO PANEL", 24, Ui.TEXT, true);
        title.setLetterSpacing(0.12f);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView chip = Ui.text(this, "VIP •••• " + sp.getString("key_tail", ""), 11, Ui.RED, true);
        chip.setBackground(Ui.box(this, 0x26FF1744, Ui.RED, 20, 1));
        int cp = Ui.dp(this, 8);
        chip.setPadding(cp + cp / 2, cp / 2, cp + cp / 2, cp / 2);
        header.addView(chip);
        col.addView(header);

        View line = new View(this);
        line.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Ui.RED, Ui.CYAN}));
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-1, Ui.dp(this, 2));
        llp.topMargin = Ui.dp(this, 12);
        llp.bottomMargin = Ui.dp(this, 16);
        col.addView(line, llp);

        // Status card
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.box(this, Ui.GLASS, Ui.GLASS_STROKE, 16, 1));
        int p = Ui.dp(this, 16);
        card.setPadding(p, p, p, p);
        card.addView(Ui.text(this, "STATUS", 12, Ui.MUTED, true));
        tvPerm = Ui.text(this, "", 15, Ui.TEXT, true);
        tvPanel = Ui.text(this, "", 15, Ui.TEXT, true);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        rlp.topMargin = Ui.dp(this, 8);
        card.addView(tvPerm, rlp);
        LinearLayout.LayoutParams rlp2 = new LinearLayout.LayoutParams(-1, -2);
        rlp2.topMargin = Ui.dp(this, 4);
        card.addView(tvPanel, rlp2);
        TextView dev = Ui.text(this, Build.MANUFACTURER + " " + Build.MODEL
                + "  •  Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")",
                12, Ui.MUTED, false);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-1, -2);
        dlp.topMargin = Ui.dp(this, 8);
        card.addView(dev, dlp);
        col.addView(card, new LinearLayout.LayoutParams(-1, -2));

        btnPerm = addDashButton(col, "Grant overlay permission", Ui.CYAN);
        btnPerm.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                requestOverlayPermission();
            }
        });

        btnStart = addDashButton(col, "Start panel", Ui.RED);
        btnStart.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (aipanel.running) {
                    stopPanel();
                } else {
                    startPanel();
                }
            }
        });

        Button train = addDashButton(col, "Aim training", Ui.CYAN);
        train.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, TrainingActivity.class));
            }
        });

        Button appSettings = addDashButton(col, "App settings (battery / permissions)", Ui.MUTED);
        appSettings.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openAppSettings();
            }
        });

        TextView tips = Ui.text(this,
                "How to use:\n"
                        + "1. Grant 'Display over other apps'.\n"
                        + "2. Tap START PANEL — a floating RT button appears.\n"
                        + "3. Open your game and tap the RT button for the menu.\n\n"
                        + "Realme tip: in App settings → Battery, choose 'Allow background "
                        + "activity' so the panel is not closed by the system.\n\n"
                        + "This app only draws on top of the screen. It does not read, "
                        + "change or connect to any game.",
                12, Ui.MUTED, false);
        tips.setLineSpacing(0, 1.2f);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, -2);
        tl.topMargin = Ui.dp(this, 18);
        col.addView(tips, tl);

        Button logout = addDashButton(col, "Logout", Ui.RED);
        logout.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("Logout")
                        .setMessage("Stop the panel and log out of VIP?")
                        .setPositiveButton("Logout", new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int which) {
                                logout();
                            }
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
            }
        });

        refreshStatus();
        askNotificationPermissionOnce();

        col.setAlpha(0f);
        col.animate().alpha(1f).setDuration(350).start();
    }

    private Button addDashButton(LinearLayout col, String label, int color) {
        Button b = Ui.button(this, label, color);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 12);
        col.addView(b, lp);
        return b;
    }

    private void refreshStatus() {
        if (!onDashboard || tvPerm == null) {
            return;
        }
        boolean perm = Settings.canDrawOverlays(this);
        tvPerm.setText(perm ? "● Overlay permission: GRANTED" : "● Overlay permission: NOT GRANTED");
        tvPerm.setTextColor(perm ? Ui.GREEN : Ui.RED);
        btnPerm.setVisibility(perm ? View.GONE : View.VISIBLE);

        boolean run = aipanel.running;
        tvPanel.setText(run ? "● Floating panel: RUNNING" : "● Floating panel: STOPPED");
        tvPanel.setTextColor(run ? Ui.CYAN : Ui.MUTED);
        btnStart.setText(run ? "Stop panel" : "Start panel");
    }

    private void requestOverlayPermission() {
        try {
            Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivity(i);
            Toast.makeText(this, "Turn ON 'Allow display over other apps', then come back",
                    Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            openAppSettings();
        }
    }

    private void openAppSettings() {
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "Could not open settings", Toast.LENGTH_SHORT).show();
        }
    }

    private void startPanel() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Give overlay permission first", Toast.LENGTH_SHORT).show();
            requestOverlayPermission();
            return;
        }
        try {
            startForegroundService(new Intent(this, aipanel.class));
            Toast.makeText(this, "Panel started — open your game", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "Could not start panel: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
        root.removeCallbacks(refreshRunnable);
        root.postDelayed(refreshRunnable, 500);
    }

    private void stopPanel() {
        stopService(new Intent(this, aipanel.class));
        root.removeCallbacks(refreshRunnable);
        root.postDelayed(refreshRunnable, 300);
    }

    private void logout() {
        stopService(new Intent(this, aipanel.class));
        sp.edit()
                .remove(Ui.K_LOGGED_IN)
                .remove("key_tail")
                .remove("login_time")
                .apply();
        Toast.makeText(this, "Logged out", Toast.LENGTH_SHORT).show();
        showLogin();
    }

    private void askNotificationPermissionOnce() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED
                && !sp.getBoolean("notif_asked", false)) {
            sp.edit().putBoolean("notif_asked", true).apply();
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, REQ_NOTIF);
        }
    }
}
