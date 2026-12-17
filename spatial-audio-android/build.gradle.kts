// Android side of the spatial audio kit: PICO SpatialAudioTrackExtension bridge, Media3 sink/renderer wrappers,
// fader, aux reverb, PCM processors, capability probes. Media3 / PICO SDK are compileOnly: the host provides them.
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.nwverse.spatialkit.audio"
    compileSdk = 36

    defaultConfig {
        minSdk = 35
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    lint {
        abortOnError = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
        allWarningsAsErrors.set(true)
    }
}

dependencies {
    api(project(":spatial-audio-logic"))
    compileOnly("androidx.annotation:annotation:1.7.0")
    compileOnly("androidx.media3:media3-exoplayer:1.8.0")
    compileOnly(platform("com.pico.spatial:bom:6.3.4"))
    compileOnly("com.pico.spatial.core:core")
    compileOnly("com.pico.spatial.foundation:foundation")
}
