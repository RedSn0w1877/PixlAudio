// Listen Party's logic (docs/listen-party-spec.md): one phone plays, up to three more in the room play along.
//
// Kotlin JVM, standard library only, like :brain and :songtap. The root package decides (wire format, clock
// offset, who may join, how a guest stays in time) and is integer only: the iOS port reproduces it from
// listenparty/src/test/resources/listenparty-golden. The net package is the one place with sockets, files and
// threads (java.net only), so a whole party runs over loopback in a plain JVM test. PurityTest holds the line.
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
    testImplementation(libs.junit.jupiter.params)
    testRuntimeOnly(libs.junit.jupiter.engine)
    testRuntimeOnly(libs.junitplatformlauncher)
}

tasks.withType<Test> {
    useJUnitPlatform()
}

// `./gradlew :listenparty:generateGolden` rewrites listenparty/src/test/resources/listenparty-golden/ from the Kotlin
// in this module. JVM only: no Android build. PartyGoldenTest fails when the files that are checked in
// differ from a fresh run; the iOS repo copies the folder byte for byte (Fixtures/listenparty) and must match.
tasks.register<JavaExec>("generateGolden") {
    group = "verification"
    description = "Regenerates Listen Party's golden vectors (listenparty/src/test/resources/listenparty-golden)."
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.theveloper.pixelplay.listenparty.GoldenGenerator")
    args(layout.projectDirectory.asFile.absolutePath)
}
