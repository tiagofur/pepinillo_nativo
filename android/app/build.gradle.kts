import java.util.Properties
import com.android.build.api.dsl.ApplicationExtension

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt.android)
    alias(libs.plugins.kotlin.serialization)
}

val localProperties = Properties().apply {
    val localPropertiesFile = rootProject.file("local.properties")
    if (localPropertiesFile.exists()) {
        localPropertiesFile.inputStream().use { load(it) }
    }
}

// Keys are required for release builds. Debug/dev can proceed with empty strings to allow
// generic Gradle tasks (clean, help, tasks) to succeed on fresh checkouts without credentials.
// A blank value counts as missing: `revenuecat.api.key=` used to ship a release whose
// paywall could never load. Order: -P property, local.properties, environment.
fun releaseSecret(key: String, env: String): String =
    listOf(
        providers.gradleProperty(key).orNull,
        localProperties.getProperty(key),
        System.getenv(env),
    ).firstOrNull { it != null }?.trim().orEmpty()

val googleWebClientId = releaseSecret("google.web.client.id", "GOOGLE_WEB_CLIENT_ID")
val revenuecatApiKey = releaseSecret("revenuecat.api.key", "REVENUECAT_API_KEY")

// Checked when the release variant actually builds (bundle, assemble, bundleRelease…),
// not by matching task names on the command line.
val missingReleaseSecrets = buildList {
    if (googleWebClientId.isBlank()) add("google.web.client.id (or GOOGLE_WEB_CLIENT_ID)")
    if (revenuecatApiKey.isBlank()) add("revenuecat.api.key (or REVENUECAT_API_KEY)")
}
tasks.matching { it.name == "preReleaseBuild" }.configureEach {
    val missing = missingReleaseSecrets.toList()
    doFirst {
        if (missing.isNotEmpty()) {
            throw GradleException("Release build is missing: ${missing.joinToString()} — set them in local.properties or the environment.")
        }
    }
}

val keystorePropertiesFile = rootProject.file("key.properties")
val keystoreProperties = Properties()
if (keystorePropertiesFile.exists()) {
    keystoreProperties.load(keystorePropertiesFile.inputStream())
}

val hasReleaseSigning = listOf("storeFile", "storePassword", "keyAlias", "keyPassword")
    .all { key -> keystoreProperties[key]?.toString()?.isNotBlank() == true }

configurations.all {
    exclude(group = "com.google.android.gms", module = "play-services-ads-identifier")
    exclude(group = "com.google.android.gms", module = "play-services-ads")
}

extensions.configure<ApplicationExtension> {
    namespace = "dev.creapolis.pepinillo"
    compileSdk = 37

    defaultConfig {
        applicationId = "dev.creapolis.pepinillo"
        minSdk = 29
        targetSdk = 36
        versionCode = 32
        versionName = "3.2.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    if (hasReleaseSigning) {
        signingConfigs {
            create("release") {
                storeFile = file(keystoreProperties["storeFile"]!!.toString())
                storePassword = keystoreProperties["storePassword"]!!.toString()
                keyAlias = keystoreProperties["keyAlias"]!!.toString()
                keyPassword = keystoreProperties["keyPassword"]!!.toString()
            }
        }
    }

    buildTypes {
        debug {
            buildConfigField("String", "BASE_URL", "\"https://api.ppn.creapolis.dev/api/v1/\"")
            buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", "\"$googleWebClientId\"")
            buildConfigField("String", "REVENUECAT_API_KEY", "\"$revenuecatApiKey\"")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            buildConfigField("String", "BASE_URL", "\"https://api.ppn.creapolis.dev/api/v1/\"")
            buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", "\"$googleWebClientId\"")
            buildConfigField("String", "REVENUECAT_API_KEY", "\"$revenuecatApiKey\"")
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.all {
            it.maxHeapSize = "2g"
            it.jvmArgs("-XX:+UseG1GC")
        }
    }

    sourceSets {
        getByName("androidTest") {
            @Suppress("DEPRECATION")
            assets.srcDir("$projectDir/schemas")
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.googlefonts)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.material3.adaptive.navigation.suite)
    implementation(libs.androidx.material3.adaptive.layout)
    implementation(libs.androidx.material3.adaptive.navigation)
    implementation(libs.androidx.compose.animation)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.compose.material.icons.extended)

    // Room
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    androidTestImplementation("androidx.room:room-testing:${libs.versions.room.get()}")

    // Hilt
    implementation(libs.hilt.android)
    ksp(libs.hilt.android.compiler)
    implementation(libs.androidx.hilt.navigation.compose)

    // DataStore
    implementation(libs.androidx.datastore.preferences)

    // Ktor (Networking)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.ktor.client.auth)
    implementation(libs.ktor.client.logging)
    implementation(libs.kotlinx.serialization.json)

    // Security
    implementation(libs.androidx.security.crypto)

    // WorkManager
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.appfunctions)
    ksp(libs.androidx.appfunctions.compiler)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)

    // Glance (Widgets)
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.glance.material3)

    // Coil (Image Loading)
    implementation(libs.coil.compose)

    // RevenueCat (Billing)
    implementation(libs.revenuecat.purchases)

    // In-App Review
    implementation(libs.play.review.ktx)

    // Vico (Charts)
    implementation(libs.vico.compose.m3)

    // ML Kit GenAI (On-device AI)
    implementation(libs.mlkit.genai.prompt)

    // Google Sign-In (Credential Manager)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services.auth)
    implementation(libs.com.google.android.libraries.identity.googleid)

    // Wear OS (Data Layer)
    implementation(libs.play.services.wearable)
    implementation(libs.kotlinx.coroutines.play.services)

    implementation(libs.com.google.android.material.material)

    // Consistent resolution pins every configuration to one version: the app
    // runtime only sees concurrent-futures 1.1.0 through legacy ancestors, but
    // the androidTest deps (test:core/espresso/junit via the Compose BOM)
    // request 1.2.0. Declaring it here lifts the whole project to 1.2.0
    // (#1025 — the instrumented build failed on the mismatch).
    implementation("androidx.concurrent:concurrent-futures:1.2.0")
    implementation("androidx.concurrent:concurrent-futures-ktx:1.2.0")

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    testImplementation(libs.mockk)
    testImplementation(libs.ktor.client.mock)
    // The BOM must constrain androidTest too: without it the version-less
    // catalog entries (ui-test-junit4) resolve to an empty version and the
    // instrumented build fails (#1025 — hidden because CI runs no androidTest).
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.mockk.android)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
