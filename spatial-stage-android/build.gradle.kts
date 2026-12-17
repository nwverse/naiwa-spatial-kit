// Android side of the spatial stage kit: native ECS tweens, tap shell, dock grab bar / lazy follow / grab gesture,
// window morph holder. PICO Spatial SDK (incl. its forked Compose runtime) is compileOnly: the host provides it.
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.nwverse.spatialkit.stage"
    compileSdk = 36

    defaultConfig {
        minSdk = 35
        consumerProguardFiles("consumer-rules.pro")
    }
    buildFeatures {
        compose = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
        allWarningsAsErrors.set(true)
    }
}

dependencies {
    api(project(":spatial-stage-logic"))
    compileOnly(platform("com.pico.spatial:bom:6.3.4"))
    compileOnly("com.pico.spatial.core:core")
    compileOnly("com.pico.spatial.foundation:foundation")
    compileOnly("com.pico.spatial.ui:platform")
    compileOnly("com.pico.spatial.ui:foundation")
    compileOnly("com.pico.spatial.tracking:tracking")
    // Aligns AGP consistent resolution with the coroutines/compose stack the host already ships (no new runtime code).
    implementation("org.jetbrains:annotations:23.0.0")
}
