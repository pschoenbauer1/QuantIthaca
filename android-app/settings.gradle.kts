pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "AndroidApp"
include(":weather")
include(":alarm")
include(":ps-spotify")
include(":spotify")
include(":ps-chess")
include(":ps-mastermind")
