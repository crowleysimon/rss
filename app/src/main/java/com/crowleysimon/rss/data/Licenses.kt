package com.crowleysimon.rss.data

data class LicenseEntry(
    val groupPrefix: String,
    val name: String,
    val licence: String,
)

/** The licence coverage list; a drift test keeps it honest against the catalog. */
object Licenses {
    val entries = listOf(
        LicenseEntry(
            groupPrefix = "androidx",
            name = "AndroidX libraries (core, activity, lifecycle, compose, room, datastore, hilt, work, profileinstaller, test, benchmark)",
            licence = "Apache-2.0",
        ),
        LicenseEntry(
            groupPrefix = "com.google.dagger",
            name = "Dagger/Hilt",
            licence = "Apache-2.0",
        ),
        LicenseEntry(
            groupPrefix = "com.google.errorprone",
            name = "Error Prone annotations",
            licence = "Apache-2.0",
        ),
        LicenseEntry(
            groupPrefix = "com.prof18.rssparser",
            name = "RSS-Parser",
            licence = "Apache-2.0",
        ),
        LicenseEntry(
            groupPrefix = "com.squareup.okhttp3",
            name = "OkHttp",
            licence = "Apache-2.0",
        ),
        LicenseEntry(
            groupPrefix = "io.coil-kt.coil3",
            name = "Coil 3",
            licence = "Apache-2.0",
        ),
        LicenseEntry(
            groupPrefix = "io.sentry",
            name = "Sentry Android SDK",
            licence = "MIT",
        ),
        LicenseEntry(
            groupPrefix = "org.jetbrains.kotlinx",
            name = "Kotlin coroutines (test only)",
            licence = "Apache-2.0",
        ),
        LicenseEntry(
            groupPrefix = "org.jsoup",
            name = "jsoup",
            licence = "MIT",
        ),
        LicenseEntry(
            groupPrefix = "org.rsms.inter",
            name = "Inter typeface (bundled in family-ui)",
            licence = "SIL OFL 1.1",
        ),
        LicenseEntry(
            groupPrefix = "org.robolectric",
            name = "Robolectric (test only)",
            licence = "MIT",
        ),
        LicenseEntry(
            groupPrefix = "junit",
            name = "JUnit 4 (test only)",
            licence = "EPL-1.0",
        ),
    )
}
