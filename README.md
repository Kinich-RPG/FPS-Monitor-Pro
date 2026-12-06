# Windows Cursor Studio

Android starter project for Lenovo Legion Y700 Gen 3 / ZUI. Dark UI, Shizuku connection checks, and a pointer-speed settings test.

## Current scope
- Kotlin + Jetpack Compose
- Shizuku API integration
- Read/write Android `system.pointer_speed` through Shizuku (after user grants permission)
- Restore pointer speed to Android's default value

## Important limitation
This project does **not** yet replace the native Android pointer image with a Windows 11 white cursor. Shizuku shell permission is not root or platform signing. Native pointer artwork replacement depends on the device framework/ROM and must be verified for the exact ZUI build before attempting a system overlay or framework modification.

## Build
Requires JDK 17 and Gradle 8.13:
```bash
gradle :app:assembleDebug
```
GitHub Actions builds a debug APK on pushes to `main` or manual workflow dispatch.

## Device target
- Lenovo Legion Y700 Gen 3
- Android 16 / ZUI 17.5.10.031 (as shown in the supplied device screenshot)

## Safety
No framework files are modified. Do not install unverified framework overlays or replace `framework-res.apk`.
