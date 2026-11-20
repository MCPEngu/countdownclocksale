plugins {
    alias(libs.plugins.sonarqube)
    alias(libs.plugins.cyclonedx)
}

group = "com.mcpengu1"
version = "1.0.0"

subprojects {
    group = rootProject.group
    version = rootProject.version
}

sonar {
    properties {
        property("sonar.projectKey", "com.mcpengu1.countdownclocksale")
        property("sonar.projectName", "Countdown Clock Sale (OneUI / SESL)")
        property("sonar.sourceEncoding", "UTF-8")
        property("sonar.sources", "app/src/main/java,app/src/main/res,app/src/main/AndroidManifest.xml")
        property("sonar.tests", "app/src/test/java")
        property(
            "sonar.java.binaries",
            "app/build/intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes"
        )
        property(
            "sonar.coverage.jacoco.xmlReportPaths",
            "${project(":app").layout.buildDirectory.get()}/reports/jacoco/jacocoTestReport/jacocoTestReport.xml"
        )
        property(
            "sonar.androidLint.reportPaths",
            "${project(":app").layout.buildDirectory.get()}/reports/lint-results-debug.xml"
        )
        property(
            "sonar.junit.reportPaths",
            "${project(":app").layout.buildDirectory.get()}/test-results/testDebugUnitTest"
        )
        // Exclude Android UI shells, Canvas views, animators, and AAPT/ViewBinding generated classes
        // from unit-test line-coverage denominator (tested on-device via ADB/UI automation).
        property(
            "sonar.coverage.exclusions",
            listOf(
                "**/*Activity*.kt",
                "**/*App.kt",
                "**/LocalizedUnits.kt",
                "**/anim/**",
                "**/view/**",
                "**/tile/**",
                "**/databinding/**",
            ).joinToString(",")
        )
    }
}

tasks.cyclonedxBom {
    includeConfigs.set(listOf("debugRuntimeClasspath", "releaseRuntimeClasspath"))
    skipConfigs.set(listOf("debugUnitTestCompileClasspath", "debugUnitTestRuntimeClasspath"))
    projectType.set("application")
    schemaVersion.set("1.6")
    outputFormat.set("json")
    outputName.set("sbom-cyclonedx")
}
