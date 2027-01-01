plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Which build this is: how many changes the app has had (the workflows count them).
val buildNumber = providers.gradleProperty("buildNumber").orNull?.toIntOrNull() ?: 0
// The version people see. A new number here, with release/whats-new.md, is what makes a release.
val appVersion: String = providers.fileContents(rootProject.layout.projectDirectory.file("release/version.txt")).asText.get().trim()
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
        // without uninstalling (which would delete the designs). The version and build number tell them apart.
        versionCode = 1
        versionName = appVersion
        buildConfigField("int", "BUILD_NUMBER", "$buildNumber")
        // Tours of the app on a virtual phone (src/androidTest), run by "Check on a phone".
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        // The public test key. What's released is signed again with the private one, which only GitHub's
        // secrets hold (tools/sign-release.sh). This one stays as it is: it's what 1.0.0 and older
        // versions were signed with, and it has to vouch for the new key for phones to take it.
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
            signingConfig = signingConfigs.getByName("debug") 
            // Phones only: the library that removes backgrounds has a large part for each kind of
            // processor, and the ones for computers would only make the download bigger.
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") + if (tour) listOf("x86_64") else emptyList() }
        }
        // The speed readout in Settings is for testing: not in the app people get.
        release { buildConfigField("boolean", "SHOW_PERFORMANCE", "$tour") }
        debug { buildConfigField("boolean", "SHOW_PERFORMANCE", "true") }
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
