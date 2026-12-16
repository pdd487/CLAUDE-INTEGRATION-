package com.tapclicker;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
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
 *   - TARGET (yellow "+" circle): drag it onto the spot to tap. Only shown while stopped;
 *     it is removed from the screen while clicking.
 *   - BAR: [ START / STOP ] [ X ]. Plain opaque rectangles. Drag it to move it.
 *     X closes TapClicker completely.
 *
 * Speed: every tap presses FINGERS fingers on the spot at the same instant, so
 * taps per second = fingers x taps-per-finger-per-second.
 *
 * Low-resource design:
 *   - The whole app runs with graphics acceleration off (manifest), so the GPU driver is never
 *     loaded into this process. While clicking, the only thing on screen is one small static,
 *     opaque bar; nothing is ever redrawn.
 *   - Subscribes to no accessibility events, so it never runs unless you touch it.
 *   - Taps are batched (up to 20 finger-presses per system call), built once at START and
 *     reused: no memory is allocated while clicking.
 *   - No threads. One timer message per batch as a watchdog.
 */
public class ClickService extends AccessibilityService {

    static final String PREFS = "c";
    static final String KEY_MS = "ms";
    static final String KEY_FINGERS = "f";
    static final int DEFAULT_MS = 20;    // 50 taps/sec per finger
    static final int DEFAULT_FINGERS = 1;
    static final int MIN_MS = 2;
    static final int MAX_MS = 2000;
    static final int MAX_FINGERS = 10;

    private WindowManager wm;
    private TextView target, startStop, close;
    private LinearLayout bar;
    private WindowManager.LayoutParams targetLp, barLp;
    private boolean targetShown;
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

        // --- Target: ring with a "+" in the middle (the exact tap point). Only shown while
        // stopped, so its translucency costs nothing while clicking.
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setColor(0x55FF1744);
        ring.setStroke((int) (3 * d), 0xFFFFEA00);
        target = new TextView(this);
        target.setText("+");
        target.setTextSize(22);
        target.setTextColor(Color.WHITE);
        target.setTypeface(Typeface.DEFAULT_BOLD);
        target.setGravity(Gravity.CENTER);
        target.setBackground(ring);
        int ts = (int) (40 * d);
        targetLp = params(ts, ts, dm.widthPixels / 2 - ts / 2, dm.heightPixels / 2 - ts / 2,
                PixelFormat.TRANSLUCENT);
        target.setOnTouchListener(new Mover(target, targetLp) {
            @Override void onTap(View v) { }
        });

        // --- Bar: plain opaque rectangles, no rounding or transparency to blend.
        int h = (int) (44 * d);
        startStop = cell("");
        close = cell("\u2715");
        close.setBackgroundColor(0xFF424242);
        bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.addView(startStop, new LinearLayout.LayoutParams((int) (96 * d), h));
        bar.addView(close, new LinearLayout.LayoutParams(h, h));
        barLp = params(WindowManager.LayoutParams.WRAP_CONTENT, h, (int) (12 * d), (int) (120 * d),
                PixelFormat.OPAQUE);

        startStop.setOnTouchListener(new Mover(bar, barLp) {
            @Override void onTap(View v) { if (!wasRunning) start(); }
        });
        close.setOnTouchListener(new Mover(bar, barLp) {
            @Override void onTap(View v) { disableSelf(); }   // fully off: everything disappears
        });

        updateStartStop();
        showTarget(true);
        wm.addView(bar, barLp);

        // Stop if the screen turns off, so it never taps away in your pocket.
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenOff, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(screenOff, f);
    }

    private final BroadcastReceiver screenOff = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { stop(); }
    };

    private TextView cell(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(16);
        t.setTextColor(Color.WHITE);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private WindowManager.LayoutParams params(int w, int h, int x, int y, int format) {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                w, h,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                format);
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        lp.x = x;
        lp.y = y;
        return lp;
    }

    /** Adding/removing the window (not just hiding it) frees its screen buffers while clicking. */
    private void showTarget(boolean show) {
        if (show == targetShown || target == null) return;
        if (show) wm.addView(target, targetLp);
        else wm.removeView(target);
        targetShown = show;
    }

    private void updateStartStop() {
        startStop.setBackgroundColor(running ? 0xFFD50000 : 0xFF00A152);
        startStop.setText(running ? "\u25A0 STOP" : "\u25B6 START");
    }

    private void start() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        int ms = clamp(prefs.getInt(KEY_MS, DEFAULT_MS), MIN_MS, MAX_MS);
        int n = GestureDescription.getMaxStrokeCount();   // 10 or 20 depending on Android version
        int fingers = clamp(prefs.getInt(KEY_FINGERS, DEFAULT_FINGERS), 1, Math.min(MAX_FINGERS, n));
        long hold = Math.max(1, ms / 2);   // finger-down time per tap; the rest is the gap

        // Tap point = center of the target. Extra fingers sit 1 px apart on the same spot.
        int[] loc = new int[2];
        target.getLocationOnScreen(loc);
        float x = loc[0] + target.getWidth() / 2f, y = loc[1] + target.getHeight() / 2f;
        Path[] spots = new Path[fingers];
        for (int f = 0; f < fingers; f++) {
            spots[f] = new Path();
            spots[f].moveTo(x + (f % 2 == 0 ? f / 2 : -(f + 1) / 2), y);
        }

        int slots = n / fingers;           // how many taps fit in one batch
        GestureDescription.Builder b = new GestureDescription.Builder();
        for (int i = 0; i < slots; i++) {
            for (int f = 0; f < fingers; f++) {
                b.addStroke(new GestureDescription.StrokeDescription(spots[f], (long) i * ms, hold));
            }
        }
        batch = b.build();
        batchMs = (long) (slots - 1) * ms + hold;

        showTarget(false);
        running = true;
        updateStartStop();
        send();
    }

    private static int clamp(int v, int lo, int hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    private void stop() {
        running = false;
        current = null;
        handler.removeCallbacks(kick);
        if (bar != null) {
            updateStartStop();
            showTarget(true);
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
                    if (!moved) onTap(v);
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    return true;
            }
            return false;
        }
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) { }

    @Override public void onInterrupt() { stop(); }

    @Override public void onDestroy() {
        running = false;
        handler.removeCallbacks(kick);
        if (wm != null && bar != null) {
            unregisterReceiver(screenOff);
            showTarget(false);
            wm.removeView(bar);
            bar = null;
            target = null;
        }
        super.onDestroy();
    }
}
