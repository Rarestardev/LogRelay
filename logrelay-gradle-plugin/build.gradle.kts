import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    `java-gradle-plugin`
    `maven-publish`
}

group = "com.github.rarestardev"
version = "2.1.0"

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
    withSourcesJar()
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        allWarningsAsErrors.set(true)
    }
}

gradlePlugin {
    plugins {
        create("logRelay") {
            id = "com.rarestardev.logrelay"
            implementationClass = "com.rarestardev.logrelay.gradle.LogRelayGradlePlugin"
            displayName = "LogRelay Mapping Uploader Plugin"
            description = "Injects per-build R8 mapping UUIDs and uploads mapping.txt files to LogRelay."
        }
    }
}

dependencies {
    compileOnly("com.android.tools.build:gradle-api:9.3.2")
    implementation("com.google.code.gson:gson:2.11.0")
    testImplementation(libs.junit)
}
