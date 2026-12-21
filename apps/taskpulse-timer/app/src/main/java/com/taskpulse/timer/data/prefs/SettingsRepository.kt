package com.taskpulse.timer.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.taskpulse.timer.data.model.AiTarget
import com.taskpulse.timer.data.model.OutsourceMode
import com.taskpulse.timer.data.model.ThemeMode
import com.taskpulse.timer.outsource.PromptBuilder
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "settings")

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val defaultDurationMin: Int = 25,
    val defaultAiTarget: AiTarget = AiTarget.EITHER,
    val defaultNotification: Boolean = true,
    val defaultBubble: Boolean = false,
    val outsourceTemplate: String = PromptBuilder.DEFAULT_TEMPLATE,
    val outsourceMode: OutsourceMode = OutsourceMode.CLIPBOARD_AND_LAUNCH,
    val markOutsourcedOnSend: Boolean = false,
    val notesFolderUri: String? = null,
    val autoSyncNotes: Boolean = true,
    val bubbleSizeDp: Int = 52,
    val bubbleOpacity: Float = 0.95f,
    val bubbleAutoDim: Boolean = true,
    val bubbleDimAlpha: Float = 0.45f,
    val bubbleIdleSeconds: Int = 4,
    val snoozeMinutes: Int = 5,
    val onboardingDone: Boolean = false,
    val defaultRulesSeeded: Boolean = false,
)

class SettingsRepository(private val context: Context) {

    private object K {
        val theme = stringPreferencesKey("theme_mode")
        val dynamic = booleanPreferencesKey("dynamic_color")
        val duration = intPreferencesKey("default_duration_min")
        val ai = stringPreferencesKey("default_ai_target")
        val notif = booleanPreferencesKey("default_notification")
        val bubble = booleanPreferencesKey("default_bubble")
        val template = stringPreferencesKey("outsource_template")
        val outsourceMode = stringPreferencesKey("outsource_mode")
        val markOutsourced = booleanPreferencesKey("mark_outsourced_on_send")
        val folder = stringPreferencesKey("notes_folder_uri")
        val autoSync = booleanPreferencesKey("auto_sync_notes")
        val bubbleSize = intPreferencesKey("bubble_size_dp")
        val bubbleOpacity = floatPreferencesKey("bubble_opacity")
        val bubbleAutoDim = booleanPreferencesKey("bubble_auto_dim")
        val bubbleDim = floatPreferencesKey("bubble_dim_alpha")
        val bubbleIdle = intPreferencesKey("bubble_idle_seconds")
        val snooze = intPreferencesKey("snooze_minutes")
        val onboarding = booleanPreferencesKey("onboarding_done")
        val seeded = booleanPreferencesKey("default_rules_seeded")
    }

    val flow: Flow<AppSettings> = context.dataStore.data.map { it.toSettings() }

    suspend fun current(): AppSettings = flow.first()

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.dataStore.edit { prefs ->
            val next = transform(prefs.toSettings())
            prefs.write(next)
        }
    }

    private fun Preferences.toSettings(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            themeMode = this[K.theme]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: d.themeMode,
            dynamicColor = this[K.dynamic] ?: d.dynamicColor,
            defaultDurationMin = this[K.duration] ?: d.defaultDurationMin,
            defaultAiTarget = this[K.ai]?.let { runCatching { AiTarget.valueOf(it) }.getOrNull() } ?: d.defaultAiTarget,
            defaultNotification = this[K.notif] ?: d.defaultNotification,
            defaultBubble = this[K.bubble] ?: d.defaultBubble,
            outsourceTemplate = this[K.template]?.takeIf { it.isNotBlank() } ?: d.outsourceTemplate,
            outsourceMode = this[K.outsourceMode]?.let { runCatching { OutsourceMode.valueOf(it) }.getOrNull() }
                ?: d.outsourceMode,
            markOutsourcedOnSend = this[K.markOutsourced] ?: d.markOutsourcedOnSend,
            notesFolderUri = this[K.folder]?.takeIf { it.isNotBlank() },
            autoSyncNotes = this[K.autoSync] ?: d.autoSyncNotes,
            bubbleSizeDp = this[K.bubbleSize] ?: d.bubbleSizeDp,
            bubbleOpacity = this[K.bubbleOpacity] ?: d.bubbleOpacity,
            bubbleAutoDim = this[K.bubbleAutoDim] ?: d.bubbleAutoDim,
            bubbleDimAlpha = this[K.bubbleDim] ?: d.bubbleDimAlpha,
            bubbleIdleSeconds = this[K.bubbleIdle] ?: d.bubbleIdleSeconds,
            snoozeMinutes = this[K.snooze] ?: d.snoozeMinutes,
            onboardingDone = this[K.onboarding] ?: d.onboardingDone,
            defaultRulesSeeded = this[K.seeded] ?: d.defaultRulesSeeded,
        )
    }

    private fun MutablePreferences.write(s: AppSettings) {
        this[K.theme] = s.themeMode.name
        this[K.dynamic] = s.dynamicColor
        this[K.duration] = s.defaultDurationMin.coerceIn(1, 24 * 60)
        this[K.ai] = s.defaultAiTarget.name
        this[K.notif] = s.defaultNotification
        this[K.bubble] = s.defaultBubble
        this[K.template] = s.outsourceTemplate
        this[K.outsourceMode] = s.outsourceMode.name
        this[K.markOutsourced] = s.markOutsourcedOnSend
        if (s.notesFolderUri.isNullOrBlank()) remove(K.folder) else this[K.folder] = s.notesFolderUri
        this[K.autoSync] = s.autoSyncNotes
        this[K.bubbleSize] = s.bubbleSizeDp.coerceIn(36, 96)
        this[K.bubbleOpacity] = s.bubbleOpacity.coerceIn(0.2f, 1f)
        this[K.bubbleAutoDim] = s.bubbleAutoDim
        this[K.bubbleDim] = s.bubbleDimAlpha.coerceIn(0.1f, 1f)
        this[K.bubbleIdle] = s.bubbleIdleSeconds.coerceIn(1, 60)
        this[K.snooze] = s.snoozeMinutes.coerceIn(1, 120)
        this[K.onboarding] = s.onboardingDone
        this[K.seeded] = s.defaultRulesSeeded
    }
}
