pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenCentral()
        maven("https://repo.papermc.io/repository/maven-public/")
        maven("https://repo.polar.top/repository/polar/")
        exclusiveContent {
            forRepository { maven("https://maven.maxhenkel.de/repository/public/") }
            filter { includeModule("de.maxhenkel.voicechat", "voicechat-api") }
        }
    }
}

rootProject.name = "EnthusiaStaff"

include(
    "common",
    "discord-platform-api",
    "moderation-platform-api",
    "domain",
    "integration-contracts",
    "persistence",
    "protocol",
    "paper",
    "paper-authority-bridge",
    "velocity",
    "staff-bot",
    "integration-tests",
)
