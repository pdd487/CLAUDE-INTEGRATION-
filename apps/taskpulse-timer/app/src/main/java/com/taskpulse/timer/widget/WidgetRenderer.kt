package com.taskpulse.timer.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.text.SpannableString
import android.text.Spanned
import android.text.style.TypefaceSpan
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.core.graphics.ColorUtils
import androidx.core.os.BundleCompat
import com.taskpulse.timer.R
import com.taskpulse.timer.data.db.TimerWithRequirements
import com.taskpulse.timer.data.db.WidgetConfigEntity
import com.taskpulse.timer.data.model.ProgressStyle
import com.taskpulse.timer.data.model.TimerStatus
import com.taskpulse.timer.data.model.WidgetFont
import com.taskpulse.timer.launch.Targets
import com.taskpulse.timer.service.PendingIntents
import com.taskpulse.timer.service.TimerActionReceiver
import com.taskpulse.timer.util.TimeFmt

enum class WidgetBucket { COMPACT, MEDIUM, EXPANDED }

/**
 * Builds RemoteViews for each size the launcher reports. On Android 12+ we hand the launcher a
 * Map<SizeF, RemoteViews> built for the exact sizes in OPTION_APPWIDGET_SIZES (pixel-accurate
 * backgrounds, no stretching); on 8–11 we render for the current orientation's size.
 */
class WidgetRenderer(private val context: Context) {

    private val density = context.resources.displayMetrics.density
    /** Bitmaps are drawn at ≤2x to stay well under the RemoteViews bitmap memory cap. */
    private val scale = density.coerceAtMost(2f)

    fun render(options: Bundle, cfg: WidgetConfigEntity, t: TimerWithRequirements?): RemoteViews {
        if (Build.VERSION.SDK_INT >= 31) {
            val sizes = BundleCompat.getParcelableArrayList(options, AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)
            if (!sizes.isNullOrEmpty()) {
                return RemoteViews(sizes.distinct().associateWith { build(it.width, it.height, cfg, t) })
            }
        }
        val portrait = context.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
        val minW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250)
        val maxW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, minW)
        val minH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110)
        val maxH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, minH)
        val w = (if (portrait) minW else maxW).coerceAtLeast(40)
        val h = (if (portrait) maxH else minH).coerceAtLeast(40)
        return build(w.toFloat(), h.toFloat(), cfg, t)
    }

    fun bucketFor(wDp: Float, hDp: Float): WidgetBucket = when {
        wDp >= 220 && hDp >= 170 -> WidgetBucket.EXPANDED
        wDp >= 160 && hDp >= 100 -> WidgetBucket.MEDIUM
        else -> WidgetBucket.COMPACT
    }

    private fun build(wDp: Float, hDp: Float, cfg: WidgetConfigEntity, t: TimerWithRequirements?): RemoteViews {
        val bucket = bucketFor(wDp, hDp)
        val layout = when (bucket) {
            WidgetBucket.COMPACT -> R.layout.widget_compact
            WidgetBucket.MEDIUM -> R.layout.widget_medium
            WidgetBucket.EXPANDED -> R.layout.widget_expanded
        }
        val rv = RemoteViews(context.packageName, layout)
        val urgency = t?.timer?.urgencyColor
        val accent = urgency ?: cfg.accentColor
        val wPx = (wDp * scale).toInt()
        val hPx = (hDp * scale).toInt()

        rv.setImageViewBitmap(R.id.widget_bg, WidgetBitmaps.background(wPx, hPx, scale, cfg, urgency))

        if (t == null) {
            bindEmpty(rv, cfg, bucket)
            return rv
        }
        val timer = t.timer
        val now = System.currentTimeMillis()
        val remaining = timer.remainingAt(now)
        val running = timer.status == TimerStatus.ACTIVE

        // Whole widget opens the timer in the app; specific targets override below.
        rv.setOnClickPendingIntent(R.id.widget_root, PendingIntents.openTimer(context, timer.id))

        // Title + source tap target.
        rv.setTextViewText(R.id.title, styled(timer.title, cfg.font))
        rv.setTextColor(R.id.title, cfg.textColor)
        rv.setViewVisibility(R.id.title, if (cfg.showTitle) View.VISIBLE else View.GONE)
        val showSourceIcon = cfg.showSource && timer.hasSource
        rv.setViewVisibility(R.id.source_icon, if (showSourceIcon) View.VISIBLE else View.GONE)
        rv.setInt(R.id.source_icon, "setColorFilter", accent)
        rv.setOnClickPendingIntent(
            R.id.source_area,
            if (timer.hasSource) PendingIntents.openSource(context, timer.id) else PendingIntents.openTimer(context, timer.id)
        )

        // Digits.
        bindChronometer(rv, cfg, bucket, remaining, running)

        // Start / Pause.
        rv.setImageViewResource(R.id.btn_toggle, if (running) R.drawable.ic_pause else R.drawable.ic_play)
        rv.setInt(R.id.btn_toggle, "setColorFilter", cfg.textColor)
        rv.setOnClickPendingIntent(R.id.btn_toggle, PendingIntents.action(context, TimerActionReceiver.ACTION_TOGGLE, timer.id))

        if (bucket == WidgetBucket.COMPACT) return rv

        // ---------------------------------------------------------------- medium+
        val statusText = when (timer.status) {
            TimerStatus.ACTIVE -> "Ends ${TimeFmt.time(timer.endAtEpochMs ?: now)} · ${TimeFmt.human(timer.durationMs)}"
            TimerStatus.PAUSED -> "Paused · ${TimeFmt.human(timer.durationMs)} total"
            TimerStatus.READY -> "Ready · tap ▶ to start"
            else -> timer.status.label + (timer.finishedAt?.let { " · ${TimeFmt.time(it)}" } ?: "")
        }
        rv.setTextViewText(R.id.status_text, statusText)
        rv.setTextColor(R.id.status_text, cfg.textColor)
        rv.setTextViewText(R.id.created, "Created ${TimeFmt.short(timer.createdAt)}")
        rv.setTextColor(R.id.created, cfg.textColor)
        rv.setViewVisibility(R.id.created, if (cfg.showCreated) View.VISIBLE else View.GONE)

        val fraction = timer.progressAt(now)
        val track = ColorUtils.setAlphaComponent(cfg.textColor, 0x40)
        val tall = hDp >= (if (bucket == WidgetBucket.MEDIUM) 125f else 0f)
        when (cfg.progressStyle) {
            ProgressStyle.BAR -> {
                rv.setViewVisibility(R.id.progress_ring, View.GONE)
                rv.setViewVisibility(R.id.progress_bar, if (tall) View.VISIBLE else View.GONE)
                val barW = ((wDp - 24f) * scale).toInt()
                rv.setImageViewBitmap(R.id.progress_bar, WidgetBitmaps.bar(barW, (5 * scale).toInt(), fraction, accent, track))
            }
            ProgressStyle.RING -> {
                rv.setViewVisibility(R.id.progress_bar, View.GONE)
                rv.setViewVisibility(R.id.progress_ring, if (tall) View.VISIBLE else View.GONE)
                val ringDp = if (bucket == WidgetBucket.EXPANDED) 58f else 48f
                rv.setImageViewBitmap(R.id.progress_ring,
                    WidgetBitmaps.ring((ringDp * scale).toInt(), 5 * scale, fraction, accent, track))
            }
            ProgressStyle.MINIMAL -> {
                rv.setViewVisibility(R.id.progress_bar, View.GONE)
                rv.setViewVisibility(R.id.progress_ring, View.GONE)
            }
        }

        // Quick adds / done / outsource.
        val quick = if (cfg.showQuickAdd) View.VISIBLE else View.GONE
        rv.setViewVisibility(R.id.btn_add5, quick)
        rv.setViewVisibility(R.id.btn_add10, quick)
        rv.setTextColor(R.id.btn_add5, cfg.textColor)
        rv.setTextColor(R.id.btn_add10, cfg.textColor)
        rv.setOnClickPendingIntent(R.id.btn_add5, PendingIntents.action(context, TimerActionReceiver.ACTION_ADD, timer.id, 5))
        rv.setOnClickPendingIntent(R.id.btn_add10, PendingIntents.action(context, TimerActionReceiver.ACTION_ADD, timer.id, 10))
        rv.setViewVisibility(R.id.btn_complete, if (cfg.showComplete) View.VISIBLE else View.GONE)
        rv.setInt(R.id.btn_complete, "setColorFilter", cfg.textColor)
        rv.setOnClickPendingIntent(R.id.btn_complete, PendingIntents.action(context, TimerActionReceiver.ACTION_COMPLETE, timer.id))
        rv.setViewVisibility(R.id.btn_outsource, if (cfg.showOutsource) View.VISIBLE else View.GONE)
        rv.setInt(R.id.btn_outsource, "setColorFilter", accent)
        rv.setOnClickPendingIntent(R.id.btn_outsource, PendingIntents.outsource(context, timer.id))

        if (bucket == WidgetBucket.MEDIUM) {
            bindRequirementChips(rv, cfg, t, show = cfg.showRequirements && hDp >= 150f)
            return rv
        }

        // ---------------------------------------------------------------- expanded
        val meta = buildList {
            if (timer.reason.isNotBlank()) add(timer.reason)
            if (timer.hasSource) add("Source: " + Targets.displayLabel(context, timer.sourceType, timer.sourceValue, timer.sourceLabel))
            add(if (timer.outsourceable) "Outsourceable → ${timer.aiTarget.label}" else "Not outsourceable")
            timer.deadlineAt(now)?.let { add("Deadline ${TimeFmt.time(it)}") }
        }.joinToString(" · ")
        rv.setTextViewText(R.id.meta, meta)
        rv.setTextColor(R.id.meta, cfg.textColor)
        rv.setViewVisibility(R.id.meta, if (cfg.showMeta) View.VISIBLE else View.GONE)

        // Checklist rows sized to the available height.
        val fixedDp = 12f * 2 + 22f + (if (cfg.showMeta) 30f else 0f) + 64f + 10f + 34f + 12f
        val rows = if (cfg.showRequirements) ((hDp - fixedDp) / 22f).toInt().coerceIn(0, ROW_IDS.size) else 0
        bindChecklist(rv, cfg, t, rows)

        rv.setViewVisibility(R.id.btn_source, if (cfg.showSource && timer.hasSource) View.VISIBLE else View.GONE)
        rv.setInt(R.id.btn_source, "setColorFilter", cfg.textColor)
        rv.setOnClickPendingIntent(R.id.btn_source, PendingIntents.openSource(context, timer.id))
        val toggles = if (cfg.showToggles && wDp >= 250f) View.VISIBLE else View.GONE
        rv.setViewVisibility(R.id.btn_notif, toggles)
        rv.setViewVisibility(R.id.btn_bubble, toggles)
        rv.setInt(R.id.btn_notif, "setColorFilter", if (timer.notificationEnabled) accent else track)
        rv.setInt(R.id.btn_bubble, "setColorFilter", if (timer.bubbleEnabled) accent else track)
        rv.setOnClickPendingIntent(R.id.btn_notif, PendingIntents.action(context, TimerActionReceiver.ACTION_TOGGLE_NOTIFICATION, timer.id))
        rv.setOnClickPendingIntent(R.id.btn_bubble, PendingIntents.action(context, TimerActionReceiver.ACTION_TOGGLE_BUBBLE, timer.id))
        return rv
    }

    private fun bindEmpty(rv: RemoteViews, cfg: WidgetConfigEntity, bucket: WidgetBucket) {
        rv.setOnClickPendingIntent(R.id.widget_root, PendingIntents.newTimer(context))
        rv.setOnClickPendingIntent(R.id.source_area, PendingIntents.newTimer(context))
        rv.setTextViewText(R.id.title, styled(context.getString(R.string.widget_no_timer), cfg.font))
        rv.setTextColor(R.id.title, cfg.textColor)
        rv.setViewVisibility(R.id.source_icon, View.GONE)
        CHRONO_IDS.values.forEach { rv.setViewVisibility(it, View.GONE) }
        rv.setViewVisibility(R.id.empty_text, View.VISIBLE)
        rv.setTextColor(R.id.empty_text, cfg.textColor)
        rv.setImageViewResource(R.id.btn_toggle, R.drawable.ic_add)
        rv.setInt(R.id.btn_toggle, "setColorFilter", cfg.textColor)
        rv.setOnClickPendingIntent(R.id.btn_toggle, PendingIntents.newTimer(context))
        if (bucket == WidgetBucket.COMPACT) return
        rv.setTextViewText(R.id.status_text, "")
        rv.setTextViewText(R.id.created, "")
        rv.setViewVisibility(R.id.progress_ring, View.GONE)
        rv.setViewVisibility(R.id.progress_bar, View.GONE)
        rv.setViewVisibility(R.id.controls, View.GONE)
        if (bucket == WidgetBucket.MEDIUM) {
            rv.setViewVisibility(R.id.req_links, View.GONE)
        } else {
            rv.setTextViewText(R.id.meta, "Create a timer in TaskPulse — it will show here automatically.")
            rv.setTextColor(R.id.meta, cfg.textColor)
            rv.setViewVisibility(R.id.checklist, View.GONE)
        }
    }

    private fun bindChronometer(rv: RemoteViews, cfg: WidgetConfigEntity, bucket: WidgetBucket, remaining: Long, running: Boolean) {
        val baseSp = when (bucket) {
            WidgetBucket.COMPACT -> 26f
            WidgetBucket.MEDIUM -> 34f
            WidgetBucket.EXPANDED -> 40f
        }
        val base = SystemClock.elapsedRealtime() + remaining
        rv.setViewVisibility(R.id.empty_text, View.GONE)
        CHRONO_IDS.forEach { (font, id) ->
            if (font == cfg.font) {
                rv.setViewVisibility(id, View.VISIBLE)
                rv.setChronometer(id, base, null, running)
                rv.setChronometerCountDown(id, true)
                rv.setTextColor(id, cfg.textColor)
                rv.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, baseSp * cfg.digitScale.coerceIn(0.6f, 1.8f))
            } else {
                rv.setViewVisibility(id, View.GONE)
            }
        }
    }

    private fun bindRequirementChips(rv: RemoteViews, cfg: WidgetConfigEntity, t: TimerWithRequirements, show: Boolean) {
        val linked = t.requirements.filter { it.link.isNotBlank() && !it.done }
            .ifEmpty { t.requirements.filter { it.link.isNotBlank() } }
        if (!show || linked.isEmpty()) {
            rv.setViewVisibility(R.id.req_links, View.GONE)
            return
        }
        rv.setViewVisibility(R.id.req_links, View.VISIBLE)
        CHIP_IDS.forEachIndexed { i, id ->
            val r = linked.getOrNull(i)
            if (r == null) {
                rv.setViewVisibility(id, View.INVISIBLE)
            } else {
                rv.setViewVisibility(id, View.VISIBLE)
                rv.setTextViewText(id, "↗ " + r.label)
                rv.setTextColor(id, cfg.textColor)
                rv.setOnClickPendingIntent(id, PendingIntents.openSource(context, t.id, r.id))
            }
        }
    }

    private fun bindChecklist(rv: RemoteViews, cfg: WidgetConfigEntity, t: TimerWithRequirements, rows: Int) {
        val reqs = t.requirements
        if (rows == 0 || reqs.isEmpty()) {
            rv.setViewVisibility(R.id.checklist, View.GONE)
            return
        }
        rv.setViewVisibility(R.id.checklist, View.VISIBLE)
        // Open items first so the most useful ones fit.
        val ordered = reqs.sortedBy { it.done }
        ROW_IDS.forEachIndexed { i, ids ->
            val r = ordered.getOrNull(i)
            if (r == null || i >= rows) {
                rv.setViewVisibility(ids.row, View.GONE)
                return@forEachIndexed
            }
            rv.setViewVisibility(ids.row, View.VISIBLE)
            rv.setImageViewResource(ids.check, if (r.done) R.drawable.ic_checkbox_on else R.drawable.ic_checkbox_off)
            rv.setInt(ids.check, "setColorFilter", if (r.done) (t.timer.urgencyColor ?: cfg.accentColor) else cfg.textColor)
            rv.setTextViewText(ids.label, if (r.done) strike(r.label) else r.label)
            rv.setTextColor(ids.label, cfg.textColor)
            val toggle = PendingIntents.action(context, TimerActionReceiver.ACTION_TOGGLE_REQUIREMENT, t.id, r.id)
            rv.setOnClickPendingIntent(ids.check, toggle)
            rv.setOnClickPendingIntent(ids.label, toggle)
            if (r.link.isNotBlank()) {
                rv.setViewVisibility(ids.open, View.VISIBLE)
                rv.setInt(ids.open, "setColorFilter", cfg.textColor)
                rv.setOnClickPendingIntent(ids.open, PendingIntents.openSource(context, t.id, r.id))
            } else {
                rv.setViewVisibility(ids.open, View.GONE)
            }
        }
        val hidden = reqs.size - minOf(rows, ROW_IDS.size)
        rv.setViewVisibility(R.id.checklist_more, if (hidden > 0) View.VISIBLE else View.GONE)
        rv.setTextViewText(R.id.checklist_more, "+$hidden more")
        rv.setTextColor(R.id.checklist_more, cfg.textColor)
    }

    private fun styled(text: String, font: WidgetFont): CharSequence = SpannableString(text).apply {
        setSpan(TypefaceSpan(font.family), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private fun strike(text: String): CharSequence = SpannableString(text).apply {
        setSpan(android.text.style.StrikethroughSpan(), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private data class RowIds(val row: Int, val check: Int, val label: Int, val open: Int)

    private companion object {
        val CHRONO_IDS = mapOf(
            WidgetFont.SANS to R.id.chrono_sans,
            WidgetFont.CONDENSED to R.id.chrono_condensed,
            WidgetFont.MONO to R.id.chrono_mono,
            WidgetFont.SERIF to R.id.chrono_serif,
        )
        val CHIP_IDS = listOf(R.id.req_link_0, R.id.req_link_1, R.id.req_link_2)
        val ROW_IDS = listOf(
            RowIds(R.id.req_row_0, R.id.req_check_0, R.id.req_label_0, R.id.req_open_0),
            RowIds(R.id.req_row_1, R.id.req_check_1, R.id.req_label_1, R.id.req_open_1),
            RowIds(R.id.req_row_2, R.id.req_check_2, R.id.req_label_2, R.id.req_open_2),
            RowIds(R.id.req_row_3, R.id.req_check_3, R.id.req_label_3, R.id.req_open_3),
            RowIds(R.id.req_row_4, R.id.req_check_4, R.id.req_label_4, R.id.req_open_4),
        )
    }
}
