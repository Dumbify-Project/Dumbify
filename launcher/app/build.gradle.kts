plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "org.dumbify.launcher"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "org.dumbify.launcher"
        minSdk = 33 // RuntimeShader, used for the glass
        targetSdk = 37
        versionCode = 2
        versionName = "0.1.0"
    }
    buildTypes { release { isMinifyEnabled = true; isShrinkResources = true; proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "keep.pro") } }
    buildFeatures { compose = true }
    // Wallpapers that move are the same on the lock screen, which is part of the system.
    // Focus plays what scripts/focus/make.py composed, unless private/focus/res, which is never shared, holds other sounds and pictures of the same names.
    val ownFocus = rootDir.resolve("../private/focus/res").takeIf { it.isDirectory && !project.hasProperty("shared") }
    sourceSets { getByName("main") { java.directories.add("../../vendor-extra/apps/DumbifyLook/moving"); res.directories.add(ownFocus?.path ?: "src/focus/res") } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}

dependencies {
    compileOnly(project(":hidden"))
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.13.1")
    testImplementation("junit:junit:4.13.2")
}
