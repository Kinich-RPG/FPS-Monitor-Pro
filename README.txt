Windows Cursor Studio 0.2.0 - Native Cursor Experiment Patch

Files in this ZIP are replacement files. Copy them into the matching paths in your Android project, replacing the existing files.

What this adds:
- Apply Windows 11 White Cursor (experimental system-wide InputManager call via Shizuku)
- Restore Android Default Cursor
- Native cursor API compatibility status
- Keeps existing pointer-speed controls

Important:
This uses hidden Android framework APIs through the Shizuku user-service process. It may be blocked by Android 16 or Lenovo ZUI 17. If blocked, the app should show the error instead of silently claiming success. The restore button requests Android's default arrow icon.

Version: 0.2.0
