import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.sentry.android.gradle)
    alias(libs.plugins.baselineprofile)
}

val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

// Sentry account details sit in local.properties next to sdk.dir, so nothing
// credential-shaped is committed. A fresh checkout has none of them, which is
// fine: an empty DSN leaves the SDK disabled rather than failing the build.
val sentryProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

// Values resolve from local.properties first (per-repo: the DSN), then from
// Gradle properties - so the org slug and auth token are declared once in
// ~/.gradle/gradle.properties instead of eight times over.
fun sentryProperty(key: String): String =
    sentryProperties.getProperty(key)?.takeIf { it.isNotBlank() }
        ?: (findProperty(key) as? String)?.takeIf { it.isNotBlank() }
        ?: ""

android {
    namespace = "com.crowleysimon.rss"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.crowleysimon.rss"
        minSdk = 34
        targetSdk = 37
        ksp { arg("room.schemaLocation", "$projectDir/schemas") }
        versionCode = 2
        versionName = "1.1"
        manifestPlaceholders["sentryDsn"] = sentryProperty("sentry.dsn")
    }

    signingConfigs {
        create("release") {
            if (keystoreProperties.isNotEmpty()) {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            optimization {
                enable = true
            }
            if (keystoreProperties.isNotEmpty()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        create("benchmark") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
            isDebuggable = false
        }
        maybeCreate("nonMinifiedRelease").apply {
            initWith(getByName("release"))
            optimization {
                enable = false
            }
            isDebuggable = false
            isProfileable = true
            matchingFallbacks += listOf("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
    sourceSets {
        named("test") {
            resources.srcDir("$projectDir/schemas")
        }
    }
}

tasks.withType<Test>().configureEach {
    maxParallelForks = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)
    forkEvery = 100
    maxHeapSize = "2048m"
    testLogging {
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

// Mapping upload is the plugin's only job here: it is what turns R8's
// `a.b.c.a(:12)` frames back into real names. It is skipped unless both
// credentials are present, so a checkout without them still builds a release.
val hasSentryCredentials = listOf("sentry.org", "sentry.authToken")
    .all { sentryProperty(it).isNotBlank() }
if (!hasSentryCredentials) {
    logger.warn(
        "Sentry: sentry.org/sentry.authToken not set in local.properties or Gradle properties; " +
            "skipping R8 mapping upload, so release stack traces will be obfuscated."
    )
}

sentry {
    org = sentryProperty("sentry.org")
    projectName = "rss"
    authToken = sentryProperty("sentry.authToken")
    autoUploadProguardMapping = hasSentryCredentials

    // Crash reporting, ANR detection and app-start timing only. Bytecode
    // instrumentation is off, so no database, file I/O, OkHttp or Compose
    // spans are woven in - app start is measured by the SDK itself.
    tracingInstrumentation {
        enabled = false
    }

    // The SDK dependency is declared below. Left on, this would also drag in
    // the OkHttp, Timber and Fragment integrations and the spans they create.
    autoInstallation {
        enabled = false
    }
}

androidComponents {
    beforeVariants { variantBuilder ->
        variantBuilder.androidTest.enable = false
    }
}

baselineProfile {
    saveInSrc = true
    mergeIntoMain = true
}

dependencies {
    implementation(libs.family.ui)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)
    implementation(libs.errorprone.annotations)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.okhttp)
    implementation(libs.rssparser)
    implementation(libs.jsoup)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.sentry.android)
    baselineProfile(project(":benchmark"))

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.junit)
    testImplementation(libs.androidx.room.testing)
    testImplementation("androidx.room:room-migration:2.8.5")
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.hilt.android.testing)
    // hilt-android-testing pulls hilt-android in transitively, but a
    // @TestInstallIn module that resolves @ApplicationContext and friends
    // binds against error.NonExistentClass unless it is declared directly.
    testImplementation(libs.hilt.android)
    kspTest(libs.hilt.compiler)

    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
