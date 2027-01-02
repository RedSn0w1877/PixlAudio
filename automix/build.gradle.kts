// AutoMix: what makes a good way from one song into the next, and the sound of it.
// Kotlin JVM, standard library only: no Android class can get in, and the same code runs on a PC for listening tests.
plugins {
    alias(libs.plugins.jetbrains.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
    }
}

dependencies {
    testImplementation(libs.junit.jupiter.api)
    testRuntimeOnly(libs.junit.jupiter.engine)
    testRuntimeOnly(libs.junitplatformlauncher)
}

tasks.withType<Test> {
    useJUnitPlatform()
    // Whole minutes of sound in eight layers, several ideas at once.
    maxHeapSize = "1800m"
}
