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
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.TextView;

/**
 * The whole clicker. Two tiny overlay views:
 *   - a ring (the target) you drag onto the spot to tap
 *   - a round button: tap = start/stop, drag = move it, hold 1 second = turn TapClicker off
 *
 * Low-resource design:
 *   - Subscribes to no accessibility events, so it never runs unless you touch its button.
 *   - Taps are batched: one gesture holds up to 20 taps, so the app only wakes up once per
 *     batch (e.g. every 200 ms at 10 ms per tap), not once per tap.
 *   - The batch is built once when you press start and then re-sent as is: no objects are
 *     created while clicking, so there is no garbage collection and no memory growth.
 *   - Nothing is redrawn while clicking: no counters, no animations.
 *   - No timers or threads. The next batch is sent from the "previous batch finished" callback.
 */
public class ClickService extends AccessibilityService {

    static final String PREFS = "c";
    static final String KEY_MS = "ms";
    static final int DEFAULT_MS = 10;
    static final int MIN_MS = 2;
    static final int MAX_MS = 2000;

    private WindowManager wm;
    private TextView button;
    private View target;
    private WindowManager.LayoutParams buttonLp, targetLp;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private boolean running;
    private GestureDescription batch;

    private final GestureResultCallback onBatchDone = new GestureResultCallback() {
        @Override public void onCompleted(GestureDescription g) {
            if (running && !dispatchGesture(batch, this, null)) stop();
        }
        @Override public void onCancelled(GestureDescription g) {
            // Your real finger touched the screen and Android cancelled the batch. Wait a
            // moment so your touch (e.g. pressing stop) isn't fought by the clicker.
            if (running) handler.postDelayed(resume, 300);
        }
    };

    private final Runnable resume = new Runnable() {
        @Override public void run() {
            if (running && !dispatchGesture(batch, onBatchDone, null)) stop();
        }
    };

    @Override protected void onServiceConnected() {
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        float d = getResources().getDisplayMetrics().density;

        // Target ring: see-through middle so you can see what's under it.
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setColor(0x2200C853);
        ring.setStroke((int) (3 * d), 0xFF00C853);
        target = new View(this);
        target.setBackground(ring);
        targetLp = overlayParams((int) (44 * d), (int) (160 * d), (int) (300 * d));
        target.setOnTouchListener(new Dragger(targetLp, false));

        // Start/stop button.
        button = new TextView(this);
        button.setGravity(Gravity.CENTER);
        button.setTextColor(Color.WHITE);
        button.setTextSize(20);
        updateButton();
        buttonLp = overlayParams((int) (52 * d), (int) (8 * d), (int) (200 * d));
        button.setOnTouchListener(new Dragger(buttonLp, true));

        wm.addView(target, targetLp);
        wm.addView(button, buttonLp);

        // Stop if the screen turns off, so it never taps away in your pocket.
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenOff, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(screenOff, f);
    }

    private final BroadcastReceiver screenOff = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { stop(); }
    };

    private WindowManager.LayoutParams overlayParams(int size, int x, int y) {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                size, size,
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

    private void updateButton() {
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(running ? 0xDDD50000 : 0xDD2962FF);
        button.setBackground(bg);
        button.setText(running ? "\u25A0" : "\u25B6");
    }

    private void start() {
        int ms = getSharedPreferences(PREFS, MODE_PRIVATE).getInt(KEY_MS, DEFAULT_MS);
        if (ms < MIN_MS) ms = MIN_MS;
        if (ms > MAX_MS) ms = MAX_MS;
        long hold = Math.max(1, ms / 2);   // finger-down time per tap; the rest is the gap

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

        // Let taps fall through the ring to the game underneath.
        targetLp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        wm.updateViewLayout(target, targetLp);
        target.setAlpha(0.35f);

        running = true;
        updateButton();
        if (!dispatchGesture(batch, onBatchDone, null)) stop();
    }

    private void stop() {
        running = false;
        handler.removeCallbacks(resume);
        if (target != null) {
            targetLp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            wm.updateViewLayout(target, targetLp);
            target.setAlpha(1f);
            updateButton();
        }
    }

    /** Drag to move. On the button: a short tap toggles, a 1-second hold turns the service off. */
    private final class Dragger implements View.OnTouchListener {
        private final WindowManager.LayoutParams lp;
        private final boolean isButton;
        private float downX, downY;
        private int startX, startY;
        private boolean moved, wasRunning;

        Dragger(WindowManager.LayoutParams lp, boolean isButton) {
            this.lp = lp;
            this.isButton = isButton;
        }

        @Override public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX(); downY = e.getRawY();
                    startX = lp.x; startY = lp.y;
                    moved = false;
                    // Touching the button stops clicking right away, so the clicker
                    // never fights your finger (a short tap on ■ = stop).
                    wasRunning = running;
                    if (isButton && running) stop();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                    if (!moved && dx * dx + dy * dy < 400) return true;   // 20 px slop
                    moved = true;
                    lp.x = startX + (int) dx;
                    lp.y = startY + (int) dy;
                    wm.updateViewLayout(v, lp);
                    return true;
                case MotionEvent.ACTION_UP:
                    if (isButton && !moved) {
                        if (e.getEventTime() - e.getDownTime() > 1000) {
                            disableSelf();     // fully off: no overlay, nothing running
                        } else if (!wasRunning) {
                            start();
                        }
                    }
                    return true;
            }
            return false;
        }
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) { }

    @Override public void onInterrupt() { stop(); }

    @Override public void onDestroy() {
        stop();
        if (button != null) unregisterReceiver(screenOff);
        if (wm != null) {
            if (button != null) wm.removeView(button);
            if (target != null) wm.removeView(target);
            button = null;
            target = null;
        }
        super.onDestroy();
    }
}
