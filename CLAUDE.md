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
- Release builds are minified (R8, compat mode: `android.enableR8.fullMode=false`, because ML Kit/Room create
  objects by reflection and full mode stripped them, causing a Gemini Nano NPE and a WorkManager crash) and
  arm64-v8a only. Reflection keep rules live in `core/consumer-rules.pro`. Signing key alias `notilog` (shared by all apps), read from env
  `SIGNING_KEYSTORE_PATH` / `SIGNING_KEYSTORE_PASSWORD`, which CI fills from repo secrets
  `SIGNING_KEYSTORE_BASE64` / `SIGNING_KEYSTORE_PASSWORD`.
- No Android SDK in the Claude workspace: verify by pushing to `main` and watching both workflows:
  "Launch test on emulator" (installs + launches every app on an Android 16 emulator, prints crash logs)
  and
  "Build & release apps" workflow (`gh run list/view`). Use REST `gh api`, not GraphQL.
- CI publishes a release `<name>-v1.<run>` (tagged at the built commit) with asset `<name>-1.<run>.apk` for every app
  whose files changed since that app's own last release tag
  (or core/build files). Apps update themselves through `UpdateBanner`; `GITHUB_REPO` in
  `core/.../update/Updater.kt` must match the repo name.

## Back gesture (required in EVERY app, every screen — the owner insists; don't wait to be told per app)
- Basic Android logic: back undoes the most recent thing first — keyboard → dialog/menu → expanded item →
  search/filter text → sub-screen / tab / edit mode → scrolled list (scroll to top) → only then exit.
- Use `androidx.activity.compose.BackHandler` per state, plus `com.prabhjot.core.ui.ScrollToTopOnBack(state)`
  on every scrollable main screen. Inner handlers registered later run first.
- When fixing back behavior (or any shared UX behavior), apply it to ALL apps in the same change.
- Keyboard: every screen with a text field must keep it visible above the keyboard (`imePadding()` on the
  scroll container, or a bottom-anchored input like NotiLog's Ask AI) plus `Modifier.keepVisibleWhenFocused()` from core;
  multi-field forms use ImeAction.Next/Done. Never let back-to-close-keyboard leave a screen.
- `scripts/backtest.sh` (run by the emulator workflow) drives each app's sub-screens and fails CI if back exits;
  extend it whenever a new screen/mode is added.

## Shared helpers
- `com.prabhjot.core.live.LiveUpdates`: Android 16 Live Update (promoted ProgressStyle + status chip) builder,
  channel setup, promotion/battery-optimization settings shortcuts. Apps using it declare
  `POST_PROMOTED_NOTIFICATIONS` and have a drawable `ic_stat`. Live Update APIs appeared across Android 16
  point releases (setRequestPromotedOngoing is missing on 36.0): never gate newer platform APIs on SDK_INT alone;
  LiveUpdates wraps them in `ifSupported` (catches NoSuchMethodError) — do the same for any new platform call.
- CI emulator runs `scripts/fake_printer.py` (fake Bambu MQTT/TLS at 10.0.2.2:8883, print "Benchy"), and
  `backtest.sh` checks the print notification end to end (shows, Hide, Show again, swipe-away stays gone,
  no stale placeholder). Failed checks dump the crash log + a screenshot to the `ci-screens` branch.

## Apps
- `notilog`: logs all notifications for a rolling 48h (NotificationListenerService + SQLite), Open button
  fires the original PendingIntent, Ask AI tab uses on-device Gemini Nano (ML Kit GenAI Prompt API).
  Private: optional app lock (`AppLock`, off by default, in the menu), blank card in the app switcher, `no_copies.xml` keeps the
  log out of backup AND phone-to-phone transfer, copied text is marked sensitive (`privateClip`).
  Fast: nothing may animate forever (badges rest after 5 s; `ShapeBadge` draws nothing when not spinning), counting/filtering/
  grouping runs off the drawing thread (`buildLogView`), `recent()` reads only new rows, WorkManager is set up on first use
  (`NotiLogApplication`), Ask AI page and Gemini check start after the first frame. `perf.yml` (run by hand on a branch) compares
  speed with an older ref: `scripts/perf.sh`, and `scripts/logtest.sh` proves logging works (post as shell, not root).
  "About me" (`learn/`, opened from the person icon, OFF by default): learns lasting facts about the owner so Claude/ChatGPT/Gemini
  know him, via ONE small text file he puts in Google Drive with the system file picker (no OAuth, no MCP, no daily summaries: he
  rejected those). Gemma 4 E2B (LiteRT-LM, pinned revision + SHA-256 in `ModelLimits`, 2.5 GB) runs in its own process `:model`.
  Hard rules from the owner: only while charging and idle, no performance/battery cost, must never get him wrong. The model only
  suggests labels; `Rules.kt` (pure Kotlin) decides: chats are never read (only counted per sender), ads/codes/groups/private
  topics/unknown apps dropped, every label word must be in the notification, a fact needs 3+ distinct days, fades after 60 days,
  removed facts never return. `model-eval.yml` runs the real prompt+model on samples and `scripts/learntest.sh` runs the release
  app with the real model (nightly job, unplug test). Change Rules/prompt only with that workflow green.
- `bambu`: Bambu H2D monitor. Own MQTT 3.1.1 client (`MiniMqtt`, TLS with trust-on-first-use cert pin) to
  printer:8883, user `bblp`, password = access code; read-only, so works in normal cloud mode (LAN Only/Dev Mode
  only as fallback). Foreground
  service (connectedDevice) keeps the Live Update (print-head tracker icon, heating shimmer, milestone points,
  chronometer countdown chip); per-print Minimize/Hide/dismiss via `NotifActionReceiver` + `NotifPrefs`;
  default style setting; "When nothing is printing" setting (`IdleMode`): HIDE (default) = service drops its notification
  and stops when idle, `PrintWatch` (WorkManager, ~5 min, short MQTT check) restarts it when a print begins (background
  FGS start needs battery Unrestricted; otherwise a plain tap-to-open notification); QUIET = idle line, swipe-away sticks
  until the next print. Service runs without a notification only while the app is visible (`setAppVisible`);
  circular home-screen widget `PrintWidget` (bitmap ring, Material You system colors).
  SSDP discovery on UDP 2021; alerts on finish/fail/pause.
- `vesc`: e-bike ride dash. BLE Nordic UART to VESC Express, polls COMM_GET_VALUES at 10 Hz, GPS for speed and
  distance (mid-drive: motor RPM isn't road speed), Live Update with speed chip + battery bar, rides in SQLite.
- `shots` (app name "Gallery"): full photo/video gallery. MediaStore images+videos, day sections, pinch to change
  columns, albums, favorites (createFavoriteRequest), multi-select share/favorite/trash (createTrashRequest);
  viewer with pager, pinch/double-tap zoom, swipe-down dismiss (shared element back to the tile), Media3 video.
  AI search: ML Kit OCR + image labeling in WorkManager (content-URI trigger), Gemini Nano descriptions while
  open, Nano query expansion when a search finds nothing; SQLite FTS4 (`gallery.db`).
- `infall` (app name "Infall"): a real spinning black hole. Kerr light paths traced per pixel in GLES 3.0 shaders (`assets/shaders`,
  `#include` resolved by `engine/Gl.kt`), three places: open space, window (front camera's built-in face detector or tilt moves the
  view into the phone), room (ARCore where available, else Camera2 + gyroscope; `room/`). Feeding (`Feeder.kt`, GPU particles).
  The fall is flown by hand: exact massive geodesics plus thrust (`Geodesic.kt`), staged in `Flight.kt`, traced by `inner.frag`; let go and
  you come out of a white hole, burn through the ring for another universe (`Universe.kt`, `Skies.kt`, `worlds.glsl`). "Bend time" (`Hover.kt`,
  `age.glsl`), "Collide" (`Crash.kt`, `merge.frag`), "Doorway" in the room (`Door.kt`, `door.glsl`: Ellis wormhole, 1D path table per frame),
  "Film this" (`sense/Recorder.kt`: the GL picture and the live sound into MediaCodec, no buttons in it). Only one of these runs at a time
  (`Engine.busy`). Everything invented is labelled as such in the app. Live sound (`sense/Sound.kt`), haptics. Ray resolution follows the
  measured GPU time (`Quality.kt`). Star and Milky Way files are built by `tools/make_sky.py`; credits are in the app's panel.
  Push to the branch `infall` to run only its own test (`.github/workflows/infall.yml`, `apps/infall/ci/test.sh`): every screen on
  Android 16 emulators, pictures on the `ci-screens-infall` branch. Intent extras for tests: `place`, `awake`, `chatty`, `panel`,
  `detail`, `step`, `frame`, `bare`, `act` (fall, ring, other, hover, crash, door, far, star, eat), `skip`.
- `quota` (app name "Quota"): AI plan usage limits in one place, many accounts per service. Claude (Claude Code OAuth
  client → api.anthropic.com/api/oauth/usage; loopback redirect on the phone, paste-code fallback), ChatGPT (Codex CLI
  OAuth, fixed port 1455 → chatgpt.com/backend-api/wham/usage; normal chat caps aren't exposed), Gemini app
  (gemini.google.com session cookies captured in an in-app WebView → GraphQL UsagePageQuery), Antigravity (Antigravity
  desktop Google OAuth client, port 51121 → cloudcode-pa retrieveUserQuotaSummary / fetchAvailableModels). Optional API
  spend (Anthropic/OpenAI Admin APIs, off by default). Tokens/cookies/keys encrypted with an Android Keystore AES key.
  WorkManager refresh (15m–2h), limit alerts. Widgets (`widget/`): "AI usage" (all/chosen accounts) and "One account",
  each with a layout per Pixel cell size (Glance SizeMode.Responsive breakpoints; rings drawn as bitmaps, outer = 5-hour,
  inner = week); per-widget settings (`WidgetPrefs` by appWidgetId) in `WidgetConfigActivity`, which shows a live preview
  rendered with GlanceRemoteViews and can pin widgets. In-app "Home-screen widgets" page renders every size (CI screenshots
  `quota-w-*`, open with `--es screen widgets`).
  Widget styles (`WidgetStyles.kt`: Big bars (default), Big numbers, Rings, Just percentages) apply to "AI usage" at 4×2 and up.
  `WidgetPrefs.setStyle` (Widget style screen, icon in the home header) restyles the widgets already placed; one widget can get its
  own style in its settings. Every reset shows time left AND clock time and must never be ellipsized. The owner rejected small text
  twice: weekly is as prominent as 5-hour, text floor ~14 dp (percentages 24+), grows to fill; measure with `Ruler`, cut words before size. Glance drops children past 10 per Row/Column. `Ticker` = non-wakeup alarm, redraw every 5 min.
  `previewLayout` XML may only use RemoteViews-safe tags (no plain `<View>`), or the launcher says "Can't load widget".
  Widget rules: refresh = the whole bottom strip (`RefreshStrip`), sizes computed from `fontScale()` (owner uses ~1.3x text;
  check the `quota-w-big-*` screenshots), times shown as clock time because widgets don't tick. `UsageHistory` keeps daily use.
  Theme "Claude × Perplexity" (ivory/clay + teal, serif headings) or Material You. Endpoint reference: steipete/CodexBar.
  `--ez demo true` on an emulator seeds sample accounts for CI screenshots.
- `lipo` (app name "LiPo Watch"): CNHL battery prices. Reads Shopify's `chinahobbyline.com/products/<handle>.js?country=CA`; without
  `country=CA` a non-Canadian IP gets US variants in USD, so a response with a "US" variant is rejected, never logged. Lowest price per
  day in SQLite (`Db.kt`, five starter packs), checked every 6 h by WorkManager and on open. `Deal.kt` (pure, unit tested) decides:
  CAD prices are converted from USD and drift daily, so under 4% is noise, never a sale; the store's compare-at price is only believed
  until there are 7 days of our own history. One alert per sale. Add by link or Chrome's Share. Coupon codes are not visible in this data.
- `voltwatch` (app name "Voltwatch"): the owner's preferred CNHL sale watcher; maintain this one over `lipo`. Canadian warehouse only,
  notifies ONLY on a sale. Reads a Cloudflare Worker feed (source in `servers/voltwatch`; weekly
  history backup on the branch `voltwatch-history`). Rebuilt from his APK on 2027-01-01 after the
  original chat was deleted: read `apps/voltwatch/README.md` before changing anything, and keep its look and alert rules.
