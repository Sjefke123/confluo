pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "Confluo"
include(":app", ":core", ":design", ":mail", ":sms", ":bridge", ":contacts", ":discord", ":ai", ":backup")
