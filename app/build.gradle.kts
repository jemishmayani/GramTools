plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Which build this is: how many changes the app has had (the workflows count them).
val buildNumber = providers.gradleProperty("buildNumber").orNull?.toIntOrNull() ?: 0
// The app as "Check on a phone" tours it: shrunk like the real one, and also for a computer's processor.
val tour = providers.gradleProperty("tour").isPresent

android {
    namespace = "com.insula.gramtools"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.insula.gramtools"
        minSdk = 26
        targetSdk = 36
        // Always the same until the Play Store release, on purpose: Android doesn't install a lower
        // number over a higher one, so this is what lets an older build go back over a newer one
        // without uninstalling (which would delete the designs). The name tells the builds apart.
        versionCode = 1
        versionName = "0.1.$buildNumber"
        // Tours of the app on a virtual phone (src/androidTest), run by "Check on a phone".
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        // A fixed, non-secret test key so every build installs over the previous one.
        // Phase 11 adds the real release key, which is never committed.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    if (tour) testBuildType = "release"

    buildTypes {
        release {
            // Code and pictures that nothing uses are left out, which makes the download smaller.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (tour) {
                proguardFile("tour-rules.pro")
                testProguardFile("tour-test-rules.pro")
            }
            signingConfig = signingConfigs.getByName("debug") // test key until Phase 11
            // Phones only: the library that removes backgrounds has a large part for each kind of
            // processor, and the ones for computers would only make the download bigger.
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") + if (tour) listOf("x86_64") else emptyList() }
        }
        all {
            // Phase 0 acceptance: on-device performance readout. Turned off in Phase 11.
            buildConfigField("boolean", "SHOW_PERFORMANCE", "true")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    lint {
        // targetSdk 36 is a deliberate choice (Play's current requirement); compileSdk is 37.
        disable += "OldTargetApi"
        // Gradle and AGP updates are tracked by hand; this check fails the clean-lint gate on
        // every new release, whatever the code.
        disable += "AndroidGradlePluginVersion"
        // Same for library releases: an update is a deliberate step (the next Compose, for one,
        // needs compileSdk 37.1), not something a new release should turn into a lint failure.
        disable += "GradleDependency"
    }
}

dependencies {
    implementation(project(":core:ui"))
    implementation(project(":core:storage"))
    implementation(project(":core:fonts"))
    implementation(project(":feature:home"))
    implementation(project(":feature:editor"))
    implementation(project(":feature:settings"))
    implementation(project(":feature:carousel"))
    implementation(project(":core:render"))
    implementation(project(":core:editing"))
    implementation(project(":core:media"))
    implementation(project(":core:export"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.uiautomator)
}
