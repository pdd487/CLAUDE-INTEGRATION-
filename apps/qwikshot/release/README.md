# QwiKShot, QwiKScan & QwiKSnap downloads

Three floating bubbles for Android 9 or newer. Install any or all of them; they
don't interfere with each other.

| App | Tap the bubble to… | Download |
| --- | --- | --- |
| **QwiKShot** | take a screenshot | **[QwiKShot-1.0.1.apk](QwiKShot-1.0.1.apk)** (2.3 MB) |
| **QwiKScan** | scan a document into Google Drive | **[QwiKScan-1.1.0.apk](QwiKScan-1.1.0.apk)** (2.4 MB) |
| **QwiKSnap** | take a photo with the back camera | **[QwiKSnap-1.0.0.apk](QwiKSnap-1.0.0.apk)** (3.0 MB) |

## QwiKShot

A floating bubble that takes a screenshot when you tap it, the same as pressing
Volume Down + Power. The bubble hides itself first, so it is never in the
picture. QwiKShot has no internet permission and collects no data.

SHA-256: `7832830d0ce59217fe68e51ad9cf32cc838bba07b99330e96f23837db01d4970`

## QwiKScan

A floating bubble that opens Google Drive's document scanner when you tap it,
from any screen. Needs the Google Drive app. Pick a Drive folder in Step 3 and
every scan saves straight into it. Step 4 ("Name files with Claude") is
optional and only works with your own Claude routine; skip it otherwise.
QwiKScan's only internet use is that optional Step 4.

SHA-256: `da45c254f23142b8be43ba1bc82cc86fde50056f2e98319d5aaf599664b1f0ba`

## QwiKSnap

A floating bubble that takes a photo when you tap it. It focuses on the middle
of what the phone is pointed at, takes the picture with the back camera, shows
it for a second, and goes back to the app you were in. Photos go to the
**QwiKSnap** album in your gallery, named like `11.08_Photo_181530.jpg`
(month.day, then the time). QwiKSnap has no internet permission and collects
no data.

SHA-256: `68ed1d2fd9ef9acd85259dc6309205319e5ae0da01cab8912c20a8a3b115953d`

## Install

1. Open the APK on the phone. If asked, allow your browser or file manager to
   **install unknown apps**.
2. If Google Play Protect warns about an unknown developer, tap
   **More details → Install anyway**. (The app isn't from the Play Store.)
3. Open the app → **Step 2** → **Open Accessibility settings** → turn on
   **QwiKShot bubble** (or **QwiKScan bubble** / **QwiKSnap bubble**).
   - Android 13+ with the switch greyed out ("Restricted setting"): in the app
     tap **Open App info** → **⋮** (top corner) → **Allow restricted settings**,
     then turn the service on.
4. **QwiKScan only:** back in the app, **Step 3** → **Choose a Drive folder**
   (optional; without it Drive asks where to save each scan).
   **QwiKSnap only:** **Step 3** → **Allow camera**.
5. The bubble appears. Tap it to take a screenshot (QwiKShot), scan a document
   (QwiKScan) or take a photo (QwiKSnap); drag it to move it; drop it on the ✕
   to hide it; long-press it for settings.
