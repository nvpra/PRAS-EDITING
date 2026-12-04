// The spike shell: a native Kotlin + Jetpack Compose app over the Rust
// engine (src/crates/concat-mobile). Its own application id, so it installs
// beside the shipping Slint app and never replaces it.
//
// GitHub-hosted runners share outbound IPs. Maven Central can answer 429
// before Gradle compiles our code. Try Google's public Central mirror first,
// keeping Maven Central as fallback for artifacts not yet mirrored.
pluginManagement {
    repositories {
        google()
        maven {
            url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        maven {
            url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
        }
        mavenCentral()
    }
}
rootProject.name = "concat-spike"
include(":app")
