plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.chitalka"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "app.chitalka"
        minSdk = 31
        targetSdk = 36
        versionCode = 3
        versionName = "1.2"
        // A test of updating: -Pupdates=http://... asks another server, -Pnext makes a version that is newer.
        val test = providers.gradleProperty("updates").orNull
        buildConfigField("String", "UPDATES", "\"${test ?: "https://api.github.com/repos/clipsd/chitalka/releases/latest"}\"")
        manifestPlaceholders["http"] = "${test != null}"
        if (providers.gradleProperty("next").isPresent) { versionCode = 99; versionName = "9.9" }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Signed with the standard key of the computer that builds it (~/.android/debug.keystore).
            // An update must be signed with the same file, otherwise Android asks to uninstall the app first.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    // The licence, the terms on the name and the list of other people's parts travel inside the app.
    sourceSets["main"].assets.directories.add("../license")
    lint { disable += "UnsafeOptInUsageError" } // allowed for the whole project below, lint does not see it
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        optIn.addAll(
            "androidx.compose.material3.ExperimentalMaterial3Api",
            "androidx.compose.foundation.layout.ExperimentalLayoutApi",
            "androidx.compose.foundation.ExperimentalFoundationApi",
            "androidx.media3.common.util.UnstableApi",
        )
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.media3:media3-exoplayer:1.11.2")
    implementation("androidx.media3:media3-session:1.11.2")
    implementation("androidx.media3:media3-inspector:1.11.2")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20261213")
}
