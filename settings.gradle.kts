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

rootProject.name = "UoaiCaptions"

include(":uoai-sdk")
include(":app")
include(":core:model")
include(":core:uoai")
include(":core:media")
include(":core:caption")
include(":core:database")
include(":core:designsystem")
include(":feature:home")
include(":feature:preflight")
include(":feature:processing")
include(":feature:editor")
include(":feature:export")
include(":feature:diagnostics")
