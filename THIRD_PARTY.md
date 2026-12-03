# Third-party software

This project depends on the following open-source software. Licences are as declared
in each library's published metadata. Full licence texts are distributed with the
libraries, and the in-app coverage inventory lives in
[`Licenses.kt`](app/src/main/java/com/crowleysimon/rss/data/Licenses.kt) (verified
against [`gradle/libs.versions.toml`](gradle/libs.versions.toml) by `LicenseDriftTest`).
There are **no bundled data assets** — no third-party data files or fonts are shipped
inside the APK.

## Apache License 2.0

- `family-ui` — shared keypad-first Compose components, theme, icons, and contracts
  (<https://github.com/crowleysimon/family-ui>)
- AndroidX: `core-ktx`, `activity-compose`, `lifecycle-runtime-ktx`,
  `lifecycle-runtime-compose`, `lifecycle-viewmodel-compose`, Compose UI / Graphics /
  Material 3 (via `compose-bom`, plus debug/test tooling `ui-tooling`,
  `ui-tooling-preview`, `ui-test-manifest`, `ui-test-junit4`), Room (`room-runtime`,
  `room-ktx`, `room-compiler`, `room-testing`), DataStore (`datastore-preferences`),
  WorkManager (`work-runtime-ktx`, `work-testing`), `androidx.hilt`
  (`hilt-lifecycle-viewmodel-compose`, `hilt-work`, `hilt-compiler`),
  `profileinstaller`, `benchmark-macro-junit4`, and AndroidX Test
  (`androidx.test:core`, `androidx.test.ext:junit`, `espresso-core`, `uiautomator`)
- Dagger / Hilt (<https://github.com/google/dagger>) — `hilt-android`, `hilt-compiler`,
  and `hilt-android-testing`
- Error Prone annotations (`com.google.errorprone:error_prone_annotations`)
  (<https://github.com/google/error-prone>)
- OkHttp (<https://github.com/square/okhttp>) (`okhttp`) and MockWebServer (`mockwebserver`,
  test only)
- RSS-Parser (<https://github.com/prof18/RSS-Parser>)
- Coil 3: `coil-compose` and `coil-network-okhttp` (<https://github.com/coil-kt/coil>)
- `kotlinx.coroutines` test library (`kotlinx-coroutines-test`, test only)
  (<https://github.com/Kotlin/kotlinx.coroutines>)

## MIT License

- jsoup (<https://jsoup.org/>) — HTML tidying, sanitisation, and readability extraction
- Sentry Android SDK (`io.sentry:sentry-android`) — optional release-build crash, ANR,
  and app-start reporting; ships native crash-handler libraries (`libsentry.so`,
  `libsentry-android.so`) (<https://github.com/getsentry/sentry-java>)
- Robolectric (<https://github.com/robolectric/robolectric>) — test only

## Eclipse Public License 1.0

- JUnit 4 (<https://github.com/junit-team/junit4>) — test only
