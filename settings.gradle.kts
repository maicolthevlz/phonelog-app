pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}

rootProject.name = "phonelog"

// Núcleo compartido: Java puro, sin Spring y sin Android (ADR-0001).
include(":packages:phonelog-core")

// Banco de trabajo local: Spring Boot en el PC, nunca en el APK (ADR-0001).
