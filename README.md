# Aurora Float

A lightweight edge sidebar and floating-window launcher for Android phones that ship without native freeform or floating windows (for example, entry-level Redmi / HyperOS devices and stripped-down Android builds).

> **Shizuku required.** Aurora Float does not need root, but it relies on [Shizuku](https://shizuku.rikka.app/) (started via Wireless Debugging or ADB) to create virtual displays and forward touch and key input into each window.

<p align="center">
  <img src="docs/screenshots/multi-window.jpg" alt="Three floating windows running at the same time in Aurora Float" width="320" />
</p>

## Download

Grab the latest APK from the [Releases page](https://github.com/michinini/aurora-float/releases/latest).

Once installed, the app checks GitHub Releases on launch and prompts when a newer build is posted. Tapping **Update** downloads the APK and hands it directly to Android's package installer after you grant **Install unknown apps**.

## What it does

- Thin, draggable frosted side handle with a spring-animated smoked liquid-glass drawer that only lists the apps you pin
- Pure OLED black settings interface with translucent liquid-glass surfaces, optical monochrome glyphs, and a centered expanding status pill
- Up to 3 floating windows open at the same time, with independent multi-touch input (`FLAG_SPLIT_TOUCH`) so switching between windows does not pause or reload them
- Direct dragging on side edges, bottom bar, or lower corners to resize freely
- Locked display density while resizing and direct surface scaling for minor aspect changes, keeping video playback from resetting on resize
- Quick aspect presets (`9:16`, `9:19`, `16:9`) and per-window opacity controls in smoked glass popovers under the top bar pill
- Offscreen minimize-to-bubble that leaves the underlying virtual display active so apps resume immediately without a black flash or video reload
- Fullscreen handoff button, close button that removes the task and force-stops the app, and automatic window dismissal when an app is cleared from Android Recents
- Choice between `SurfaceView` (zero-copy hardware overlay, default) and `TextureView`, plus configurable render scale (`60%`, `75%`, `100%`), frame cap (`30`, `60`, `Max`), layout fitting, and base DPI
- Plain Java with Android framework APIs and Shizuku — no Gradle wrapper bloat, APK is around 214 KB

## Requirements

- Android 11 (API 30) or newer
- [Shizuku](https://shizuku.rikka.app/) running on the device (Wireless Debugging or USB ADB)
- **Display over other apps** permission
- **Unrestricted battery** for **both Aurora Float and Shizuku** (recommended so Android or OEM battery savers do not stop the sidebar handle or Shizuku bridge in the background)
- **Install unknown apps** permission (optional, only used for in-app updates)

## Setup

1. Install and start **Shizuku**.
2. Download and install `AuroraFloat.apk` from [Releases](https://github.com/michinini/aurora-float/releases/latest).
3. Open **Aurora Float**, approve the Shizuku request, and enable **Display over apps**. For better stability, set both **Aurora Float** and **Shizuku** to unrestricted battery in Android's app settings.
4. Pick the apps you want under **Pinned apps**.
5. Turn on **Edge handle**.

After updating the app to a release that updates the background display service, toggle **Edge handle** off and back on once so Shizuku binds the new version.

## Controls

- **Edge handle:** tap or swipe inward to open your pinned apps; press and hold to slide it up or down the screen edge.
- **Window bar:** drag to move, tap the center pill for opacity and `9:16` / `9:19` / `16:9` ratios, or use the back, rotate, minimize, and close icons.
- **Minimized bubble:** tap to bring the window back, or drag it down to the bottom target to close and stop the app.
- **Overlapping windows:** tapping inside any window interacts with it directly without stealing focus or flickering. Drop a window after dragging its top bar (or pick it again from the sidebar) to move it above an overlapping window.

## Building from source

The project builds directly with `aapt2`, `javac` (JDK 11+ bytecode target), `d8`, `apksigner`, and Python 3 (for 4-byte alignment of `resources.arsc` and `classes*.dex`).

Place an Android SDK platform stub JAR (`android.jar`, API 35 tested) at `tools/android.jar` (or set `ANDROID_JAR`), then run:

```sh
sh build.sh
```

The Shizuku 13.1.5 AAR/JAR bindings live in `libs/`. You can point the script at your own signing keystore via environment variables:

```sh
KEYSTORE_PATH=/path/to/release.jks \
KEY_ALIAS=mykey \
KEYSTORE_PASS=changeit \
sh build.sh
```

Keep reusing the same keystore for public releases; otherwise Android will reject in-place updates with a signature conflict.

## Notes

- Built and tested primarily on a Redmi 14C (MediaTek MT6769, HyperOS 3 / Android 16). Behavior can vary on ROMs that restrict secondary virtual displays.
- On Xiaomi / HyperOS devices, also enable **USB debugging (Security settings)** in Developer options and allow **Autostart** + **Unrestricted** battery for both Shizuku and Aurora Float. If an older Shizuku build (such as `13.5` on Android 16) fails to bind `UserService`, Aurora Float automatically falls back to a direct Shizuku `app_process` bridge.
- Because Shizuku runs without root, Android stops it on reboot until you start it again.
- Keeping a minimized window live avoids reload flashes and lets video resume immediately, which also means playing media keeps running until you pause or close it.
- If two floating video apps play audio at the same time and one pauses the other, that is standard Android audio focus behavior controlled by those apps.
- The application ID remains `com.local.oneedge` for upgrade compatibility with earlier personal builds.
- In-app updates only accept HTTPS downloads from GitHub release hosts and check the APK ZIP signature before passing the file to `PackageInstaller`.

## License

[MIT](LICENSE)
