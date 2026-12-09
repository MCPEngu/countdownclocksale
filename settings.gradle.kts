import java.util.Properties

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
        mavenLocal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        google()
        mavenCentral()
        mavenLocal()

        val githubProps = Properties().apply {
            val propsFile = file("github.properties")
            if (propsFile.exists()) {
                propsFile.inputStream().use(::load)
            }
        }
        val ghUser = providers.gradleProperty("ghUsername").orNull?.takeIf { it.isNotBlank() }
            ?: githubProps.getProperty("ghUsername")?.takeIf { it.isNotBlank() }
            ?: providers.environmentVariable("GH_USERNAME").orNull?.takeIf { it.isNotBlank() }
            ?: providers.environmentVariable("GITHUB_ACTOR").orNull?.takeIf { it.isNotBlank() }
        val ghToken = providers.gradleProperty("ghAccessToken").orNull?.takeIf { it.isNotBlank() }
            ?: githubProps.getProperty("ghAccessToken")?.takeIf { it.isNotBlank() }
            ?: providers.environmentVariable("GH_ACCESS_TOKEN").orNull?.takeIf { it.isNotBlank() }
            ?: providers.environmentVariable("GITHUB_TOKEN").orNull?.takeIf { it.isNotBlank() }

        if (ghUser != null && ghToken != null) {
            listOf(
                "https://maven.pkg.github.com/tribalfs/oneui-design",
                "https://maven.pkg.github.com/tribalfs/sesl-androidx",
                "https://maven.pkg.github.com/tribalfs/sesl-material-components-android",
            ).forEach { repoUrl ->
                maven {
                    url = uri(repoUrl)
                    credentials {
                        username = ghUser
                        password = ghToken
                    }
                    content {
                        includeGroup("io.github.tribalfs")
                        includeGroupByRegex("sesl\\..*")
                    }
                }
            }
        }
    }
}
rootProject.name = "countdownclocksale"
include(":app")
