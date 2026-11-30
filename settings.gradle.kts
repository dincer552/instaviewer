pluginManagement {
    repositories {
        maven { url = uri("/tmp/local-maven") }
        maven { url = uri("https://dl.google.com/dl/android/maven2") }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        maven { url = uri("/tmp/local-maven") }
        maven { url = uri("https://dl.google.com/dl/android/maven2") }
        mavenCentral()
    }
}
rootProject.name = "InstaViewer"
include(":app")
