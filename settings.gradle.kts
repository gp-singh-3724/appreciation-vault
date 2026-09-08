pluginManagement {
    // build-logic is an INCLUDED BUILD, not buildSrc. buildSrc would put its own Kotlin on this
    // build's classpath and collide the first time gradle/libs.versions.toml bumps Kotlin; an
    // included build keeps its own. It contributes com.example.vault.design-tokens.
    includeBuild("build-logic")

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

rootProject.name = "appreciation-vault"

include(":shared")
