<div align="center">

# RSS

Local-first RSS and Atom feed reader for compact Android keypad phones.

[![CI](https://github.com/crowleysimon/rss/actions/workflows/ci.yml/badge.svg)](https://github.com/crowleysimon/rss/actions/workflows/ci.yml)
![Android 14+](https://img.shields.io/badge/Android-14%2B-3DDC84?logo=android&logoColor=white)
![Kotlin · Jetpack Compose](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white)
[![License: Apache 2.0](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](LICENSE)

</div>

<p align="center"><img src="docs/screenshots/timeline-light.png" width="240" alt="RSS Unread timeline in light theme" />&nbsp;&nbsp;<img src="docs/screenshots/timeline-dark.png" width="240" alt="RSS timeline in dark theme" /></p>

RSS is a calm, local-first feed reader shaped for the narrow portrait screens and physical keypads of compact Android phones (such as the Doov R77 Pro and Qin F25). Filter between Unread, All, Starred, and Saved Offline articles, pull clean full-text articles or listen with Android `TextToSpeech`, and refresh feeds with Call or background WorkManager schedules. Touch still works whenever you want it, while every screen is 100% usable with the physical keypad alone.

## Highlights

- **Unified timeline** — browse Unread, All, Starred, or Saved Offline articles, filter by feed or folder, star/unread articles, and undo **Mark all read**.
- **Subscribe & discover** — search for feeds via Feedly's public search API, enter a feed or site URL (auto-discovers `<link rel="alternate">` feeds), handle incoming `feed:` / `ACTION_SEND` links, and import or export OPML subscription files.
- **In-app reader** — clean HTML parsing and sanitisation, full-text article extraction when feeds only publish summaries, configurable reader text size (Small / Standard / Large), offline saving with pinned images, extracted link list, and Android `TextToSpeech` read-aloud controls.
- **Feeds & folders** — organize feeds into folders, rename feeds and folders, inspect failing feed errors, and trigger per-feed or full refreshes.
- **Background refresh & notifications** — periodic WorkManager refresh (configurable interval and Wi-Fi-only toggle), article retention cap, and new-article digest notifications.
- **Settings** — theme (System / Light / Dark) and hint-bar style (Default / Compact / Off, following shared Panel preferences unless overridden locally, with **Follow family** reset), image loading toggle, cache size/clear, and version info.

## Keypad controls

| Context | Key | Action |
|---|---|---|
| Timeline | `Directions` / `OK` | Move filter bar or list / cycle filter, pick source, or open article |
| Timeline | `Call` | Refresh all feeds |
| Timeline | `*` / `#` | Open More menu / Open Search |
| Reader | `Up` / `Down` | Scroll article body (Up at top focuses Read aloud controls) |
| Reader | `Left` / `Right` | Previous / next article (or switch Play/Pause and Stop on speech controls) |
| Reader | `OK` / `Call` | Open Article actions / Toggle star |
| Reader | `*` / `#` | Open Article actions / Open Search |
| Add feed | `Down` / `Call` | Drop IME to results (and search if draft changed) / Import OPML |
| Menus & lists | `1`–`9` | Jump to and activate the first nine numbered rows |

Lists wrap at both ends (except jumping from the top of the Timeline or Add feed results back to the filter/input bar). Hardware shortcuts are suppressed while text fields own the IME (`Call` remains active where documented), and the first `Back` dismisses the IME.

## Privacy & permissions

- **No accounts, no analytics, and no tracking.** Feeds, articles, folders, and read state live locally in Room on the device.
- **Permissions & network policy.** `app/src/main/AndroidManifest.xml` declares `INTERNET`, `POST_NOTIFICATIONS`, and `RECEIVE_BOOT_COMPLETED`, with `android:usesCleartextTraffic="false"` to refuse cleartext HTTP traffic.
- **Outbound network requests.** Outbound HTTPS requests go only to:
  - Feedly's unauthenticated search endpoint (`https://cloud.feedly.com/v3/search/feeds`) when searching by keyword in **Add feed**;
  - user-subscribed RSS/Atom feed URLs (and site URLs during feed discovery);
  - article URLs when you trigger full-text extraction, and inline/pinned article images (when image loading is enabled or saving offline);
  - optional release crash reporting when configured.
- **Backup exclusions (`backup_rules.xml`, `data_extraction_rules.xml`).** `android:allowBackup="true"` includes your Room database (subscriptions, articles, read state) and DataStore preferences in Android backup and device transfer, while `data_extraction_rules.xml` excludes `pinned/` offline images (which are large and re-downloadable) from both cloud backup and device transfer.
- **Optional release crash reporting.** Release builds support optional Sentry crash, ANR, and app-start reporting configured via gitignored `local.properties` (`sentry.dsn`), disabled by default when left empty (and skipped in debug builds; auto-session tracking and bytecode tracing instrumentation are disabled).

## Building from source

Requires JDK 21 and Android SDK (`minSdk` 34, `compileSdk` 37.1, `targetSdk` 37).

Clone [`crowleysimon/family-ui`](https://github.com/crowleysimon/family-ui) next to this repository (`../family-ui`), or pass `-PfamilyUiDir=/path/to/family-ui` / set `FAMILY_UI_DIR`:

```sh
git clone https://github.com/crowleysimon/family-ui.git
git clone https://github.com/crowleysimon/rss.git
cd rss
```

Create a gitignored `local.properties` with `sdk.dir=/path/to/Android/Sdk` if `ANDROID_HOME` is not set. To enable release APK signing, copy `keystore.properties.example` to `keystore.properties` (gitignored) and point it at your keystore; without `keystore.properties`, release builds fall back to unsigned release output.

Run Android Lint and Robolectric unit tests as **separate** Gradle invocations (co-running K2 FIR lint analysis with test sources can intermittently crash):

```sh
./gradlew :app:lintDebug --console=plain
./gradlew :app:testDebugUnitTest --console=plain
./gradlew :app:assembleDebug --console=plain
./gradlew :benchmark:assemble --console=plain
```

Baseline and startup profiles are stored under `app/src/main/generated/baselineProfiles/` and exercised via `:benchmark`.

## Project layout

```text
app/src/main/java/com/crowleysimon/rss/
├── RssApplication.kt       Application entry point, WorkManager/Coil setup, release Sentry init
├── MainActivity.kt         Single activity, edge-to-edge setup, key & intent dispatch
├── data/                   Room entities, DAO, database, repository, and licence inventory
├── di/                     Hilt modules
├── feed/                   RSS/Atom parser, alternate-feed discovery, OPML import/export
├── network/                OkHttp FeedFetcher, FeedlySearchClient, URL normalization
├── notifications/          New-article digest notifications
├── reader/                 HTML sanitiser, readability scorer, full-text extractor, pinned images, TTS
├── settings/               DataStore settings store and shared FamilyPreferences bridge
├── ui/                     RssRoot, Navigator/AppController, theme, and screen composables
└── work/                   Periodic WorkManager refresh worker, runner, and scheduler
benchmark/                  Macrobenchmark and baseline profile generator
```

## Part of the keypad suite

Built for compact Android keypad phones (such as the Doov R77 Pro and Qin F25) — touch still works when you want it, but every screen is designed to be 100% usable with the physical keypad alone. All twelve apps share [`family-ui`](https://github.com/crowleysimon/family-ui):

- [Browser](https://github.com/crowleysimon/browser) — WebView browser with host ad-blocking & reader mode
- [Clock](https://github.com/crowleysimon/clock) — Alarms, timers, and stopwatch
- [Contacts](https://github.com/crowleysimon/contacts) — System address book with T9 search
- [Files](https://github.com/crowleysimon/files) — Local file manager and document picker
- [Gallery](https://github.com/crowleysimon/gallery) — Local photo and video gallery
- [Games](https://github.com/crowleysimon/games) — Offline keypad games shelf (Sudoku, 2048)
- [Launcher](https://github.com/crowleysimon/launcher) — 9-slot home screen launcher
- [Notes](https://github.com/crowleysimon/notes) — Voice-first local notes and checklists
- [Panel](https://github.com/crowleysimon/panel) — Notification & quick-settings panel
- [Podcasts](https://github.com/crowleysimon/podcasts) — Offline-capable podcast player
- [RSS](https://github.com/crowleysimon/rss) — Local RSS/Atom feed reader
- [Weather](https://github.com/crowleysimon/weather) — Local-first forecasts and radar

## License

Licensed under the [Apache License 2.0](LICENSE).

- [CONTRIBUTING.md](CONTRIBUTING.md)
- [SECURITY.md](SECURITY.md)
- [THIRD_PARTY.md](THIRD_PARTY.md)
