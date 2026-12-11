import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.aether.hifi.audio.usbdirect"
    compileSdk = 36
    // Exact NDK folder name under <sdk.dir>/ndk/. Must match what is installed on the build machine.
    ndkVersion = "29.0.14206865"

    defaultConfig {
        minSdk = 26
        // Build only for 64-bit ARM (the test phone). Fewer ABIs means a much faster build on the phone.
        ndk { abiFilters += "arm64-v8a" }
        externalNativeBuild {
            cmake {
                cppFlags += "-std=c++17"
                arguments += "-DANDROID_STL=c++_static"
            }
        }
    }
    externalNativeBuild {
        // No `version` here on purpose: the CMake to use comes from `cmake.dir` in local.properties.
        cmake { path = file("src/main/cpp/CMakeLists.txt") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }
