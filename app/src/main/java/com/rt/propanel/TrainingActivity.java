package com.rt.propanel;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;
import java.util.Random;

/**
 * Independent aim / reaction trainer. Tap the targets as fast and as
 * accurately as possible. Stats are stored per difficulty + duration.
 */
public class TrainingActivity extends Activity {

    private static final String[] DIFFS = {"EASY", "NORMAL", "HARD"};
    private static final int[] DIFF_RADIUS_DP = {40, 28, 18};
    private static final int[] DURATIONS = {30, 60};

    private SharedPreferences sp;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private TextView tvTime, tvHits, tvAcc, tvReact, tvBest;
    private Button btnDiff, btnDur, btnStart;
    private TargetView arena;

    private int diff = 1;
    private int durIdx = 0;
    private boolean running;
    private long endAt;
    private int hits, misses;
    private long reactSum;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!running) {
                return;
            }
            long left = endAt - SystemClock.uptimeMillis();
            if (left <= 0) {
                tvTime.setText("0.0s");
                finishSession(true);
            } else {
                tvTime.setText(String.format(Locale.US, "%.1fs", left / 1000f));
                handler.postDelayed(this, 100);
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Ui.edgeToEdge(this);
        sp = getSharedPreferences(Ui.PREFS, MODE_PRIVATE);
        diff = Math.max(0, Math.min(2, sp.getInt("tr_diff", 1)));
        durIdx = Math.max(0, Math.min(1, sp.getInt("tr_dur", 0)));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        setContentView(root);
        Ui.padForSystemBars(root, Ui.dp(this, 12));

        // Header
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = Ui.text(this, "‹", 30, Ui.TEXT, true);
        back.setGravity(Gravity.CENTER);
        int bs = Ui.dp(this, 44);
        header.addView(back, new LinearLayout.LayoutParams(bs, bs));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        TextView title = Ui.text(this, "AIM TRAINING", 20, Ui.CYAN, true);
        title.setLetterSpacing(0.15f);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        root.addView(header);

        // Stats row
        LinearLayout stats = new LinearLayout(this);
        stats.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        tvTime = statBox(stats, "TIME");
        tvHits = statBox(stats, "HITS");
        tvAcc = statBox(stats, "ACCURACY");
        tvReact = statBox(stats, "AVG MS");
        root.addView(stats);

        // Arena
        arena = new TargetView(this);
        arena.setListener(new TargetView.Listener() {
            @Override
            public void onHit(long reactionMs) {
                handleHit(reactionMs);
            }

            @Override
            public void onMiss() {
                handleMiss();
            }
        });
        arena.setBackground(Ui.box(this, 0xFF0D0D12, 0x55FF1744, 16, 1));
        root.addView(arena, new LinearLayout.LayoutParams(-1, 0, 1f));

        // Controls
        LinearLayout controls = new LinearLayout(this);
        controls.setPadding(0, Ui.dp(this, 10), 0, 0);
        btnDiff = Ui.button(this, DIFFS[diff], Ui.CYAN);
        btnDur = Ui.button(this, DURATIONS[durIdx] + "s", Ui.CYAN);
        btnStart = Ui.button(this, "Start", Ui.RED);
        controls.addView(btnDiff, weighted(0));
        controls.addView(btnDur, weighted(Ui.dp(this, 8)));
        controls.addView(btnStart, weighted(Ui.dp(this, 8)));
        root.addView(controls);

        tvBest = Ui.text(this, "", 12, Ui.MUTED, false);
        tvBest.setGravity(Gravity.CENTER);
        tvBest.setPadding(0, Ui.dp(this, 10), 0, 0);
        root.addView(tvBest, new LinearLayout.LayoutParams(-1, -2));

        btnDiff.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (running) {
                    return;
                }
                diff = (diff + 1) % DIFFS.length;
                btnDiff.setText(DIFFS[diff]);
                sp.edit().putInt("tr_diff", diff).apply();
                showBest();
            }
        });
        btnDur.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (running) {
                    return;
                }
                durIdx = (durIdx + 1) % DURATIONS.length;
                btnDur.setText(DURATIONS[durIdx] + "s");
                sp.edit().putInt("tr_dur", durIdx).apply();
                resetStats();
                showBest();
            }
        });
        btnStart.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (running) {
                    finishSession(false);
                } else {
                    startSession();
                }
            }
        });

        resetStats();
        showBest();
    }

    private LinearLayout.LayoutParams weighted(int leftMargin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        lp.leftMargin = leftMargin;
        return lp;
    }

    private TextView statBox(LinearLayout parent, String label) {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setGravity(Gravity.CENTER);
        b.setBackground(Ui.box(this, Ui.GLASS, Ui.GLASS_STROKE, 12, 1));
        int p = Ui.dp(this, 8);
        b.setPadding(p, p, p, p);
        TextView l = Ui.text(this, label, 10, Ui.MUTED, true);
        l.setSingleLine(true);
        b.addView(l);
        TextView v = Ui.text(this, "-", 18, Ui.TEXT, true);
        v.setSingleLine(true);
        b.addView(v);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        if (parent.getChildCount() > 0) {
            lp.leftMargin = Ui.dp(this, 6);
        }
        parent.addView(b, lp);
        return v;
    }

    private String key(String name) {
        return "tr_" + name + "_" + diff + "_" + DURATIONS[durIdx];
    }

    private void resetStats() {
        hits = 0;
        misses = 0;
        reactSum = 0;
        tvTime.setText(DURATIONS[durIdx] + ".0s");
        updateStats();
    }

    private void updateStats() {
        tvHits.setText(String.valueOf(hits));
        int total = hits + misses;
        tvAcc.setText(total == 0 ? "-" : (hits * 100 / total) + "%");
        tvReact.setText(hits == 0 ? "-" : String.valueOf(reactSum / hits));
    }

    private void showBest() {
        int bestHits = sp.getInt(key("hits"), 0);
        int bestAcc = sp.getInt(key("acc"), 0);
        long bestReact = sp.getLong(key("react"), 0);
        int sessions = sp.getInt("tr_sessions", 0);
        tvBest.setText("BEST (" + DIFFS[diff] + ", " + DURATIONS[durIdx] + "s)  •  Hits " + bestHits
                + "  •  Acc " + bestAcc + "%  •  " + (bestReact > 0 ? bestReact + " ms" : "- ms")
                + "\nTotal sessions: " + sessions);
    }

    private void startSession() {
        resetStats();
        running = true;
        btnStart.setText("Stop");
        btnDiff.setEnabled(false);
        btnDur.setEnabled(false);
        btnDiff.setAlpha(0.4f);
        btnDur.setAlpha(0.4f);
        arena.start(Ui.dpf(this, DIFF_RADIUS_DP[diff]));
        endAt = SystemClock.uptimeMillis() + DURATIONS[durIdx] * 1000L;
        handler.removeCallbacks(tick);
        handler.post(tick);
    }

    private void finishSession(boolean completed) {
        if (!running) {
            return;
        }
        running = false;
        handler.removeCallbacks(tick);
        arena.stop();
        btnStart.setText("Start");
        btnDiff.setEnabled(true);
        btnDur.setEnabled(true);
        btnDiff.setAlpha(1f);
        btnDur.setAlpha(1f);
        if (!completed) {
            return;
        }

        int total = hits + misses;
        int acc = total == 0 ? 0 : hits * 100 / total;
        long avg = hits == 0 ? 0 : reactSum / hits;

        SharedPreferences.Editor e = sp.edit();
        e.putInt("tr_sessions", sp.getInt("tr_sessions", 0) + 1);
        boolean record = false;
        if (hits > sp.getInt(key("hits"), 0)) {
            e.putInt(key("hits"), hits);
            record = true;
        }
        if (total >= 5 && acc > sp.getInt(key("acc"), 0)) {
            e.putInt(key("acc"), acc);
            record = true;
        }
        long prevReact = sp.getLong(key("react"), 0);
        if (hits >= 5 && (prevReact == 0 || avg < prevReact)) {
            e.putLong(key("react"), avg);
            record = true;
        }
        e.apply();
        showBest();

        if (!isFinishing()) {
            new AlertDialog.Builder(this)
                    .setTitle(record ? "NEW RECORD!" : "Session complete")
                    .setMessage("Hits: " + hits + "\nMisses: " + misses + "\nAccuracy: " + acc
                            + "%\nAverage reaction: " + (hits == 0 ? "-" : avg + " ms"))
                    .setPositiveButton("OK", null)
                    .show();
        }
    }

    private void handleHit(long reactionMs) {
        if (!running) {
            return;
        }
        hits++;
        reactSum += reactionMs;
        updateStats();
    }

    private void handleMiss() {
        if (!running) {
            return;
        }
        misses++;
        updateStats();
    }

    @Override
    protected void onPause() {
        super.onPause();
        finishSession(false); // don't count interrupted sessions
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    // ------------------------------------------------------------- arena view

    public static class TargetView extends View {

        public interface Listener {
            void onHit(long reactionMs);

            void onMiss();
        }

        private Listener listener;
        private final Random rnd = new Random();
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint grid = new Paint();
        private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean active;
        private float radius;
        private float tx, ty;
        private long spawnAt;
        private float fx, fy;
        private long flashAt;
        private boolean flashHit;

        public TargetView(Context c) {
            super(c);
            grid.setColor(0x14FFFFFF);
            grid.setStrokeWidth(1);
            txt.setColor(Ui.MUTED);
            txt.setTextAlign(Paint.Align.CENTER);
            txt.setTextSize(Ui.dpf(c, 16));
        }

        public void setListener(Listener l) {
            listener = l;
        }

        public void start(float radiusPx) {
            radius = radiusPx;
            active = true;
            spawn();
        }

        public void stop() {
            active = false;
            invalidate();
        }

        private void spawn() {
            int w = getWidth(), h = getHeight();
            if (w == 0 || h == 0) {
                post(new Runnable() {
                    @Override
                    public void run() {
                        if (active) {
                            spawn();
                        }
                    }
                });
                return;
            }
            float m = Math.min(radius * 1.3f, Math.min(w, h) / 2f - 1);
            tx = m + rnd.nextFloat() * Math.max(1, w - 2 * m);
            ty = m + rnd.nextFloat() * Math.max(1, h - 2 * m);
            spawnAt = SystemClock.uptimeMillis();
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            super.onDraw(c);
            int w = getWidth(), h = getHeight();
            float step = Ui.dpf(getContext(), 32);
            for (float x = step; x < w; x += step) {
                c.drawLine(x, 0, x, h, grid);
            }
            for (float y = step; y < h; y += step) {
                c.drawLine(0, y, w, y, grid);
            }

            long now = SystemClock.uptimeMillis();
            boolean animating = false;

            if (!active) {
                c.drawText("Press START, then tap the targets", w / 2f, h / 2f, txt);
            } else {
                float s = Math.min(1f, (now - spawnAt) / 140f);
                if (s < 1f) {
                    animating = true;
                }
                float r = radius * (0.4f + 0.6f * s);
                p.setStyle(Paint.Style.FILL);
                p.setColor(0x33FF1744);
                c.drawCircle(tx, ty, r * 1.25f, p);
                p.setColor(Ui.RED);
                c.drawCircle(tx, ty, r, p);
                p.setColor(0xFFFFFFFF);
                c.drawCircle(tx, ty, r * 0.66f, p);
                p.setColor(Ui.RED);
                c.drawCircle(tx, ty, r * 0.42f, p);
                p.setColor(Ui.CYAN);
                c.drawCircle(tx, ty, r * 0.16f, p);
            }

            long fa = now - flashAt;
            if (flashAt > 0 && fa < 260) {
                animating = true;
                float k = fa / 260f;
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Ui.dpf(getContext(), 3));
                int base = flashHit ? 0x00E676 : 0xFF1744;
                p.setColor(((int) ((1f - k) * 255) << 24) | base);
                c.drawCircle(fx, fy, Ui.dpf(getContext(), 12) + k * Ui.dpf(getContext(), 30), p);
            }
            if (animating) {
                postInvalidateOnAnimation();
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                if (active) {
                    float dx = e.getX() - tx, dy = e.getY() - ty;
                    boolean hit = dx * dx + dy * dy <= (radius * 1.1f) * (radius * 1.1f);
                    fx = e.getX();
                    fy = e.getY();
                    flashAt = SystemClock.uptimeMillis();
                    flashHit = hit;
                    if (hit) {
                        long react = SystemClock.uptimeMillis() - spawnAt;
                        if (listener != null) {
                            listener.onHit(react);
                        }
                        spawn();
                    } else {
                        if (listener != null) {
                            listener.onMiss();
                        }
                        invalidate();
                    }
                }
                performClick();
                return true;
            }
            return super.onTouchEvent(e);
        }

        @Override
        public boolean performClick() {
            return super.performClick();
        }
    }
}
