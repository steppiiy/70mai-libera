pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "70maiLibera"
include(":app")
include(":protocol-core")
project(":protocol-core").projectDir = file("third_party/70mai_file_protocol/core")
include(":protocol-android")
project(":protocol-android").projectDir = file("third_party/70mai_file_protocol/android")
