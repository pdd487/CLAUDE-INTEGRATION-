# TapClicker

A tiny Android auto clicker for idle/clicker games. **21 KB APK**, no ads, no internet
permission, no libraries.

## Install

1. Get `TapClicker.apk` (in this folder) onto the phone and open it. Allow "install unknown apps"
   for your browser or file manager when Android asks.
2. Open **TapClicker** → **Open Accessibility settings** → find TapClicker (it may be under
   "Installed apps" or "Downloaded apps") → turn it on.
   - Switch greyed out / "Restricted setting"? Settings → Apps → TapClicker → ⋮ (top right)
     → **Allow restricted settings**, then try again. Android does this to every sideloaded
     accessibility app.

## Use

On screen you get a yellow **⊕ target** and a small bar: **[ ▶ START ] [ ✕ ]**.

| Do this | It does |
| --- | --- |
| Drag the **⊕ target** | Picks the spot to tap |
| Press **▶ START** | Starts tapping. The target is removed from the screen while clicking |
| Press **■ STOP** | Stops. The target comes back |
| Press **✕** | Closes TapClicker completely. Turn it back on from the app |
| Drag the bar | Moves it out of the way |

Speed is two settings in the app:

- **Fingers** (1, 2, 3, 5, 10): how many fingers press the spot at the same instant. Most
  games count each finger, so this multiplies your taps.
- **Taps per second, per finger** (10 to 500).

Total = fingers × taps per second. One finger past ~60/sec mostly gets ignored by games
(they read touches once per screen frame), so add fingers to go faster. If a game misses
taps, use fewer fingers or a lower speed.

It stops by itself when the screen turns off.

Works on Android 7.0 and newer. **iPhone can't run this** — iOS doesn't let any app tap the
screen. On iPhone use the built-in Switch Control "recipe" instead.

## Why it's light

- Graphics acceleration is off for the whole app, so the GPU driver is never loaded into its
  memory.
- While clicking, the only thing on screen is one small, plain, opaque bar. The target is
  removed (not just hidden), and nothing redraws.
- Subscribes to zero accessibility events and can't read the screen, so it sleeps unless you
  touch its button.
- Taps are sent in batches of up to 20 finger-presses per system call, so the app wakes up a few times a second,
  not once per tap.
- The tap batch is built once at start and reused: no memory allocated while clicking.
- Nothing on screen redraws while clicking (no counters, no animations).
- No background threads, timers, wake locks, network, or notifications.

## Build

```bash
ANDROID_HOME=/path/to/android-sdk ./build.sh
```

Needs a JDK and the SDK's `build-tools;35.0.0` + `platforms;android-35`. No Gradle. The APK is
signed with `~/.android/tapclicker.jks` (made on first build). Builds signed with a different
key won't install over the old one — uninstall first.
