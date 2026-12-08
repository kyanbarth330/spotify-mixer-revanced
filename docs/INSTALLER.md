# Installer prototype v0.1

The Android app can select a local APK using the system file picker. It checks the APK size, ZIP entries and package name reported by Android, and displays a SHA-256 digest. It recognizes newer numeric Spotify versions during inspection and retains 9.1.90.2270 as the version studied for the UI patch.

**It does not yet patch or install Spotify.** The patch/install buttons are deliberately disabled. ZIP structure validation does not establish APK authenticity or Spotify package identity.

To build: GitHub Actions > Build Android patcher prototype > Run workflow; download the artifact ZIP and extract the debug APK.

Future work:
- Verify the Spotify signing certificate and patch compatibility before enabling patching.
- Implement a compatible UI-only bytecode/resource patch.
- Rebuild, zipalign and sign locally on device.
- Request Android package installation with explicit user approval.
- Handle signature mismatch and existing installation safely.

Never distribute Spotify's original APK or private signing keys in this repository.
