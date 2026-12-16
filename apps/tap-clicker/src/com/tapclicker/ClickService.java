package com.tapclicker;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * On screen:
 *   - TARGET: a small "+" circle. Drag it onto the spot to tap. It stays visible while
 *     clicking so you can see exactly where the taps land (taps pass straight through it).
 *   - CONTROL BAR: [ ▶ START / ■ STOP ] [ ✕ ]. Drag the bar to move it.
 *     ✕ closes TapClicker completely.
 *
 * Low-resource design:
 *   - Two tiny windows (target ~40 dp, bar ~150x48 dp), nothing else.
 *   - Subscribes to no accessibility events, so it never runs unless you touch it.
 *   - Taps are batched: one gesture holds up to 20 taps, so the app wakes up once per batch,
 *     not once per tap.
 *   - The batch is built once at START and reused: no memory allocated while clicking.
 *   - Nothing redraws while clicking: no counters, no animations.
 *   - No timers or threads. The next batch is sent from the "previous batch finished" callback.
 */
public class ClickService extends AccessibilityService {

    static final String PREFS = "c";
    static final String KEY_MS = "ms";
    static final int DEFAULT_MS = 20;    // 50 taps/sec
    static final int MIN_MS = 2;
    static final int MAX_MS = 2000;

    private WindowManager wm;
    private TextView target, startStop, close;
    private LinearLayout bar;
    private WindowManager.LayoutParams targetLp, barLp;
    private GradientDrawable startBg, stopBg;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private boolean running;
    private GestureDescription batch;
    private long batchMs;                 // how long one batch of taps takes

    /*
     * The tap loop. It must never silently die, so it doesn't trust Android completely:
     *   - "batch finished" -> send the next batch at once
     *   - "batch cancelled" (your finger touched the screen, a popup, etc.) -> retry in 0.3 s
     *   - Android refused the batch -> retry in 0.5 s
     *   - no answer at all within batch time + 1 s (some phones drop it) -> send anyway
     * Two callback objects take turns so an answer about an old batch is ignored instead of
     * starting a second loop. Nothing here allocates memory.
     */
    private final Loop loopA = new Loop(), loopB = new Loop();
    private Loop current;

    private final class Loop extends GestureResultCallback {
        @Override public void onCompleted(GestureDescription g) {
            if (this == current && running) send();
        }
        @Override public void onCancelled(GestureDescription g) {
            if (this == current && running) retry(300);
        }
    }

    private final Runnable kick = new Runnable() {
        @Override public void run() { if (running) send(); }
    };

    private void send() {
        handler.removeCallbacks(kick);
        current = (current == loopA) ? loopB : loopA;
        if (dispatchGesture(batch, current, null)) {
            handler.postDelayed(kick, batchMs + 1000);   // watchdog
        } else {
            handler.postDelayed(kick, 500);
        }
    }

    private void retry(long delayMs) {
        handler.removeCallbacks(kick);
        handler.postDelayed(kick, delayMs);
    }

    @Override protected void onServiceConnected() {
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        DisplayMetrics dm = getResources().getDisplayMetrics();
        float d = dm.density;

        // --- Target: high-contrast ring with a "+" in the middle (the exact tap point).
        GradientDrawable ring = rounded(0x55FF1744, 999 * d);
        ring.setStroke((int) (3 * d), 0xFFFFEA00);
        target = label("+", 22, ring);
        target.setTypeface(Typeface.DEFAULT_BOLD);
        int ts = (int) (40 * d);
        targetLp = params(ts, ts, dm.widthPixels / 2 - ts / 2, dm.heightPixels / 2 - ts / 2);
        target.setOnTouchListener(new Mover(target, targetLp) {
            @Override void onTap(View v) { }
        });

        // --- Control bar: START/STOP and CLOSE.
        startBg = rounded(0xEE00A152, 24 * d);
        stopBg = rounded(0xEED50000, 24 * d);
        startStop = label("", 16, startBg);
        startStop.setTypeface(Typeface.DEFAULT_BOLD);
        close = label("\u2715", 18, rounded(0xEE424242, 24 * d));

        bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        int h = (int) (48 * d);
        LinearLayout.LayoutParams ssLp = new LinearLayout.LayoutParams((int) (110 * d), h);
        LinearLayout.LayoutParams clLp = new LinearLayout.LayoutParams(h, h);
        clLp.leftMargin = (int) (6 * d);
        bar.addView(startStop, ssLp);
        bar.addView(close, clLp);
        barLp = params(WindowManager.LayoutParams.WRAP_CONTENT, h, (int) (12 * d), (int) (120 * d));

        startStop.setOnTouchListener(new Mover(bar, barLp) {
            @Override void onTap(View v) { if (!wasRunning) start(); }
        });
        close.setOnTouchListener(new Mover(bar, barLp) {
            @Override void onTap(View v) { disableSelf(); }   // fully off: everything disappears
        });

        updateStartStop();
        wm.addView(target, targetLp);
        wm.addView(bar, barLp);

        // Stop if the screen turns off, so it never taps away in your pocket.
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenOff, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(screenOff, f);
    }

    private final BroadcastReceiver screenOff = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { stop(); }
    };

    private static GradientDrawable rounded(int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radius);
        return g;
    }

    private TextView label(String text, int sp, GradientDrawable bg) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(sp);
        t.setTextColor(Color.WHITE);
        t.setGravity(Gravity.CENTER);
        t.setBackground(bg);
        return t;
    }

    private WindowManager.LayoutParams params(int w, int h, int x, int y) {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                w, h,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        lp.x = x;
        lp.y = y;
        return lp;
    }

    private void updateStartStop() {
        startStop.setBackground(running ? stopBg : startBg);
        startStop.setText(running ? "\u25A0 STOP" : "\u25B6 START");
    }

    private void start() {
        int ms = getSharedPreferences(PREFS, MODE_PRIVATE).getInt(KEY_MS, DEFAULT_MS);
        if (ms < MIN_MS) ms = MIN_MS;
        if (ms > MAX_MS) ms = MAX_MS;
        long hold = Math.max(1, ms / 2);   // finger-down time per tap; the rest is the gap

        // Tap point = center of the target.
        int[] loc = new int[2];
        target.getLocationOnScreen(loc);
        Path p = new Path();
        p.moveTo(loc[0] + target.getWidth() / 2f, loc[1] + target.getHeight() / 2f);

        int n = GestureDescription.getMaxStrokeCount();   // 10 or 20 depending on Android version
        GestureDescription.Builder b = new GestureDescription.Builder();
        for (int i = 0; i < n; i++) {
            b.addStroke(new GestureDescription.StrokeDescription(p, (long) i * ms, hold));
        }
        batch = b.build();
        batchMs = (long) (n - 1) * ms + hold;

        // Taps must pass through the target to the game underneath; it stays visible.
        targetLp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        wm.updateViewLayout(target, targetLp);

        running = true;
        updateStartStop();
        send();
    }

    private void stop() {
        running = false;
        current = null;
        handler.removeCallbacks(kick);
        if (target != null) {
            targetLp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            wm.updateViewLayout(target, targetLp);
            updateStartStop();
        }
    }

    /** Drag moves the window; a short tap calls onTap. Touching the bar stops clicking. */
    private abstract class Mover implements View.OnTouchListener {
        private final View window;
        private final WindowManager.LayoutParams lp;
        private float downX, downY;
        private int startX, startY;
        private boolean moved;
        boolean wasRunning;

        Mover(View window, WindowManager.LayoutParams lp) {
            this.window = window;
            this.lp = lp;
        }

        abstract void onTap(View v);

        @Override public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX(); downY = e.getRawY();
                    startX = lp.x; startY = lp.y;
                    moved = false;
                    // Stop right away on touch so the clicker never fights your finger.
                    wasRunning = running;
                    if (running) stop();
                    v.setAlpha(0.6f);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                    if (!moved && dx * dx + dy * dy < 400) return true;   // 20 px slop
                    moved = true;
                    lp.x = startX + (int) dx;
                    lp.y = startY + (int) dy;
                    wm.updateViewLayout(window, lp);
                    return true;
                case MotionEvent.ACTION_UP:
                    v.setAlpha(1f);
                    if (!moved) onTap(v);
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    v.setAlpha(1f);
                    return true;
            }
            return false;
        }
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) { }

    @Override public void onInterrupt() { stop(); }

    @Override public void onDestroy() {
        stop();
        if (wm != null && bar != null) {
            unregisterReceiver(screenOff);
            wm.removeView(bar);
            wm.removeView(target);
            bar = null;
            target = null;
        }
        super.onDestroy();
    }
}
