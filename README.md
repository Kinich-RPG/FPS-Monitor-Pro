# FPS Monitor Pro — Customizable Android HUD

## Custom color formats
The customization screen supports:
- HEX: `#8CFF46`
- RGB: `rgb(140, 255, 70)`
- HSL: `hsl(96, 100%, 64%)`

Choose the input format from the format selector, enter a matching color value, and save. The app validates the selected format and stores the normalized HEX color for the floating overlay.

## Other customization
Custom overlay name, font family, overlay scale (70–150%), draggable HUD, and individual switches for all nine metrics.

## Metrics
FPS, AVG FPS, LOW 1%, CPU usage, GPU usage, RAM usage (MB), CPU temperature, GPU temperature, and battery temperature.

## Measurement notes
Unsupported FPS and device-specific CPU/GPU telemetry show N/A. RAM usage is calculated from Android system memory information. Battery temperature is read from Android when available.

## Build
Open in Android Studio with JDK 17 and Android SDK Platform 35, sync Gradle, then Build > Build APK(s). The GitHub Actions workflow is included. This archive contains source code, not a precompiled APK.

## App icon
The provided FPS Monitor Pro icon is installed as the launcher icon, including legacy density assets and Android adaptive icon resources. The manifest references `@mipmap/ic_launcher` and `@mipmap/ic_launcher_round`.

## Overlay visibility and label customization
- Master `ENABLE ALL OVERLAY` switch starts/stops the complete floating HUD.
- `Show Overlay Name` and `Show Device Name` independently show/hide those header rows.
- Device name is editable.
- Each of the nine metrics has its own visibility toggle and editable custom label.
- Saved header and metric labels are applied when the HUD is restarted.


## Shizuku Wireless Debugging integration (initial stage)

- Adds the official Shizuku API and provider (13.1.5).
- Adds ShizukuProvider to the Android manifest.
- Adds a Shizuku diagnostics section to the app UI.
- Requests the app's Shizuku permission and displays the Shizuku server UID.
- Explicitly identifies UID 2000 as ADB Shell and UID 0 as Root.
- Does not assume Root access.
- This stage does NOT yet implement SurfaceFlinger FPS collection, KGSL GPU telemetry, thermal sensor mapping, or a live telemetry engine. Those require device-side diagnostics and per-node permission validation.

## Live HUD refresh update

The overlay now refreshes visible metric values periodically (default: 1 second; internal preference key `refresh_interval`, bounded to 500–5000 ms). RAM and battery temperature are refreshed live. CPU usage is estimated from Linux `/proc/stat` aggregate counters when readable. CPU/GPU thermal values are shown only when matching thermal-zone `type` and `temp` files are readable. FPS, AVG FPS, LOW 1%, and GPU usage remain `N/A` until a reliable device/game-specific telemetry provider is implemented. This update is source-level and has not been compiled or tested on the Lenovo device.


## Shizuku Telemetry Provider (experimental)
- Adds an AIDL-backed Shizuku UserService using the Shizuku shell identity (UID 2000 when started via Wireless Debugging).
- Best-effort read-only sampling of `/proc/stat`, Qualcomm KGSL `gpubusy`, and matching thermal zones.
- CPU/GPU/thermal fields return `N/A` when paths are missing or access is denied.
- FPS / AVG FPS / LOW 1% remain `N/A`; per-game SurfaceFlinger frame attribution is not implemented.
- Requires Gradle compilation and device validation; no root access is assumed.

## Experimental SurfaceFlinger / GPU telemetry update
- The Shizuku UserService now attempts to read SurfaceFlinger layer latency history and estimate frame rate from recent presentation timestamps.
- AVG FPS and LOW 1% are calculated from the recent successful FPS samples (the slowest 1% of those samples for LOW 1%). These are best-effort estimates, not guaranteed per-game metrics.
- SurfaceFlinger layer visibility and `--latency` availability vary by Android/ROM. If no suitable layer history is exposed, FPS fields remain `N/A`.
- Qualcomm KGSL `gpubusy` is sampled using deltas between readings rather than a since-boot ratio. The first sample is `N/A`; unsupported paths or denied access remain `N/A`.
- CPU/GPU temperature detection checks thermal-zone type names and readable temperatures. Android vendors may use opaque sensor names, so missing or ambiguous sensors remain `N/A`.
- This is experimental source code. It has not been Gradle-compiled or validated on a Lenovo Legion Y700 Gen 3 in this environment. SurfaceFlinger FPS must be checked on the actual tablet and in the target game.


## Universal Android compatibility (v1.1.0)

- Minimum Android version: **Android 8.0 Oreo (API 26)**.
- Target SDK: **35** (Android 15 target); devices running newer Android releases may install it subject to platform compatibility and permission rules.
- Phone and tablet orientations are no longer forced to landscape; the activity follows the device orientation.
- Shizuku is optional for the basic app. Features requiring Shizuku must be granted separately by the user.
- Device brands and chipsets expose different telemetry interfaces. FPS, GPU usage, and CPU/GPU temperature are best-effort and may show `N/A` on unsupported or restricted devices.
- Floating HUD requires the user to grant Display over other apps permission. Android foreground-service and notification behavior varies by OS version and manufacturer.

Supported target families include Samsung, Xiaomi/Redmi/POCO, Lenovo, OnePlus, OPPO, vivo, Motorola, Google Pixel, and other Android devices meeting the minimum API level. This is a compatibility target, not a claim that every telemetry sensor works on every model.

## Build universal source

Use JDK 17 and Android SDK Platform 35. Open this project in Android Studio or run `gradle assembleDebug`. The output is a universal APK for the configured applicationId; this ZIP contains source code, not a prebuilt or device-tested APK.


## Latest source update
- Shizuku UserService is exposed through an Android Service binder, which is required for binding.
- Added RGB slider color pickers for HUD accent, each metric label, and each metric value.
- GPU usage probes additional Qualcomm/devfreq load paths where readable.
- FPS/CPU/GPU values remain best-effort and can still show N/A when Android/OEM permissions or telemetry nodes are unavailable.


## Shizuku telemetry fix (v1.1.1 source update)

- Reworked `TelemetryUserService` to extend the generated AIDL `Stub` directly. Shizuku UserService classes must be Binder implementations, not Android `Service` subclasses.
- Added the reserved AIDL `destroy()` transaction so Shizuku can clean up the remote process.
- Added the required `processNameSuffix("telemetry")` to `UserServiceArgs`; Shizuku requires a process name suffix.
- FPS sampling now filters SurfaceFlinger layers for the currently resumed app. It remains best-effort and can show N/A when the firmware does not expose usable layer latency.
- CPU/GPU telemetry remains read-only and permission-dependent. GPU values may remain N/A if the firmware blocks KGSL/devfreq counters.

This source archive has not been compiled or tested on a Lenovo Legion Y700 Gen 3. A successful GitHub Actions build and on-device test are still required.
