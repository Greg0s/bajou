pluginManagement {
    repositories {
        google()
        // Official Google mirror of Maven Central: avoids its rate limits.
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
    }
}
rootProject.name = "bajou"
include(":core", ":data", ":app", ":trial", ":shrunk")
