# Viittomat (Android, for Google Play)

One app for Google Play:

- **Viittomat** (launcher icon): https://viittomat.com full screen as a Trusted Web Activity (Chrome, no address bar).
  Needs `https://viittomat.com/.well-known/assetlinks.json` to list `com.viittomat.app` with the signing certificate's
  SHA-256 (and, on Play, the Play App Signing certificate too).
- **Pikahaku widget**: a search bar on the Home screen. Tap the bar to type, tap the mic to speak. Pikahaku opens as a
  small floating card (a transparent activity), so it needs no "draw over other apps" permission and no foreground service.
  Also as long-press shortcuts on the icon (Puhehaku, Kirjoita sana).

Permissions: INTERNET, RECORD_AUDIO (asked the first time the mic is used).

Built by GitHub Actions (`.github/workflows/android-app.yml`): unsigned APK + AAB in a draft release; signed outside CI.
The old standalone Pikahaku (`android/`, com.viittomat.pikahaku) stays as it is until this app is on Play.
