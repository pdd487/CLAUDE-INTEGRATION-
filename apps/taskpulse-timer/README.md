# TaskPulse Timer

A countdown timer for Android 8.0+ (minSdk 26, targetSdk 35) where every timer knows **what it is for**. Each timer has a
source (an app, link, file, phone number, map location or note), a checklist of requirements, and a reason. It runs
in four places at once: a resizable home-screen widget, a live notification-shade timer, a floating bubble, and a
Markdown note that syncs both ways. An **If / Then** engine connects them, and any task can be handed to **Claude or
Gemini** in two taps.

Kotlin · Jetpack Compose (Material 3) · RemoteViews widget · Room · DataStore · WorkManager · foreground service.

## Open and build

1. Android Studio Ladybug (2024.2) or newer → **Open** → `apps/taskpulse-timer`.
2. Let Gradle sync (AGP 8.7.3, Kotlin 2.0.21, Gradle wrapper 8.11.1, JDK 17+).
3. Run the `app` configuration, or from a terminal:

```bash
./gradlew :app:assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:testDebugUnitTest      # YAML / note merge / prompt / formatter tests
./gradlew :app:assembleRelease        # minified, signed with the debug key for sideloading
```

The debug build installs as `com.taskpulse.timer.debug`, so it can sit next to a release build.

## Architecture

```
            ┌───────────── UI (Compose) ─────────────┐   Widget (RemoteViews)   Shade notification   Bubble overlay
            │ timers · rules · updates · settings    │          │ taps                │ taps              │ taps
            └───────────────┬────────────────────────┘          ▼                     ▼                   ▼
                            │                       TimerActionReceiver / SourceLauncherActivity / OutsourceActivity
                            ▼                                                │
                    TimerController  ◄───────────────────────────────────────┘   (the only writer)
          Room write → AutomationEngine.dispatch(event) → NoteSyncManager → AlarmScheduler → SurfaceCoordinator
                            │                    │                                           │
                            ▼                    ▼                                           ▼
                     Room (timers,        ActionExecutor (THEN)                 notifications · widgets ·
                     requirements,        never emits events, so                TimerService (FGS) → OverlayController
                     rules, log,          rule chains stay finite
                     feedback, widgets)
```

* **Single writer.** Every change goes through `TimerController`. It writes Room, fires automation events, keeps the
  note in sync, reschedules alarms and redraws every surface. Room is the only source of truth.
* **Timekeeping.** A running timer stores a wall-clock `endAtEpochMs`, so it survives process death and reboots.
  Digits tick through the platform `Chronometer` in countdown mode in the widget, the notification and the bubble. They
  update every second without waking the app.
* **TimerService** (`foregroundServiceType="specialUse"`) runs only while a timer is running, or while a paused timer's
  bubble is on screen. It ticks once a second for thresholds and expiry, polls the foreground app every 2 s, redraws
  widget progress every 30 s, re-reads notes every 30 s and hosts the bubble.
* **Alarms.** `setAlarmClock` handles each timer's end and `setExactAndAllowWhileIdle` handles its next threshold.
  Expiry and "≤ N min" rules fire on time even if the service is killed or the phone is dozing.

### Why RemoteViews instead of Glance for the widget

Glance has no `Chronometer`. A live countdown in Glance would need a widget redraw every second, which drains the
battery and is throttled by the launcher. RemoteViews' `Chronometer` counts down natively, and on Android 12+ the
widget can supply a `Map<SizeF, RemoteViews>` built for the **exact** sizes the launcher reports. That gives
pixel-accurate gradients, corner radii and borders, drawn as bitmaps because RemoteViews can't take them at runtime.
There are three adaptive layouts:

| Size | Shows |
| --- | --- |
| Compact (2×1, 3×1) | title + source tap target, live digits, Start/Pause |
| Medium (3×2, 4×2) | + progress ring/bar, requirement link chips, +5m / +10m, Done, Outsource |
| Expanded (4×3+) | + metadata line, checkable checklist (rows fit the height), Source button, shade/bubble toggles |

Per-widget settings: gradient/solid background, opacity, corner radius, border width/color, typography (4 fonts),
digit size, text/accent colors, progress style (bar / ring / minimal), and a visibility switch for every element.
Settings are stored per `appWidgetId`. Long-press the widget → **Reconfigure** (Android 12+), or use Settings → Home
screen widgets.

### If / Then engine (`domain/automation`)

`Trigger` + `Condition`s + ordered `Action`s, stored in Room as JSON (kotlinx.serialization). `AutomationEngine.dispatch`
is the event bus. It evaluates rules in the caller's coroutine, so work started from a broadcast finishes before the
receiver does. Chain depth is capped at 4.

* **IF:** created, started, paused, resumed, completed (done or expired), time remaining ≤ N min (0 = expired), marked
  outsourceable, source app opened, user leaves source app, screen unlocked, Do Not Disturb on/off/any, note modified
  externally, note checklist changed externally.
* **AND:** outsourceable, status, remaining ≤ / ≥, has source, shade on, bubble on, DND on, preferred AI, open
  requirements ≥ N.
* **THEN:** shade timer on/off, bubble show/hide, widget urgency color, reset urgency, create/update note, copy outsource
  prompt, outsource notification, launch source, launch requirement #N, play sound, vibrate, add snooze, log, refresh
  surfaces, alert notification.

Seeded rules (all toggleable; **Restore defaults** re-adds deleted ones):

1. Timer created → create linked Markdown note
2. Timer started → shade timer on
3. User leaves the source app while active → show bubble
4. ≤ 5 min left AND outsourceable → high-priority "Send to Claude / Gemini" notification
5. Timer completes → update note status, log timestamp, hide bubble
6. Note modified externally → refresh widget + notification
7. ≤ 10 min → amber widget · 8. ≤ 2 min → red widget + vibrate · 9. (off) back in source app → hide bubble

### Notes (`notes/`)

Choose a folder once (Settings → Notes folder). It can be in your Obsidian vault, a Markor folder or a Syncthing share.
Each timer gets `taskpulse-<id>-<slug>.md`:

```markdown
---
taskpulse_id: 12
title: "Fix coolant leak"
time_created: 2026-12-21T09:14:00-05:00
time_created_readable: "Mon, Dec 21 2026 · 9:14 AM"
reason: "Mazak #3 dripping"
outsourceable: true
ai_target: claude
timer_duration: 25m
timer_duration_seconds: 1500
time_remaining_seconds: 912
status: active
deadline: 2026-12-21T09:39:00-05:00
source:
  type: url
  label: "Work order"
  uri: "https://…"
  markdown: "[Work order](https://…)"
requirements:
  - label: "Get drawing"
    done: true
    link: "https://…"
notes: "Use the new gasket"
updated_at: …
---
# Fix coolant leak
…
## Requirements
- [x] Get drawing → [open](https://…)
- [ ] Order gasket
```

**Sync is two-way.** TaskPulse remembers the exact text it last wrote. If the file on disk is different, someone
edited it, and a three-way merge applies the edit: frontmatter first, then body checkboxes, and untouched fields keep
the app's values. Title, reason, notes, outsourceable/AI target and the checklist (labels, done state, links) all flow
back into the timer.

SAF folders can't be watched with `FileObserver`, so TaskPulse checks the files instead. It checks on app open, on
start/resume, every 30 s while a timer runs, and every 15 min through WorkManager.

**Google Keep / other apps:** timer → **Export (Keep, etc.)** opens the share sheet with a clean text version. Keep has
no public write API for third-party apps, so this is one-way.

### Outsource to Claude / Gemini (`outsource/`)

The Outsource button appears in the app, the widget, the shade, the bubble and the 5-minute nudge. It opens a sheet
with the filled-in prompt, then **Send to Claude** / **Send to Gemini**:

1. The prompt is copied to the clipboard.
2. The app opens (`com.anthropic.claude` / `com.google.android.apps.bard`). Choose "share into app" in Settings to
   pre-fill instead.
3. If the app isn't installed, the share sheet opens. **Browser** opens claude.ai (pre-filled when short enough) or
   gemini.google.com.

The template is editable in Settings → Outsource → *Edit prompt template*. Placeholders: `{{title}}` `{{reason}}`
`{{time_remaining}}` `{{deadline}}` `{{time_created}}` `{{duration}}` `{{status}}` `{{source}}` `{{requirements}}`
`{{open_requirements}}` `{{notes}}` `{{ai_target}}`.

### Updates & Feedback → `update_request.txt` (`feedback/`)

Type a suggestion and tag it (Widget, Notification, Bubble, Outsource, Notes, Automation, UI/UX, Bug). Every change
rewrites `update_request.txt` in app storage and in your notes folder. The file is grouped by category, with app
version, API level, device, Room schema version and a ready-to-send instruction header. The buttons are **Copy full
prompt**, **Share .txt**, **Send to Claude**, **Send to Gemini**, and **Archive sent**, which moves items to
`update_request_archive.txt`.

## File tree

```
apps/taskpulse-timer/
├── build.gradle.kts · settings.gradle.kts · gradle.properties · gradlew · gradle/wrapper/
└── app/
    ├── build.gradle.kts · proguard-rules.pro
    ├── schemas/…/AppDatabase/1.json            exported Room schema (migration baseline)
    └── src/
        ├── main/AndroidManifest.xml
        ├── main/java/com/taskpulse/timer/
        │   ├── TaskPulseApp.kt · AppGraph.kt   app start-up, seeding, DI graph
        │   ├── data/model/Enums.kt
        │   ├── data/db/{Entities,Daos,AppDatabase}.kt
        │   ├── data/prefs/SettingsRepository.kt     DataStore
        │   ├── data/repo/Repositories.kt
        │   ├── domain/TimerController.kt            the single writer
        │   ├── domain/automation/{AutomationModels,AutomationEngine,ActionExecutor,DefaultRules}.kt
        │   ├── service/{TimerService,NotificationController,AlarmScheduler,AlertPlayer,
        │   │            Receivers,Monitors,SurfaceCoordinator,PendingIntents}.kt
        │   ├── widget/{TaskPulseWidgetProvider,WidgetRenderer,WidgetBitmaps,WidgetUpdater,WidgetConfigActivity}.kt
        │   ├── overlay/{OverlayController,BubbleView}.kt
        │   ├── notes/{YamlLite,NoteMarkdown,NoteMerge,NoteSyncManager,NoteSyncWorker}.kt
        │   ├── outsource/{PromptBuilder,OutsourceLauncher,OutsourceActivity}.kt
        │   ├── feedback/FeedbackRepository.kt
        │   ├── launch/{Targets,SourceLauncherActivity}.kt
        │   ├── util/{TimeFmt,Async}.kt
        │   └── ui/ MainActivity · AppNav · theme/ · components/ · timers/ · automation/ · feedback/ · settings/ · log/
        ├── main/res/  layout/ (widget_compact|medium|expanded, widget_chronos, notif_timer_*) · xml/ · drawable/ · values/
        └── test/java/com/taskpulse/timer/{NotesTest,LogicTest}.kt
```

## After sideloading: permissions and battery (Android 13–15)

The first launch opens a checklist screen. You can reopen it any time from Settings → Permissions & battery.

| Permission | Why | How it's granted |
| --- | --- | --- |
| Notifications (13+) | shade timer, alerts, outsource nudge | runtime prompt |
| Alarms & reminders | on-time expiry and thresholds | on 13+ `USE_EXACT_ALARM` usually covers it. If it shows ✗, open Settings → Apps → Special app access → Alarms & reminders |
| Display over other apps | bubble; launching a source from an automation while you're in another app | system settings page |
| Usage access | "source app opened / left" triggers | system settings page |
| Unrestricted battery | stops OEM task killers from killing the timer service | battery-optimization prompt |
| Notes folder | Markdown sync + `update_request.txt` | folder picker |

* **Restricted settings (Android 13+ sideloads):** "Display over other apps" and "Usage access" can be greyed out for
  apps installed from a file. Open **Settings → Apps → TaskPulse Timer → ⋮ → Allow restricted settings**, then grant
  them.
* **Android 14/15 foreground service:** the service is `specialUse` and declares the required subtype property. It
  starts only from user actions (app, widget, notification, bubble), from exact alarms, or after boot, which are all
  allowed background-start cases. If a start is ever refused, the exact alarms still end the timer on time, and opening
  the app restores the live notification.
* **Samsung / Xiaomi / OnePlus:** besides "Unrestricted" battery, also turn off "Put unused apps to sleep" or "Pause
  app activity if unused" for TaskPulse.
* **Clipboard toast:** Android 13+ shows a "copied" confirmation whenever the outsource prompt is copied. That's
  expected.

## Schema and rule compatibility

Room schema v1 is exported to `app/schemas/`. Any schema change bumps `AppDatabase.VERSION` and adds a `Migration` to
`AppDatabase.MIGRATIONS`. There is no destructive fallback. Rule JSON decodes with `ignoreUnknownKeys`, so a stored
rule that no longer decodes is skipped instead of crashing the engine.
