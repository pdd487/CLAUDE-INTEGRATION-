# QwiKShot, QwiKScan & QwiKSnap

Three floating-bubble apps for Android 9–15, built from one codebase:

| App | Package | Tap the bubble to… | Bubble |
| --- | --- | --- | --- |
| **QwiKShot** | `com.qwikshot.app` | take a screenshot (same as **Volume Down + Power**) | slate, camera reticle |
| **QwiKScan** | `com.qwikscan.app` | open **Google Drive's document scanner** | blue, document + amber scan line |
| **QwiKSnap** | `com.qwiksnap.app` | **take a photo** with the back camera | red, camera + yellow flash dot |

They install side by side, each with its own bubble, settings and
accessibility switch. Everything else is identical: drag to move, snap to the
nearest edge, idle fade, drag onto ✕ to hide, long-press for the dashboard.

## Install on a phone

1. Copy the APK to the phone and open it. Allow "Install unknown apps" for
   whatever app you opened it from.
2. Open the app (**QwiKShot**, **QwiKScan** or **QwiKSnap**).
3. **Step 2 – Accessibility service** → *Open Accessibility settings* → turn on
   **QwiKShot bubble** / **QwiKScan bubble** / **QwiKSnap bubble**.
   - **Android 13+ and the switch is greyed out ("Restricted setting")?**
     That is Android protecting sideloaded apps. Tap *Open App info*, tap the
     **⋮** menu in the top corner → **Allow restricted settings**, then go back
     and turn the service on.
4. The bubble appears. Step 1 (overlay permission) is optional. It is only a
   fallback for ROMs that refuse accessibility overlays.
5. **QwiKScan only – Step 3, Google Drive:** tap **Choose a Drive folder** and
   pick the folder (for example `J&M_Temp`). Every scan then saves straight
   into it. Skip this and Drive asks where to save after each scan.
6. **QwiKSnap only – Step 3, Camera:** tap **Allow camera**. (If you skip it,
   the first bubble tap asks instead.) **Flash when it is dark** is off by
   default; turn it on to let the camera fire the flash in dim spots.

## Take a photo with QwiKSnap

Tap the red bubble over any app. QwiKSnap opens its own camera screen,
focuses on the middle of the frame, takes the photo with the back camera,
shows it for about a second, and goes back to the app you were in. About
1–2 seconds from tap to photo.

- **Where photos go:** the phone's gallery, album **QwiKSnap**
  (`DCIM/QwiKSnap`), already named the way the Name-files routine names
  photos: `11.08_Photo_181530.jpg` (month.day, then the time to the second).
- **Tap the thumbnail** while it shows to open the photo in your gallery app.
  **✕** or Back cancels before the shot.
- **Sound:** the shutter click plays unless the phone is on silent or vibrate
  (in countries that require the sound, Android plays it anyway).
- **Lock screen:** the bubble works there too, like the phone's own camera
  shortcut. While locked, the thumbnail does not open the gallery.
- **Hold it sideways** for a landscape photo; the picture comes out the way
  you held the phone, even with auto-rotate off.
- **Getting photos into Google Drive:** QwiKSnap saves on the phone only. To
  back them up, open Google Photos → *Library* → **QwiKSnap** → turn on
  *Backup*.

Why its own camera screen and not your camera app: Android doesn't let one
app press another app's shutter button. Opening the camera app would still
leave you to tap the shutter yourself.

## Name files with Claude (QwiKScan, Step 4)

A **Name files** button on the home screen. One tap starts a Claude routine
that goes through Google Drive and renames generic files (`Screenshot_…`,
`IMG_…`, `PXL_…`, `Scanned_…`, `20261106_153312.jpg`, `Untitled…`) to
**`MM.DD_Subject`**, e.g.
`Screenshot_20261002_192714_Chrome.jpg` → `10.02_Google_Sign-in_Error_403_Drive_Bridge.jpg`.
Files that already have real names are never touched.

- **What Claude reads:** Drive's own text recognition and image labels for
  photos and screenshots, and the text of PDFs and Docs. Photos with no text
  get the uniform fallback `MM.DD_Photo_HHMMSS`.
- **J&M machines:** a Center number visible in the picture goes first,
  `11.06_00255_Spindle_Alarm_1013.jpg`. It is never guessed from a model name.
- **Privacy:** account numbers, amounts, addresses, phone numbers, emails and
  private people's names never go into a file name. Banking screenshots get a
  generic name.
- **Limits:** only Google Drive. Claude can't see files that exist only on the
  phone, so upload or back them up to Drive first. At most 40 files per run by
  default.
- **Preview:** *Preview (no renaming)* runs the same routine as a dry run and
  lists the names it would use.

### One-time setup

The routine **Name my files** already exists on the account (id
`trig_01GQ32KBeReuuNKHTSERdf3R`, on-demand only, push notification when a run
finishes). Its prompt is kept in [`routines/name-my-files.md`](routines/name-my-files.md).
To change the naming rules, edit that file, then paste it into the routine.

1. On **claude.ai/code/routines**, open **Name my files**.
2. **Add the Google Drive connector** to the routine. It was created without
   connectors, and it can't see Drive until this is done.
3. Under the routine's triggers, add an **API** trigger and tap **Generate
   token**. Copy the URL and the token; the token is shown only once.
4. In QwiKScan, Step 4: paste both, then **Save**.
5. Tap **Preview (no renaming)** once and check the list in the Claude app.
   Then **Add button to home screen**. Long-pressing the QwiKScan icon also
   offers **Name files**.

How the button works: `NameFilesActivity` has no screen. It sends
`POST https://api.anthropic.com/v1/claude_code/routines/{trig_id}/fire`
(`Authorization: Bearer <token>`, `anthropic-version: 2023-06-01`) and closes.
The token can only start this one routine and can't read anything; it is kept
in the app's private storage, which is excluded from backups. Each run uses
your Claude subscription like any Claude Code session. Routines accept up to
30 starts an hour.

## Using the bubble

| Gesture | What it does |
| --- | --- |
| **Tap** | QwiKShot: screenshot (the bubble hides itself first so it's never in the picture). QwiKScan: opens Drive's scanner. QwiKSnap: takes a photo. |
| **Drag** | Moves it. Let go and it snaps to the nearest side, 8 dp from the edge. |
| **Drag onto ✕** | A target appears at the bottom while dragging. Drop the bubble on it to hide it. Turn it back on from the app. |
| **Long-press** (0.6 s) | Opens the app's dashboard. |

After 3 seconds untouched the bubble fades to the idle opacity; any touch
brings it back. Dashboard sliders change the bubble live: **size** 40–72 dp,
**idle opacity** 20–100 %, and in QwiKShot the **hide delay before screenshot**
50–300 ms (raise it if the bubble ever shows up in a screenshot). QwiKScan
docks a little lower by default, and QwiKSnap lower still, so all three
bubbles can share an edge.

## Build

Needs JDK 17+ and the Android SDK (platform 35). Android Studio provides both.

```bash
cd apps/qwikshot
echo "sdk.dir=$HOME/Android/Sdk" > local.properties   # or export ANDROID_HOME
./gradlew assembleRelease     # all three apps, R8-shrunk (2–3 MB each)
./gradlew assembleShotRelease # QwiKShot only
./gradlew assembleScanRelease # QwiKScan only
./gradlew assembleSnapRelease # QwiKSnap only
```

| Output | Path |
| --- | --- |
| QwiKShot | `app/build/outputs/apk/shot/release/app-shot-release.apk` |
| QwiKScan | `app/build/outputs/apk/scan/release/app-scan-release.apk` |
| QwiKSnap | `app/build/outputs/apk/snap/release/app-snap-release.apk` |

Use `assembleDebug` (or `assembleShotDebug` / `assembleScanDebug` /
`assembleSnapDebug`) for debug builds.

### Release signing

Without extra setup, release builds are signed with the debug key so they
install straight away. To sign with your own key, copy
`keystore.properties.example` to `keystore.properties` (git-ignored), fill it
in, and rebuild. Android only installs an update over an existing copy if both
are signed with the same key. If you switch keys, or move to a build from
another machine, uninstall the app first.

## How it works

All three apps are the same `QwiKShotAccessibilityService`. It draws the bubble as
a `TYPE_ACCESSIBILITY_OVERLAY` window, which floats over every app with no extra
permission, no foreground service and no notification. The service config
subscribes to only the rarest event type and cannot read window content
(`canRetrieveWindowContent="false"`), so nothing runs between touches. The
`shot`/`scan`/`snap` product flavor (`BuildConfig.DRIVE_SCAN_MODE`,
`BuildConfig.CAMERA_MODE`) decides what a tap does; flavor resources in
`src/scan/res` and `src/snap/res` swap the name, colors and icons.

**QwiKShot tap**

```
bubble INVISIBLE + not touchable
  └─ wait hide delay (100 ms) ─▶ performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
                                   └─ wait 600 ms ─▶ bubble VISIBLE + haptic CONFIRM
```

No MediaProjection. That API shows a consent dialog every session and keeps a
capture pipeline running; the global action is the system's own screenshot path.

**QwiKScan tap** (`DriveScan.kt`)

```
folder chosen?  yes ─▶ ScanToDriveActivity (data = Drive's folder URI) ─▶ scanner, saves to that folder
                no  ─▶ action SCAN_DOCUMENT ─▶ Drive's scanner, Drive asks where to save
Drive missing        ─▶ toast; dashboard offers "Get Google Drive"
```

Accessibility services are exempt from Android's background activity-start
limits, so the scanner opens on top of whatever app is showing.

**QwiKSnap tap** (`src/snap/…/CaptureActivity.kt`, CameraX 1.4.2)

```
CaptureActivity (own task, not in Recents) ─▶ bubble hides
  └─ back camera bound: Preview + ImageCapture ─▶ preview STREAMING
       └─ 300 ms for exposure ─▶ focus + meter on the centre (up to 1.5 s)
            └─ takePicture ─▶ onCaptureStarted: white flash, shutter sound, haptic
                 └─ saved to MediaStore DCIM/QwiKSnap/MM.DD_Photo_HHMMSS.jpg
                      └─ thumbnail 1.2 s ─▶ finishAndRemoveTask ─▶ previous app, bubble back
```

CameraX is only a dependency of the `snap` flavor (`snapImplementation`), so
QwiKShot and QwiKScan don't carry it. The service starts the activity by class
name, which lets the other flavors compile without it. The activity tells the
service when it shows and closes (`setCaptureScreenShowing`) so the bubble
isn't drawn over the camera. It handles rotation itself (`configChanges`) so
turning the phone mid-shot doesn't restart the camera, and an
`OrientationEventListener` sets the photo's rotation from how the phone is held.
Android 9 needs `WRITE_EXTERNAL_STORAGE` to add to the gallery; Android 10+
saves through MediaStore with no storage permission.

## Google Drive integration

Drive has no documented API for "open the scanner". QwiKScan uses only
components that Drive **exports** for other apps, found by reading the manifest
and bytecode of **Google Drive 2.26.447.0** (versionCode 214723026, targetSdk 37).
If a Drive update breaks QwiKScan, re-check these first:

| Drive component | Exported | What QwiKScan uses it for |
| --- | --- | --- |
| `…common.androidshortcuts.CreateDocumentScanShortcutActivity` | yes, `CREATE_SHORTCUT` | Step 3 folder picker. It's the same thing a home-screen launcher calls to add Drive's "scan to folder" shortcut. |
| `…common.androidshortcuts.ScanToDriveActivity` | yes, no filters | Tap with a folder set. Needs the folder URI as intent data. |
| `…drive.capture.DocScannerExportedActivity` | yes, `SCAN_DOCUMENT` | Tap with no folder set. |
| `…drive.capture.DocScannerActivity` | **no** | The scanner itself. The launcher's "Scan" shortcut targets it directly, which other apps can't do. |

What the bytecode shows (read with `dexdump`; Drive classes are in
`classes2.dex`, the androidx shortcut helpers in `classes.dex`):

- `CreateDocumentScanShortcutActivity.r(EntrySpec)` builds
  `Intent(ScanToDriveActivity).setAction(MAIN).setData(folderUri)` with flags
  `NEW_TASK | CLEAR_TOP | SINGLE_TOP`, then returns it through androidx
  `createShortcutResultIntent` (`Lelm;.a`), which adds the legacy
  `EXTRA_SHORTCUT_INTENT` / `EXTRA_SHORTCUT_NAME` extras. QwiKScan stores only
  the component and data URI from that, and only if they point back into Drive.
- `ScanToDriveActivity.onCreate`: no data URI → Drive's "Unable to open
  document" message (branch at `0x0034`). With a URI, `Ljyc;.a` → `psk.bH(…, 3)`
  builds `DocScannerActivity` with `accountName` and `collectionEntrySpec`
  (the destination folder). A trashed folder opens Drive's trash dialog; a
  deleted one shows "Folder: … is deleted." Fix either by picking the folder again.
- `DocScannerExportedActivity.onCreate` is a trampoline:
  `getIntent().setClassName(DocScannerActivity)`, `startActivity`, `finish`.
  `DocScannerActivity` never checks the action. It reads `accountName`
  (default: last-used account) and the optional `collectionEntrySpec`.
- No caller-identity checks in any of these classes.
- Drive targets API 37, so on Android 14+ intents to its exported components
  must match a declared filter. QwiKScan sends `SCAN_DOCUMENT` with no data,
  which matches the trampoline's first filter. The launcher shortcut's own
  `SCAN_DOCUMENT_FROM_SHORTCUT` action would be rejected.

## Limits

- Apps that block screenshots (most banking apps, some video apps, incognito
  tabs) block QwiKShot too. Android shows its usual "can't take screenshot"
  message. That refusal happens inside the system after QwiKShot's request is
  accepted, so the bubble still gives its normal confirm pulse. QwiKShot's own
  "Screenshot failed" toast and double-buzz only appear when Android rejects the
  request outright.
- QwiKScan depends on Drive's exported components above. If a future Drive
  removes them, the bubble falls back to opening Drive's home screen and says so.
- Bubbles float over the lock screen too, like any accessibility overlay.
- QwiKSnap always uses the back camera with auto focus and exposure. No zoom,
  front camera or video. If another app is using the camera (a video call),
  it says so and closes.

## Layout

```
app/src/
├── main/                                  shared by all three apps
│   ├── AndroidManifest.xml
│   ├── java/com/qwikshot/app/
│   │   ├── QwiKShotAccessibilityService.kt   overlay, touch physics, tap actions
│   │   ├── DriveScan.kt                      Google Drive scanner launch + folder picker
│   │   ├── ClaudeRoutine.kt                  starts the "Name my files" Claude routine
│   │   ├── NameFilesActivity.kt              home-screen "Name files" button (no UI)
│   │   ├── SnapPhotos.kt                     QwiKSnap permissions + photo names
│   │   ├── MainActivity.kt                   dashboard
│   │   └── QwiKShotPrefs.kt                  shared settings + ranges
│   └── res/                              QwiKShot look (slate/teal)
├── scan/                                  QwiKScan overrides
│   ├── AndroidManifest.xml                Drive <queries>, internet, Name files activity
│   └── res/                               name, blue/amber colors, scan glyph, icons, shortcuts
└── snap/                                  QwiKSnap additions
    ├── AndroidManifest.xml                camera permission, CaptureActivity
    ├── java/com/qwikshot/app/CaptureActivity.kt   one-tap camera screen
    └── res/                               name, red/yellow colors, camera glyph, icons, capture layout
routines/name-my-files.md                  the Claude routine's prompt (source copy)
```
