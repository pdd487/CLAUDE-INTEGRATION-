# TapClicker

A tiny Android auto clicker for idle/clicker games. **17 KB APK**, no ads, no internet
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

There's one floating button. Its center is the tap spot.

| Do this | It does |
| --- | --- |
| Drag the button | Puts it on the spot you want tapped |
| Tap **▶** (blue) | Button jumps to the side of the screen, turns red **■**, and taps where it was |
| Tap **■** (red) | Stops, and the button jumps back onto the spot |
| Hold the button 1 second | Turns TapClicker fully off (turn back on in Accessibility settings) |

Speed: set "time between taps" in the app. Default 10 ms ≈ 100 taps/sec, minimum 2 ms.
If a game misses taps, go slower (20–50 ms): many games only count about one tap per
screen frame, so going faster than ~60/sec does nothing except make the phone work harder.

It stops by itself when the screen turns off.

Works on Android 7.0 and newer. **iPhone can't run this** — iOS doesn't let any app tap the
screen. On iPhone use the built-in Switch Control "recipe" instead.

## Why it's light

- One small on-screen button and nothing else (no target ring or extra windows).
- Subscribes to zero accessibility events and can't read the screen, so it sleeps unless you
  touch its button.
- Taps are sent in batches of 10–20 per system call, so the app wakes up a few times a second,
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
