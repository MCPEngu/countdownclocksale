import java.io.File
import java.util.Properties
import org.gradle.testing.jacoco.plugins.JacocoPluginExtension
import org.gradle.testing.jacoco.plugins.JacocoTaskExtension
import org.gradle.testing.jacoco.tasks.JacocoCoverageVerification
import org.gradle.testing.jacoco.tasks.JacocoReport

plugins {
    alias(libs.plugins.androidApplication)
    // Pulls the Kotlin Gradle plugin matching oneui-design's Kotlin 2.4 metadata
    // onto the build classpath so AGP's compiler can read its modules.
    alias(libs.plugins.kotlinSerialization) apply false
    jacoco
}

configure<JacocoPluginExtension> {
    toolVersion = libs.versions.jacoco.get()
}

val keystoreProps = Properties().apply {
    val propsFile = rootProject.file("keystore.properties")
    if (propsFile.exists()) {
        propsFile.inputStream().use(::load)
    }
}

fun resolveSigningProp(gradleKey: String, envKey: String): String? =
    providers.gradleProperty(gradleKey).orNull?.takeIf { it.isNotBlank() }
        ?: keystoreProps.getProperty(gradleKey)?.takeIf { it.isNotBlank() }
        ?: providers.environmentVariable(envKey).orNull?.takeIf { it.isNotBlank() }

val releaseStoreFilePath = resolveSigningProp("releaseStoreFile", "RELEASE_STORE_FILE")
val releaseStorePasswordValue = resolveSigningProp("releaseStorePassword", "RELEASE_STORE_PASSWORD")
val releaseKeyAliasValue = resolveSigningProp("releaseKeyAlias", "RELEASE_KEY_ALIAS")
val releaseKeyPasswordValue = resolveSigningProp("releaseKeyPassword", "RELEASE_KEY_PASSWORD")
val hasReleaseSigning = !releaseStoreFilePath.isNullOrBlank() &&
    !releaseStorePasswordValue.isNullOrBlank() &&
    !releaseKeyAliasValue.isNullOrBlank() &&
    !releaseKeyPasswordValue.isNullOrBlank()

android {
    namespace = "com.mcpengu1.countdownclocksale"
    compileSdk = 37
    compileSdkMinor = 1

    defaultConfig {
        applicationId = "com.mcpengu1.countdownclocksale"
        minSdk = 26
        targetSdk = 36
        versionCode = providers.gradleProperty("versionCode").orNull?.toIntOrNull() ?: 1
        versionName = providers.gradleProperty("versionName").orNull?.takeIf { it.isNotBlank() } ?: "1.0.0"
    }

    if (hasReleaseSigning) {
        signingConfigs {
            create("release") {
                storeFile = File(releaseStoreFilePath!!).let {
                    if (it.isAbsolute) it else rootProject.file(releaseStoreFilePath)
                }
                storePassword = releaseStorePasswordValue
                keyAlias = releaseKeyAliasValue
                keyPassword = releaseKeyPasswordValue
            }
        }
    }

    buildTypes {
        release {
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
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

    lint {
        abortOnError = true
        checkReleaseBuilds = true
        xmlReport = true
        htmlReport = true
        sarifReport = true
    }

    testOptions {
        // Pure-JVM tests; android.jar stubs return defaults instead of throwing.
        unitTests.isReturnDefaultValues = true
        unitTests.all {
            it.extensions.configure(JacocoTaskExtension::class.java) {
                isIncludeNoLocationClasses = true
                excludes = listOf("jdk.internal.*")
            }
        }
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

// AGP 9 Built-in Kotlin 2.4 class output for pure domain/time/history/settings logic
// (excludes Android UI shells, Canvas views, animators, and generated ViewBinding/R stubs).
val jacocoExcludes = listOf(
    "**/R.class",
    "**/R$*.class",
    "**/BuildConfig.*",
    "**/Manifest*.*",
    "**/*Test*.*",
    "**/databinding/**",
    "**/*Activity*.*",
    "**/*App.*",
    "**/LocalizedUnits*.*",
    "**/anim/**",
    "**/view/**",
    "**/tile/**",
)

val debugKotlinClasses = layout.buildDirectory.dir(
    "intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes"
)

val jacocoClassDirectories = files(
    debugKotlinClasses.map { dir ->
        fileTree(dir) { exclude(jacocoExcludes) }
    }
)

val jacocoExecData = fileTree(layout.buildDirectory) {
    include(
        "jacoco/testDebugUnitTest.exec",
        "outputs/unit_test_code_coverage/debugUnitTest/testDebugUnitTest.exec",
    )
}

tasks.register<JacocoReport>("jacocoTestReport") {
    group = "Reporting"
    description = "Generates JaCoCo XML and HTML coverage reports for debug unit tests."
    dependsOn("compileDebugKotlin", "testDebugUnitTest")

    reports {
        xml.required.set(true)
        html.required.set(true)
        csv.required.set(true)
    }

    sourceDirectories.setFrom(files("src/main/java"))
    classDirectories.setFrom(jacocoClassDirectories)
    executionData.setFrom(jacocoExecData)
}

tasks.register<JacocoCoverageVerification>("jacocoTestCoverageVerification") {
    group = "Verification"
    description = "Enforces >= 80% instruction coverage quality gate across core app logic."
    dependsOn("jacocoTestReport")

    sourceDirectories.setFrom(files("src/main/java"))
    classDirectories.setFrom(jacocoClassDirectories)
    executionData.setFrom(jacocoExecData)

    violationRules {
        rule {
            limit {
                counter = "INSTRUCTION"
                value = "COVEREDRATIO"
                minimum = "0.80".toBigDecimal()
            }
            limit {
                counter = "LINE"
                value = "COVEREDRATIO"
                minimum = "0.80".toBigDecimal()
            }
        }
    }
}
