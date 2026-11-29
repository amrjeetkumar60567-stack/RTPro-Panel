package com.rt.propanel;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import java.security.MessageDigest;
import java.util.Locale;

/**
 * Shared colours, preference keys and small UI helpers.
 * All UI is built in code so the project needs no XML layouts
 * (easier to paste into Sketchware Pro).
 */
public final class Ui {

    public static final String PREFS = "rt_prefs";

    // ---- Theme ----
    public static final int BG = 0xFF07070A;
    public static final int GLASS = 0xB3141420;
    public static final int GLASS_STROKE = 0x33FFFFFF;
    public static final int RED = 0xFFFF1744;
    public static final int CYAN = 0xFF00E5FF;
    public static final int GREEN = 0xFF00E676;
    public static final int TEXT = 0xFFEDEFF5;
    public static final int MUTED = 0xFF8D95A8;

    /** Colours offered for crosshair / FOV circle. Index is saved in prefs. */
    public static final int[] PALETTE = {
            0xFFFF1744, 0xFF00E5FF, 0xFF00E676, 0xFFFFEA00, 0xFFFFFFFF, 0xFFD500F9
    };

    // ---- Preference keys + defaults (single source of truth) ----
    public static final String K_LOGGED_IN = "logged_in";
    public static final String K_CH_ON = "ch_on";
    public static final String K_CH_STYLE = "ch_style";
    public static final String K_CH_SIZE = "ch_size";
    public static final String K_CH_THICK = "ch_thick";
    public static final String K_CH_COLOR = "ch_color";
    public static final String K_FOV_ON = "fov_on";
    public static final String K_FOV_R = "fov_r";
    public static final String K_FOV_THICK = "fov_thick";
    public static final String K_FOV_COLOR = "fov_color";
    public static final String K_HUD_ON = "hud_on";
    public static final String K_BX = "bubble_x";
    public static final String K_BY = "bubble_y";

    public static final int D_CH_STYLE = 0;
    public static final int D_CH_SIZE = 36;   // dp
    public static final int D_CH_THICK = 2;   // dp
    public static final int D_CH_COLOR = 1;   // cyan
    public static final int D_FOV_R = 140;    // dp
    public static final int D_FOV_THICK = 2;  // dp
    public static final int D_FOV_COLOR = 0;  // red

    public static final String[] CH_STYLES = {"Cross", "Dot", "Cross + Dot", "Circle + Dot", "T-Shape"};

    private Ui() {
    }

    public static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                c.getResources().getDisplayMetrics()));
    }

    public static float dpf(Context c, float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                c.getResources().getDisplayMetrics());
    }

    public static GradientDrawable box(Context c, int fill, int stroke, float radiusDp, float strokeDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(c, radiusDp));
        if (strokeDp > 0) {
            g.setStroke(Math.max(1, dp(c, strokeDp)), stroke);
        }
        return g;
    }

    public static GradientDrawable oval(Context c, int fill, int stroke, float strokeDp) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(fill);
        if (strokeDp > 0) {
            g.setStroke(Math.max(1, dp(c, strokeDp)), stroke);
        }
        return g;
    }

    public static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(bold ? Typeface.create("sans-serif-condensed", Typeface.BOLD)
                : Typeface.create("sans-serif", Typeface.NORMAL));
        return t;
    }

    public static Button button(Context c, String s, int accent) {
        Button b = new Button(c);
        b.setText(s);
        b.setAllCaps(true);
        b.setTextColor(accent);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        b.setLetterSpacing(0.08f);
        int rgb = accent & 0x00FFFFFF;
        GradientDrawable base = box(c, 0x1F000000 | rgb, accent, 12, 1.5f);
        RippleDrawable ripple = new RippleDrawable(ColorStateList.valueOf(0x55000000 | rgb), base, null);
        b.setBackground(ripple);
        b.setStateListAnimator(null);
        int p = dp(c, 12);
        b.setPadding(p, p, p, p);
        b.setMinHeight(dp(c, 48));
        b.setMinimumHeight(dp(c, 48));
        return b;
    }

    public static Switch toggle(Context c) {
        Switch s = new Switch(c);
        int[][] states = new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}};
        s.setThumbTintList(new ColorStateList(states, new int[]{CYAN, 0xFF9AA0AE}));
        s.setTrackTintList(new ColorStateList(states, new int[]{0x9900E5FF, 0x55FFFFFF}));
        return s;
    }

    public static SeekBar slider(Context c, int min, int max, int value) {
        SeekBar sb = new SeekBar(c);
        sb.setMax(max);
        sb.setMin(min);
        sb.setProgress(Math.max(min, Math.min(max, value)));
        sb.setProgressTintList(ColorStateList.valueOf(RED));
        sb.setThumbTintList(ColorStateList.valueOf(CYAN));
        sb.setProgressBackgroundTintList(ColorStateList.valueOf(0x44FFFFFF));
        return sb;
    }

    public static int paletteColor(int index) {
        if (index < 0 || index >= PALETTE.length) {
            return PALETTE[0];
        }
        return PALETTE[index];
    }

    /** Full physical screen size in pixels for the current rotation. */
    public static int[] screenSize(WindowManager wm) {
        if (Build.VERSION.SDK_INT >= 30) {
            Rect r = wm.getMaximumWindowMetrics().getBounds();
            return new int[]{r.width(), r.height()};
        }
        Point p = new Point();
        wm.getDefaultDisplay().getRealSize(p);
        return new int[]{p.x, p.y};
    }

    public static String sha256(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] h = md.digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < h.length; i++) {
                sb.append(String.format(Locale.US, "%02x", h[i] & 0xff));
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** Draw behind system bars (required look on Android 15) and keep it consistent on older versions. */
    @SuppressWarnings("deprecation")
    public static void edgeToEdge(Activity a) {
        Window w = a.getWindow();
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);
        } else {
            w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
        if (Build.VERSION.SDK_INT < 35) {
            w.setStatusBarColor(Color.TRANSPARENT);
            w.setNavigationBarColor(Color.TRANSPARENT);
        }
    }

    /** Pads a view by the system bar / cutout / keyboard insets so nothing is hidden or clipped. */
    @SuppressWarnings("deprecation")
    public static void padForSystemBars(final View v, final int extraPx) {
        v.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View view, WindowInsets in) {
                int l, t, r, b;
                if (Build.VERSION.SDK_INT >= 30) {
                    android.graphics.Insets i = in.getInsets(WindowInsets.Type.systemBars()
                            | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                    l = i.left;
                    t = i.top;
                    r = i.right;
                    b = i.bottom;
                } else {
                    l = in.getSystemWindowInsetLeft();
                    t = in.getSystemWindowInsetTop();
                    r = in.getSystemWindowInsetRight();
                    b = in.getSystemWindowInsetBottom();
                }
                view.setPadding(l + extraPx, t + extraPx, r + extraPx, b + extraPx);
                return in;
            }
        });
        v.requestApplyInsets();
    }
}
