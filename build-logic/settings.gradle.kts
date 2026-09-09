// build-logic is an INCLUDED BUILD, not buildSrc.
//
// buildSrc puts its Kotlin plugin on the *consuming* build's classpath, which means the
// first Kotlin version bump in gradle/libs.versions.toml collides with whatever buildSrc
// resolved. An included build keeps its own classpath, so the generator and the app can
// disagree about Kotlin without either one breaking.

pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        google()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenCentral()
        google()
    }
    // The root catalog is the single place versions are pinned. This build reads it rather
    // than keeping a second copy that can drift.
    versionCatalogs {
        create("libs") {
            from(files("../gradle/libs.versions.toml"))
        }
    }
}

rootProject.name = "build-logic"
