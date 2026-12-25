plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Release signing comes only from the environment of a trusted local build (see README).
// Nothing machine-specific lives here; a release build fails when any value is missing.
val releaseSigningEnv = listOf(
    "FOTOLAN_KEYSTORE_FILE",
    "FOTOLAN_KEYSTORE_PASSWORD",
    "FOTOLAN_KEY_ALIAS",
    "FOTOLAN_KEY_PASSWORD",
).associateWith { providers.environmentVariable(it).orNull?.takeIf(String::isNotBlank) }
val missingReleaseSigning: List<String> = releaseSigningEnv.filterValues { it == null }.keys.toList()

android {
    namespace = "io.github.thejohnd0e.fotolan"
    // Current AndroidX/Compose releases require compileSdk 37.1; targetSdk stays 36.
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "io.github.thejohnd0e.fotolan"
        minSdk = 26
        targetSdk = 36
        versionCode = 25
        versionName = "0.11.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (missingReleaseSigning.isEmpty()) {
            create("release") {
                storeFile = file(releaseSigningEnv.getValue("FOTOLAN_KEYSTORE_FILE")!!)
                storePassword = releaseSigningEnv.getValue("FOTOLAN_KEYSTORE_PASSWORD")
                keyAlias = releaseSigningEnv.getValue("FOTOLAN_KEY_ALIAS")
                keyPassword = releaseSigningEnv.getValue("FOTOLAN_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Never fall back to the debug key: without credentials the release has no signer and
            // checkReleaseSigning stops the build.
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        // targetSdk 36 is deliberate until API 37 behavior changes (e.g. local network access) are verified.
        disable += "OldTargetApi"
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        // One live SMB test has to wait for over a minute; the others need not wait for it.
        unitTests.all { it.maxParallelForks = 3 }
    }
}

kotlin {
    jvmToolchain(17)
}

val checkReleaseSigning by tasks.registering {
    description = "Fails a release build when signing credentials are missing."
    val missing = missingReleaseSigning
    doFirst {
        if (missing.isNotEmpty()) {
            throw GradleException("Release signing is not configured; set ${missing.joinToString()} (see README).")
        }
    }
}
tasks.configureEach {
    if (name == "preReleaseBuild") dependsOn(checkReleaseSigning)
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.tv.material)
    implementation(libs.smbj)
    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.datastore.preferences)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
}
