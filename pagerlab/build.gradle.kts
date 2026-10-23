plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

// Not shipped. A stand-in for Reels/Shorts so the swipe counter can be measured against
// a known number of swipes on an emulator, where the real apps can't be driven reliably.
android {
    namespace = "app.ora.pagerlab"
    compileSdk = 36
    defaultConfig {
        applicationId = "app.ora.pagerlab"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.viewpager2)
}
