package com.taskpulse.timer.overlay

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.Chronometer
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.taskpulse.timer.R
import com.taskpulse.timer.data.db.TimerWithRequirements
import com.taskpulse.timer.data.model.TimerStatus
import com.taskpulse.timer.data.prefs.AppSettings
import com.taskpulse.timer.launch.SourceLauncherActivity
import com.taskpulse.timer.service.PendingIntents
import kotlin.math.abs
import kotlin.math.hypot

/**
 * A draggable countdown pill drawn over other apps. Drag snaps to the nearest screen edge; tap
 * opens a mini control card; dragging onto the bottom "X" zone dismisses only the bubble.
 */
@SuppressLint("ViewConstructor")
class BubbleView(
    private val context: Context,
    private val wm: WindowManager,
    private val dismissZone: DismissZone,
    private val timerId: Long,
    stackIndex: Int,
    private val callbacks: Callbacks,
) {
    interface Callbacks {
        fun onToggle(timerId: Long)
        fun onAdd(timerId: Long, minutes: Int)
        fun onDismiss(timerId: Long)
    }

    private val density = context.resources.displayMetrics.density
    private fun dp(v: Float) = (v * density).toInt()
    private val handler = Handler(Looper.getMainLooper())
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private var settings = AppSettings()
    private var attached = false
    private var expanded = false
    private var snappedRight = true
    private var running = false
    private var animator: ValueAnimator? = null

    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = screenWidth()
        y = dp(160f) + stackIndex * dp(68f)
    }

    // ---------------------------------------------------------------- views

    private val pillBg = GradientDrawable().apply { setColor(ContextCompat.getColor(context, R.color.brand)) }
    private val dot = View(context).apply {
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) }
    }
    private val chrono = Chronometer(context).apply {
        setTextColor(Color.WHITE)
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        isCountDown = true
    }
    private val pill = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = pillBg
        elevation = dp(6f).toFloat()
        addView(dot)
        addView(chrono)
    }

    private val titleView = TextView(context).apply {
        setTextColor(Color.WHITE)
        setTypeface(typeface, Typeface.BOLD)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        maxLines = 2
    }
    private val statusView = TextView(context).apply {
        setTextColor(0xCCFFFFFF.toInt())
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
    }
    private val btnToggle = cardButton("❚❚") { callbacks.onToggle(timerId) }
    private val card = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
        setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
        background = GradientDrawable().apply {
            cornerRadius = dp(18f).toFloat()
            setColor(0xF2202A30.toInt())
        }
        elevation = dp(8f).toFloat()
        addView(titleView)
        addView(statusView)
        val row1 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10f), 0, 0)
            addView(cardButton("↗ Source") { openSource() }, weighted())
            addView(btnToggle, weighted())
            addView(cardButton("+5m") { callbacks.onAdd(timerId, 5) }, weighted())
        }
        val row2 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6f), 0, 0)
            addView(cardButton("✦ Outsource") { openOutsource() }, weighted(2f))
            addView(cardButton("✕ Close") { setExpanded(false) }, weighted())
        }
        addView(row1)
        addView(row2)
    }

    private val root = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.END
        addView(pill, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(card, LinearLayout.LayoutParams(dp(250f), ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6f) })
    }

    private fun weighted(w: Float = 1f) = LinearLayout.LayoutParams(0, dp(40f), w).apply {
        marginStart = dp(3f); marginEnd = dp(3f)
    }

    private fun cardButton(label: String, onClick: () -> Unit) = TextView(context).apply {
        text = label
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setTypeface(typeface, Typeface.BOLD)
        background = GradientDrawable().apply { cornerRadius = dp(10f).toFloat(); setColor(0x33FFFFFF) }
        setOnClickListener { wake(); onClick() }
    }

    // ---------------------------------------------------------------- lifecycle

    fun attach() {
        if (attached) return
        pill.setOnTouchListener(DragListener())
        runCatching { wm.addView(root, params); attached = true }
        root.post { snapToEdge(animate = false) }
        scheduleDim()
    }

    fun detach() {
        handler.removeCallbacksAndMessages(null)
        animator?.cancel()
        chrono.stop()
        if (attached) runCatching { wm.removeView(root) }
        attached = false
    }

    fun bind(t: TimerWithRequirements, s: AppSettings) {
        val sizeChanged = s.bubbleSizeDp != settings.bubbleSizeDp
        settings = s
        val timer = t.timer
        val remaining = timer.remainingAt(System.currentTimeMillis())
        running = timer.status == TimerStatus.ACTIVE

        val h = dp(s.bubbleSizeDp.toFloat())
        pill.setPadding(h / 3, 0, h / 3, 0)
        pill.layoutParams = (pill.layoutParams as LinearLayout.LayoutParams).apply { height = h }
        pillBg.cornerRadius = h / 2f
        pillBg.setColor(timer.urgencyColor ?: ContextCompat.getColor(context, R.color.brand))
        val dotSize = (h * 0.22f).toInt()
        dot.layoutParams = LinearLayout.LayoutParams(dotSize, dotSize).apply { marginEnd = dp(6f) }
        dot.alpha = if (running) 1f else 0.35f
        chrono.setTextSize(TypedValue.COMPLEX_UNIT_PX, h * 0.40f)

        chrono.base = SystemClock.elapsedRealtime() + remaining
        if (running) chrono.start() else chrono.stop()

        titleView.text = timer.title
        statusView.text = buildString {
            append(timer.status.label)
            if (timer.outsourceable) append(" · outsourceable → ${timer.aiTarget.label}")
            val open = t.requirements.count { !it.done }
            if (t.requirements.isNotEmpty()) append(" · $open/${t.requirements.size} open")
        }
        btnToggle.text = if (running) "❚❚ Pause" else "▶ Resume"

        if (!isDimmed) root.alpha = s.bubbleOpacity
        if (sizeChanged && attached) root.post { snapToEdge(animate = false) }
        scheduleDim()
    }

    // ---------------------------------------------------------------- behaviour

    private var isDimmed = false

    private fun wake() {
        isDimmed = false
        root.animate().cancel()
        root.alpha = settings.bubbleOpacity
        scheduleDim()
    }

    private fun scheduleDim() {
        handler.removeCallbacks(dimRunnable)
        if (settings.bubbleAutoDim && !expanded) handler.postDelayed(dimRunnable, settings.bubbleIdleSeconds * 1000L)
    }

    private val dimRunnable = Runnable {
        if (!expanded) {
            isDimmed = true
            root.animate().alpha(settings.bubbleDimAlpha).setDuration(400).start()
        }
    }

    private fun setExpanded(value: Boolean) {
        expanded = value
        card.visibility = if (value) View.VISIBLE else View.GONE
        root.post { snapToEdge(animate = false) }
        if (value) { handler.removeCallbacks(dimRunnable); wake() } else scheduleDim()
    }

    private fun openSource() {
        setExpanded(false)
        context.startActivity(
            Intent(context, SourceLauncherActivity::class.java)
                .putExtra(SourceLauncherActivity.EXTRA_TIMER_ID, timerId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    private fun openOutsource() {
        setExpanded(false)
        context.startActivity(PendingIntents.outsourceIntent(context, timerId))
    }

    private fun screenWidth() = context.resources.displayMetrics.widthPixels
    private fun screenHeight() = context.resources.displayMetrics.heightPixels

    private fun snapToEdge(animate: Boolean) {
        if (!attached) return
        val w = root.width.takeIf { it > 0 } ?: return
        val target = if (snappedRight) screenWidth() - w else 0
        params.y = params.y.coerceIn(0, (screenHeight() - root.height).coerceAtLeast(0))
        root.gravity = if (snappedRight) Gravity.END else Gravity.START
        if (!animate) {
            params.x = target
            runCatching { wm.updateViewLayout(root, params) }
            return
        }
        animator?.cancel()
        animator = ValueAnimator.ofInt(params.x, target).apply {
            duration = 220
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                params.x = it.animatedValue as Int
                if (attached) runCatching { wm.updateViewLayout(root, params) }
            }
            start()
        }
    }

    private inner class DragListener : View.OnTouchListener {
        private var downX = 0f
        private var downY = 0f
        private var startX = 0
        private var startY = 0
        private var dragging = false

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    wake()
                    animator?.cancel()
                    downX = e.rawX; downY = e.rawY
                    startX = params.x; startY = params.y
                    dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!dragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        dragging = true
                        if (expanded) setExpanded(false)
                        dismissZone.show()
                    }
                    if (dragging) {
                        params.x = (startX + dx).toInt()
                        params.y = (startY + dy).toInt()
                        runCatching { wm.updateViewLayout(root, params) }
                        dismissZone.highlight(isOverDismiss(e.rawX, e.rawY))
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragging) {
                        val over = isOverDismiss(e.rawX, e.rawY)
                        dismissZone.hide()
                        if (over) {
                            callbacks.onDismiss(timerId)
                        } else {
                            snappedRight = e.rawX > screenWidth() / 2f
                            snapToEdge(animate = true)
                        }
                    } else if (e.actionMasked == MotionEvent.ACTION_UP) {
                        setExpanded(!expanded)
                    }
                    dragging = false
                    scheduleDim()
                }
            }
            return true
        }

        private fun isOverDismiss(x: Float, y: Float): Boolean {
            val (cx, cy) = dismissZone.center()
            return hypot((x - cx).toDouble(), (y - cy).toDouble()) < dp(80f)
        }
    }
}

/** The bottom "X" target shown while a bubble is being dragged. */
class DismissZone(private val context: Context, private val wm: WindowManager) {
    private val density = context.resources.displayMetrics.density
    private fun dp(v: Float) = (v * density).toInt()
    private var shown = false
    private val size = dp(64f)
    private val bottomMargin = dp(56f)

    private val circle = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(0xCC000000.toInt())
        setStroke(dp(2f), Color.WHITE)
    }
    private val view = FrameLayout(context).apply {
        background = circle
        addView(TextView(context).apply {
            text = "✕"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            gravity = Gravity.CENTER
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }
    private val params = WindowManager.LayoutParams(
        size, size,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        y = bottomMargin
    }

    fun show() {
        if (shown) return
        runCatching { wm.addView(view, params); shown = true }
        view.scaleX = 1f; view.scaleY = 1f
    }

    fun hide() {
        if (!shown) return
        runCatching { wm.removeView(view) }
        shown = false
    }

    fun highlight(on: Boolean) {
        val s = if (on) 1.3f else 1f
        view.animate().scaleX(s).scaleY(s).setDuration(120).start()
        circle.setColor(if (on) 0xCCE53935.toInt() else 0xCC000000.toInt())
    }

    /** Screen coordinates of the target's center. */
    fun center(): Pair<Float, Float> {
        val dm = context.resources.displayMetrics
        return dm.widthPixels / 2f to (dm.heightPixels - bottomMargin - size / 2f)
    }
}
