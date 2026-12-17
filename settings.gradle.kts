// Standalone build of the shared spatial audio / stage kit. Host apps include the modules from a git subtree
// (see README "Consuming"), so module build files declare plugins without versions.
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
        maven {
            url = uri("https://artifact.bytedance.com/repository/Volcengine")
            name = "Volcengine"
        }
    }
}

rootProject.name = "naiwa-spatial-kit"

include(":spatial-audio-logic")
include(":spatial-audio-android")
include(":spatial-stage-logic")
include(":spatial-stage-android")
