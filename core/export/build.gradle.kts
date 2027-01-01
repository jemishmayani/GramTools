plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.insula.gramtools.core.export"
    compileSdk = 37
    defaultConfig { minSdk = 28 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(project(":core:model"))
    api(project(":core:render"))
    implementation(project(":core:media"))
    implementation(project(":core:storage"))
    implementation(project(":core:editing"))
    // Already in the app for playback: its Sonic changes speed while keeping the pitch.
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.annotation)
    api(libs.kotlinx.coroutines.core)
    testImplementation(libs.kotlin.test.junit)
}

tasks.withType<Test>().configureEach {
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
