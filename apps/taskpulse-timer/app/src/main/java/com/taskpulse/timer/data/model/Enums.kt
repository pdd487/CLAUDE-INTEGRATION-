package com.taskpulse.timer.data.model

import kotlinx.serialization.Serializable

/** Lifecycle of a timer. [yaml] is the value written to / read from the note frontmatter. */
@Serializable
enum class TimerStatus(val yaml: String, val label: String) {
    READY("ready", "Ready"),
    ACTIVE("active", "Active"),
    PAUSED("paused", "Paused"),
    COMPLETED("completed", "Completed"),
    OUTSOURCED("outsourced", "Outsourced"),
    EXPIRED("expired", "Expired");

    val isFinished: Boolean get() = this == COMPLETED || this == OUTSOURCED || this == EXPIRED
    val isLive: Boolean get() = this == ACTIVE || this == PAUSED

    companion object {
        fun fromYaml(value: String?): TimerStatus? =
            entries.firstOrNull { it.yaml.equals(value?.trim(), ignoreCase = true) }
    }
}

/** What the "source" tap target of a timer opens. */
enum class SourceType(val yaml: String, val label: String) {
    NONE("none", "None"),
    APP("app", "App"),
    URL("url", "Link / deep link"),
    FILE("file", "File"),
    PHONE("phone", "Phone number"),
    MAPS("maps", "Maps location"),
    NOTE("note", "Note");

    companion object {
        fun fromYaml(value: String?): SourceType =
            entries.firstOrNull { it.yaml.equals(value?.trim(), ignoreCase = true) } ?: NONE
    }
}

@Serializable
enum class AiTarget(val yaml: String, val label: String) {
    CLAUDE("claude", "Claude"),
    GEMINI("gemini", "Gemini"),
    EITHER("either", "Either");

    companion object {
        fun fromYaml(value: String?): AiTarget? =
            entries.firstOrNull { it.yaml.equals(value?.trim(), ignoreCase = true) }
    }
}

enum class AlertMode(val label: String) {
    SILENT_ONGOING("Silent ongoing (no completion alert)"),
    ALERT_ON_COMPLETE("Alert on completion (sound / vibration)")
}

enum class ProgressStyle(val label: String) {
    BAR("Bar"),
    RING("Ring"),
    MINIMAL("Minimal text")
}

enum class WidgetFont(val label: String, val family: String) {
    SANS("Default", "sans-serif-medium"),
    CONDENSED("Condensed", "sans-serif-condensed"),
    MONO("Monospace", "monospace"),
    SERIF("Serif", "serif")
}

enum class ThemeMode(val label: String) { SYSTEM("System"), LIGHT("Light"), DARK("Dark") }

enum class OutsourceMode(val label: String) {
    CLIPBOARD_AND_LAUNCH("Copy prompt + open the app"),
    SHARE_INTO_APP("Share prompt straight into the app")
}
