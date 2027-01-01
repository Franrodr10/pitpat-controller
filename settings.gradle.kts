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
        mavenCentral()
    }
}

rootProject.name = "apps-fran"

// Las reglas viven en módulos de Kotlin puro (motor-*), que se prueban sin Android.
include(":motor-gastos", ":gastos", ":motor-entrenos", ":entrenos", ":comun")
include(":lector")
// Hace de app del banco y de Google Wallet en el emulador. No se publica.
include(":avisos-de-prueba")
