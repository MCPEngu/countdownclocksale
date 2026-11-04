plugins {
    alias(libs.plugins.androidApplication)
    // Pulls the Kotlin Gradle plugin matching oneui-design's Kotlin 2.4 metadata
    // onto the build classpath so AGP's compiler can read its modules.
    alias(libs.plugins.kotlinSerialization) apply false
}

android {
    namespace = "vn.timing.saleclock"
    compileSdk = 37
    compileSdkMinor = 1

    defaultConfig {
        applicationId = "vn.timing.saleclock"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
        }
    }

    buildFeatures {
        viewBinding = true
    }

    androidResources {
        // Declares the values-<locale> folders to the system (Android 13+
        // per-app language in system Settings); see res/resources.properties.
        generateLocaleConfig = true
    }

    testOptions {
        // Pure-JVM tests; android.jar stubs return defaults instead of throwing.
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(libs.oneui.design)
    implementation(libs.sesl.appcompat)
    implementation(libs.sesl.core)
    implementation(libs.sesl.material)
    implementation(libs.sesl.preference)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.annotation)
    implementation(libs.androidx.splashscreen)
    implementation(libs.androidx.window)

    testImplementation(libs.junit)
}

// sesl.androidx.core replaces androidx.core (same classes, OneUI-flavored);
// keep every transitive androidx.core request resolved to it.
configurations.configureEach {
    resolutionStrategy.dependencySubstitution {
        substitute(module("androidx.core:core")).using(module("sesl.androidx.core:core:1.19.0+1.0.7-sesl8+rev1"))
        substitute(module("androidx.core:core-ktx")).using(module("sesl.androidx.core:core-ktx:1.19.0+1.0.0-sesl8+rev1"))
    }
}
