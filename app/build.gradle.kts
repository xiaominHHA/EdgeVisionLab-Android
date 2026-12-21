plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val runtimeProfile = providers.gradleProperty("edgeVisionProfile").orElse("baseline")
require(runtimeProfile.get() in setOf("baseline", "single-thread")) { "Unknown -PedgeVisionProfile" }

val padConfirmFrames = providers.gradleProperty("edgeVisionPadConfirmFrames").orElse("3").get()
require((padConfirmFrames.toIntOrNull() ?: 0) in 2..10) { "-PedgeVisionPadConfirmFrames must be an integer from 2 to 10" }
val cameraBackpressure = providers.gradleProperty("edgeVisionCameraBackpressure").orElse("keep-latest").get()
require(cameraBackpressure in setOf("keep-latest", "fifo-2")) { "Unknown -PedgeVisionCameraBackpressure" }

android {
    namespace = "pro.edgevision.lab"
    compileSdk = 36
    defaultConfig {
        manifestPlaceholders["edgeVisionProfile"] = runtimeProfile.get()
        manifestPlaceholders["edgeVisionPadConfirmFrames"] = padConfirmFrames
        manifestPlaceholders["edgeVisionCameraBackpressure"] = cameraBackpressure
        applicationId = "pro.edgevision.lab"
        minSdk = 28
        targetSdk = 36
        versionCode = 2
        versionName = "1.0.0"
        testInstrumentationRunner = "pro.edgevision.lab.ModelParityInstrumentation"
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    buildFeatures { compose = true }
    // The in-app language picker needs both languages available offline.
    bundle { language { enableSplit = false } }
}

dependencies {
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.material3:material3:1.3.2")

    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.24.3")
    implementation(project(":core:vision"))
    implementation(project(":core:ipc"))
    implementation(project(":core:benchmark"))
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")
}
kotlin { compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
