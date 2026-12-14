pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // 友盟官方离线 SDK 包（版本固定、可离线构建），来自官方下发的 zip
        maven { setUrl(file("libs/umeng-maven").toURI()) }
        mavenCentral()
        maven { setUrl("https://repo1.maven.org/maven2/") }
    }
}

rootProject.name = "ShiftKeeper"
include(":app")
