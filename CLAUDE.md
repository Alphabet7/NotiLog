# PixelApps

Personal Android apps for one device: a Google Pixel 10 Pro XL (Android 16+). Not for the Play Store.
The owner wants finished work, not check-ins: build, push, let CI go green, report the result.

## Layout
- `core/`: shared design system (`com.prabhjot.core.ui`): `AppTheme` (Material 3 Expressive,
  dynamic color, expressive motion), `Motion` springs, `springPress`, `staggeredEntrance`,
  `segmentShape`, `ShapeBadge`; and `com.prabhjot.core.update.UpdateBanner(slug)`, a self-updater that
  checks GitHub releases on every resume and installs via PackageInstaller (put it at the top of every app). Every app depends on `project(":core")`, which exposes
  Material 3 1.5, Compose, lifecycle and coroutines via `api`.
- `apps/<name>/`: one folder per app. Any folder with a `build.gradle.kts` is included automatically
  (see `settings.gradle.kts`). Copy `apps/notilog/build.gradle.kts` as the template for a new app.

## Conventions
- Kotlin + Jetpack Compose only. Material 3 Expressive everywhere; motion via `core` springs.
- minSdk 31, compileSdk 37, targetSdk 36. AGP 9 built-in Kotlin: don't apply `kotlin-android`.
- Package / applicationId: `com.prabhjot.<name>`.
- versionCode/versionName come from `GITHUB_RUN_NUMBER`; never bump them by hand.
- Release builds are minified (R8). Signing key alias `notilog` (shared by all apps), read from env
  `SIGNING_KEYSTORE_PATH` / `SIGNING_KEYSTORE_PASSWORD`, which CI fills from repo secrets
  `SIGNING_KEYSTORE_BASE64` / `SIGNING_KEYSTORE_PASSWORD`.
- No Android SDK in the Claude workspace: verify by pushing to `main` and watching the
  "Build & release apps" workflow (`gh run list/view`). Use REST `gh api`, not GraphQL.
- CI publishes a release `<name>-v1.<run>` with asset `<name>-1.<run>.apk` for every app whose files
  (or core/build files) changed. Apps update themselves through `UpdateBanner`; `GITHUB_REPO` in
  `core/.../update/Updater.kt` must match the repo name.

## Apps
- `notilog`: logs all notifications for a rolling 48h (NotificationListenerService + SQLite), Open button
  fires the original PendingIntent, Ask AI tab uses on-device Gemini Nano (ML Kit GenAI Prompt API).
