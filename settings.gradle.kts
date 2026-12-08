pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "LeanCleaner"
include(":app")
// Photo Cleaner (github.com/Tanay7/Android-Duplicate-finder) as a library: look-alike, burst and blurry photos.
include(":photocleaner")
