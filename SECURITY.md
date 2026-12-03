# Security policy

## Supported versions

Fixes are applied to the `main` branch. There are no maintained release branches.

## Reporting a vulnerability

Please report security issues privately through GitHub's
[security advisories](../../security/advisories/new) for this repository rather than
opening a public issue. Include the app version, device and Android version, and steps
to reproduce.

## Scope

RSS has no accounts, no analytics, and no tracking (`android:usesCleartextTraffic="false"`
in `app/src/main/AndroidManifest.xml`). `app/src/main/AndroidManifest.xml` declares
`INTERNET`, `POST_NOTIFICATIONS`, and `RECEIVE_BOOT_COMPLETED` (WorkManager also merges
required background scheduling metadata).

Areas worth scrutinising include:

- **Network fetching & response caps (`HttpFeedFetcher`, `FeedlySearchClient`,
  `FullTextExtractor`, `PinnedImageStore`)**: `usesCleartextTraffic="false"` blocks
  cleartext HTTP; `HttpFeedFetcher` caps feed downloads at 5 MiB (`MAX_BODY_BYTES`);
  `PinnedImageStore` caps downloaded offline images at 5 MiB (`MAX_IMAGE_BYTES`) and
  writes via atomic `.tmp` renames inside app-private `filesDir/pinned/`;
  `FeedlySearchClient` sends only keyword queries to
  `https://cloud.feedly.com/v3/search/feeds`.
- **HTML sanitisation (`HtmlSanitizer`, `ReadabilityScorer`)**: untrusted feed bodies
  and extracted article HTML are sanitised via jsoup `Safelist.relaxed()` (plus
  `figure`/`figcaption`, stripping `ftp`/`mailto` protocols on links and images) before
  display.
- **Backup exclusions (`backup_rules.xml`, `data_extraction_rules.xml`)**:
  `android:allowBackup="true"` preserves the local Room database (feeds, articles, read
  state) and DataStore preferences, while `data_extraction_rules.xml` excludes
  `pinned/` offline images from both cloud backup and device transfer
  (`backup_rules.xml` is kept rule-free for legacy pre-API 31, inert at `minSdk = 34`).
- **Incoming intents & OPML (`IncomingIntentParser`, `SharedFeedUrlParser`,
  `OpmlImporter`, `OpmlExporter`)**: `MainActivity` handles `ACTION_SEND` (`text/plain`,
  requiring a single unambiguous `https://` URL), `ACTION_VIEW` for `feed:`,
  `http`/`https` RSS/Atom MIME types, and `content://`/`file://` `.opml` /
  `text/x-opml` / `text/x-opml+xml` files; malformed URIs or ambiguous multi-URL shares
  are rejected safely.
- **Optional release crash reporting (`sentry-android-gradle`)**: release builds only
  (skipped when `FLAG_DEBUGGABLE` is set), crash/ANR/app-start timing only
  (`isEnableAutoSessionTracking = false`, bytecode tracing instrumentation and auto
  installations disabled). `sentry.dsn` and mapping upload credentials (`sentry.org`,
  `sentry.authToken`) are read from gitignored `local.properties` or Gradle properties
  and never committed; an empty `sentry.dsn` leaves Sentry disabled.
