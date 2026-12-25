plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.insula.gramtools.feature.editor"
    compileSdk = 37
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
}

dependencies {
    implementation(project(":core:ui"))
    implementation(project(":core:fonts"))
    implementation(project(":core:model"))
    implementation(project(":core:editing"))
    implementation(project(":core:storage"))
    implementation(project(":core:render"))
    implementation(project(":core:media"))
    implementation(project(":feature:songs"))
    implementation(project(":feature:export"))
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.savedstate)
    testImplementation(libs.kotlin.test.junit)
    implementation(libs.kotlinx.coroutines.core)
}
