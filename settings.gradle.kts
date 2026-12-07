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
        maven { setUrl("https://jitpack.io") }
    }
}

rootProject.name = "M3PlayDesktop"

// Module refolosite din M3 Play (Kotlin pur, fara Android)
include(":innertube")
include(":lrclib")
include(":kugou")

// Aplicatia desktop
include(":desktop")
