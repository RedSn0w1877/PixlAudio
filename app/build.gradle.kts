import java.io.File
import java.security.SecureRandom
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Properties
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.aboutlibraries)
    alias(libs.plugins.ksp)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.dagger.hilt.android)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.baselineprofile)
    id("kotlin-parcelize")
}

abstract class CopyThirdPartyNotices : DefaultTask() {
    @get:InputFile
    abstract val sourceFile: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @get:Inject
    abstract val fileSystemOperations: FileSystemOperations

    @TaskAction
    fun copyNotice() {
        fileSystemOperations.copy {
            from(sourceFile)
            into(outputDirectory)
        }
    }
}

// Load keystore properties early to avoid unresolved references inside the android block
val keystoreProperties = Properties().apply {
    val propFile = rootProject.file("keystore.properties")
    if (propFile.exists()) {
        propFile.inputStream().use { load(it) }
    }
}

val localProperties = Properties().apply {
    val propFile = rootProject.file("local.properties")
    if (propFile.exists()) {
        propFile.inputStream().use { load(it) }
    }
}

// Built-in cloud keys (handoff/2026-10-08-android-builtin-keys.md): the base64 AES-256 key that opens
// app/src/main/assets/cloud_defaults.enc. From the CLOUD_DEFAULTS_KEY environment variable (the CI secret), else
// local.properties, else empty: no key just means no built-in keys (forks, pull requests), never a failed build.
// Anything that is not base64 text (a trailing newline, a stray quote) is dropped so it can't break the generated
// BuildConfig, and the value is never printed.
val cloudDefaultsKey: String = (providers.environmentVariable("CLOUD_DEFAULTS_KEY").orNull?.takeIf { it.isNotBlank() }
    ?: localProperties.getProperty("CLOUD_DEFAULTS_KEY"))
    .orEmpty()
    .filter { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '+' || it == '/' || it == '=' }

// Built-in Claude key (Settings > AI features, Ask Taizo): the ANTHROPIC_API_KEY environment variable (the CI
// secret), else local.properties, else empty. It never goes into BuildConfig as a plain string: it is split into two
// XOR shares (a random pad and key XOR pad, hex), joined again only in memory by BuiltInClaudeKey. Empty means no
// cloud AI (forks, pull requests): the app uses the on-device model and the build never fails. Never printed.
val anthropicKeyShares: Pair<String, String> = run {
    val key = (providers.environmentVariable("ANTHROPIC_API_KEY").orNull?.takeIf { it.isNotBlank() }
        ?: localProperties.getProperty("ANTHROPIC_API_KEY"))
        .orEmpty()
        .trim()
        .filter { it.isLetterOrDigit() || it == '-' || it == '_' }
    if (key.isEmpty()) {
        "" to ""
    } else {
        val plain = key.toByteArray(Charsets.UTF_8)
        val pad = ByteArray(plain.size).also { SecureRandom().nextBytes(it) }
        val masked = ByteArray(plain.size) { i -> (plain[i].toInt() xor pad[i].toInt()).toByte() }
        fun ByteArray.hex(): String = joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
        masked.hex() to pad.hex()
    }
}

// Build identity for Settings > About > Diagnostics and the shareable log header: the commit this APK was
// built from (the CI's GITHUB_SHA, else `git rev-parse --short HEAD`, else "unknown") and the UTC build date.
// Never fails the build: a checkout without git just reports "unknown".
val gitCommitShort: String = (providers.environmentVariable("GITHUB_SHA").orNull
    ?.trim()?.takeIf { it.isNotEmpty() }?.take(7)
    ?: runCatching {
        providers.exec {
            commandLine("git", "rev-parse", "--short", "HEAD")
            workingDir(rootProject.projectDir)
            isIgnoreExitValue = true
        }.standardOutput.asText.get().trim()
    }.getOrNull())
    ?.takeIf { it.matches(Regex("[0-9a-fA-F]{4,40}")) }
    ?: "unknown"
val buildDateUtc: String = LocalDate.now(ZoneOffset.UTC).toString()

val enableAbiSplits = providers.gradleProperty("pixelplay.enableAbiSplits")
    .getOrElse("true")
    .toBoolean()

// One APK that installs on any phone (`app-universal-release.apk`), next to the per-ABI ones. Off by default:
// it is the biggest of the three. The release workflow turns it on, for a download that opens with a tap.
val enableUniversalApk = providers.gradleProperty("pixelplay.enableUniversalApk")
    .getOrElse("false")
    .toBoolean()

val enableComposeCompilerReports = providers.gradleProperty("pixelplay.enableComposeCompilerReports")
    .getOrElse("false")
    .toBoolean()

// The direct/GitHub build can point at the maintainer's hosted checkout without
// putting a payment provider secret in the APK. Leave it blank until the HTTPS
// checkout and its webhook verifier are deployed.
val plusCheckoutUrl = providers.gradleProperty("plusCheckoutUrl").getOrElse("")

val generatedNoticesAssets = layout.buildDirectory.dir("generated/assets/thirdPartyNotices")
val copyThirdPartyNotices = tasks.register<CopyThirdPartyNotices>("copyThirdPartyNotices") {
    sourceFile.set(rootProject.layout.projectDirectory.file("THIRD_PARTY_NOTICES.md"))
    outputDirectory.set(generatedNoticesAssets)
}

@Suppress("DEPRECATION")
android {
    namespace = "com.theveloper.pixelplay"
    compileSdk = 37

    sourceSets {
        getByName("androidTest") {
            assets.directories.add(file("$projectDir/schemas").path)
        }
    }

    androidResources {
        noCompress.add("tflite")
        noCompress.add("onnx")
        // Stored fonts are mmapped when a Typeface is built; deflated ones must be inflated
        // into memory first, on the main thread, at the first text layout (~2.4 MB larger APK).
        noCompress.add("ttf")
    }

    packaging {
        // LiteRT discovers the Google Tensor dispatch library through nativeLibraryDir.
        jniLibs.useLegacyPackaging = true
        if (enableUniversalApk) {
            // Phones only: the x86 libraries are for emulators and would only make the download bigger.
            jniLibs.excludes += listOf("lib/x86/**", "lib/x86_64/**")
        }
        resources {
            excludes += listOf(
                "META-INF/INDEX.LIST",
                "META-INF/DEPENDENCIES",
                "/META-INF/io.netty.versions.properties",
                "META-INF/CONTRIBUTORS.md",
                "META-INF/NOTICE.txt",
                "META-INF/NOTICE.md",
                // The Anthropic SDK's GraalVM native-image metadata (a 3.5 MB reflect-config.json): unused on Android.
                "META-INF/native-image/**",
                // Jackson (pulled in by the Anthropic SDK) ships a JPMS descriptor in every jar.
                "META-INF/versions/9/module-info.class",
                "module-info.class"
            )
            pickFirsts += listOf(
                "META-INF/LICENSE.md",
                "META-INF/LICENSE.txt",
                // Every Jackson jar has these two (Apache-2.0, identical).
                "META-INF/LICENSE",
                "META-INF/NOTICE"
            )
        }
    }

    defaultConfig {
        applicationId = "com.theveloper.pixelplay"
        minSdk = 30
        targetSdk = 35
        versionCode = (project.findProperty("APP_VERSION_CODE") as? String)?.toInt() ?: 1
        versionName = (project.findProperty("APP_VERSION_NAME") as? String) ?: "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Client ID de la app de Spotify (ver abajo: variable de entorno, luego local.properties).
        // Order: SPOTIFY_CLIENT_ID environment variable (the CI secret), then local.properties, then empty.
        // Empty only disables Spotify sign-in at runtime (the screen says so); it never fails the build.
        // A client ID is public (it travels in the OAuth URL) but is still stripped to safe characters.
        val spotifyClientId = (providers.environmentVariable("SPOTIFY_CLIENT_ID").orNull?.takeIf { it.isNotBlank() }
            ?: localProperties.getProperty("SPOTIFY_CLIENT_ID"))
            .orEmpty()
            .trim()
            .filter { it.isLetterOrDigit() || it == '-' || it == '_' }
        buildConfigField("String", "SPOTIFY_CLIENT_ID", "\"$spotifyClientId\"")
        // Optional catalog developer token for animated covers (data/canvas). Empty = the app uses the
        // anonymous web token instead. A JWT is base64url + dots only, so anything else is stripped.
        val catalogDeveloperToken = (providers.environmentVariable("APPLE_MUSIC_DEVELOPER_TOKEN").orNull?.takeIf { it.isNotBlank() }
            ?: localProperties.getProperty("APPLE_MUSIC_DEVELOPER_TOKEN"))
            .orEmpty()
            .trim()
            .filter { it.isLetterOrDigit() || it == '-' || it == '_' || it == '.' }
        buildConfigField("String", "APPLE_MUSIC_DEVELOPER_TOKEN", "\"$catalogDeveloperToken\"")
        buildConfigField("String", "CLOUD_DEFAULTS_KEY", "\"$cloudDefaultsKey\"")
        buildConfigField("String", "ANTHROPIC_KEY_A", "\"${anthropicKeyShares.first}\"")
        buildConfigField("String", "ANTHROPIC_KEY_B", "\"${anthropicKeyShares.second}\"")
        buildConfigField("String", "GIT_SHA", "\"$gitCommitShort\"")
        buildConfigField("String", "BUILD_DATE", "\"$buildDateUtc\"")
        buildConfigField("String", "PLUS_CHECKOUT_URL", "\"${plusCheckoutUrl.replace("\\", "\\\\").replace("\"", "\\\"")}\"")
    }

    signingConfigs {
        create("release") {
            storeFile = file("$rootDir/vz-pixelplay.jks")
            storePassword = keystoreProperties.getProperty("storePassword") ?: "dummyPassword"
            keyAlias = keystoreProperties.getProperty("keyAlias") ?: "dummyAlias"
            keyPassword = keystoreProperties.getProperty("keyPassword") ?: "dummyPassword"
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }

        release {
            val keystoreFile = file("$rootDir/vz-pixelplay.jks")
            signingConfig = if (keystoreFile.exists()) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }

        create("benchmark") {
            initWith(getByName("release"))
            matchingFallbacks += listOf("release")
            isDebuggable = false
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        // Robolectric render tests (LyricsRenderShotsTest) load the real resources: the lyrics font, strings.
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.useJUnitPlatform()
            // Gradle's 512 MB no longer hold them.
            it.maxHeapSize = "1g"
            // The pictures the render tests draw live outside of that, and a process never gives them back: after
            // some classes a new one starts. Without it GitHub's machine ran out of memory half way.
            it.setForkEvery(60L)
            // How many of them at once: -Ppixelplay.testForks=2 where there is room for it.
            it.maxParallelForks = providers.gradleProperty("pixelplay.testForks").orNull?.toIntOrNull()?.coerceIn(1, 4) ?: 1
        }
    }

    lint {
        checkReleaseBuilds = false
    }

    splits {
        abi {
            isEnable = enableAbiSplits
            reset()
            if (enableAbiSplits) {
                include("arm64-v8a", "armeabi-v7a")
                isUniversalApk = enableUniversalApk
            }
        }
    }

    bundle {
        abi.enableSplit = true
        density.enableSplit = true
        language.enableSplit = true
    }
}

androidComponents {
    onVariants(selector().all()) { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(
            copyThirdPartyNotices,
            CopyThirdPartyNotices::outputDirectory,
        )
    }
}

// Builds the release APKs and copies them to `release-upload/` named the way the in-app updater
// expects (`PixlAudio-v<name>-vc<code>-<abi>.apk`, see data/update/GitHubReleaseParser). Upload
// those files unchanged to a GitHub release. Remember to raise APP_VERSION_CODE first.
tasks.register<Copy>("prepareGitHubRelease") {
    dependsOn("assembleRelease")
    val versionCode = (project.findProperty("APP_VERSION_CODE") as? String) ?: "1"
    val versionName = (project.findProperty("APP_VERSION_NAME") as? String) ?: "1.0.0"
    from(layout.buildDirectory.dir("outputs/apk/release"))
    include("*-release.apk")
    rename { original ->
        val abi = original.removePrefix("app-").removeSuffix("release.apk").removeSuffix("-")
        "PixlAudio-v$versionName-vc$versionCode-${abi.ifEmpty { "universal" }}.apk"
    }
    into(rootProject.layout.projectDirectory.dir("release-upload"))
}

composeCompiler {
    // StrongSkipping is now enabled by default.
}

baselineProfile {
    // Keep release builds fast to invoke locally, but make generated profiles usable as
    // startup dex-layout input once they are checked into the app.
    automaticGenerationDuringBuild = false
    saveInSrc = true
    dexLayoutOptimization = true
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.incremental", "true")
    arg("room.generateKotlin", "true")
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)

        if (enableComposeCompilerReports) {
            val buildDir = project.layout.buildDirectory.get().asFile.absolutePath
            freeCompilerArgs.addAll(
                "-P", "plugin:androidx.compose.compiler.plugins.kotlin:reportsDestination=$buildDir/compose_compiler_reports",
                "-P", "plugin:androidx.compose.compiler.plugins.kotlin:metricsDestination=$buildDir/compose_compiler_metrics"
            )
        }

        freeCompilerArgs.addAll(
            "-P", "plugin:androidx.compose.compiler.plugins.kotlin:stabilityConfigurationPath=${project.rootDir.absolutePath}/app/compose_stability.conf"
        )
    }
}

dependencies {
    // Core & Optimization
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    implementation(libs.androidx.profileinstaller)
    "baselineProfile"(project(":baselineprofile"))

    // AndroidX & Compose
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.lifecycleprocess)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.material.icons.core)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.constraintlayout.compose)
    implementation(libs.androidx.foundation)
    implementation(libs.androidx.animation)
    implementation(libs.androidx.palette.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.ui.text.google.fonts)
    implementation(libs.material)
    implementation(libs.androidx.appcompat)
    implementation(libs.aboutlibraries.core)
    implementation(libs.aboutlibraries.compose.m3)

    // DI & Navigation
    implementation(libs.hilt.android)
    ksp(libs.hilt.android.compiler)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.navigation.runtime.ktx)

    // Storage & Paging
    implementation(libs.androidx.room.runtime)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.room.paging)
    implementation(libs.androidx.paging.runtime)
    implementation(libs.androidx.paging.compose)
    implementation(libs.androidx.paging.common)

    // Media & Files
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.dash)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.exoplayer.ffmpeg)
    implementation(libs.androidx.media3.exoplayer.midi)
    implementation(libs.androidx.media3.transformer)
    implementation(libs.androidx.mediarouter)
    implementation(libs.androidx.media)
    implementation(libs.coil.compose)
    implementation(libs.taglib)
    implementation(libs.jaudiotagger)
    implementation(libs.vorbisjava.core)
    implementation(libs.wavy.slider)
    implementation(libs.androidx.graphics.shapes)

    // Networking & Serialization
    implementation(libs.retrofit)
    implementation(libs.converter.gson)
    implementation(libs.okhttp)
    implementation(libs.logging.interceptor)
    implementation(libs.gson)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.collections.immutable)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.cio)

    // Identity & Background
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.play.services.wearable)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.androidx.security.crypto)
    // Custom Tabs: Spotify's OAuth login refuses to run inside an embedded WebView.
    implementation(libs.androidx.browser)
    implementation(libs.google.play.services.cast.framework)

    // On-device AI, the default for every AI feature (Settings > AI features):
    // - Gemini Nano through AICore (ML Kit GenAI Prompt API). The model ships with the system,
    //   nothing is bundled here; AICore downloads and updates it.
    // - The optional "Use downloaded AI model" (Gemma 4 E2B) through LiteRT-LM, which replaces
    //   MediaPipe LLM Inference (maintenance-only). It ships arm64-v8a/x86_64 .so files only, so
    //   the armeabi-v7a split has no engine and Settings hides the switch on 32-bit-only phones.
    implementation(libs.mlkit.genai.prompt)
    implementation(libs.litertlm.android)

    // Claude in the cloud (data/ai/claude): every AI feature when the phone is online, and Ask Taizo.
    // The SDK carries its own R8 rules (META-INF/proguard); proguard-rules.pro only silences the JVM-only
    // classes its dependencies mention.
    implementation(libs.anthropic.java)
    implementation(libs.kotlin.reflect)

    // On-device lyrics translation for the lyrics page's Translate button: Google ML Kit's
    // translator (one ~30 MB model per language, downloaded on first use) and its language ID
    // (bundled, works offline) to tell which language the lyrics are in.
    implementation(libs.mlkit.translate)
    implementation(libs.mlkit.language.id)

    // Song Tap's code route: CameraX for the scanner, zxing core to draw and to read the QR code.
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.zxing.core)

    // UI Utilities & Extra
    implementation(libs.timber)
    implementation(libs.generativeai)
    implementation(libs.smooth.corner.rect.android.compose)
    implementation(libs.reorderables)
    implementation(libs.codeview)
    implementation(libs.androidx.glance)
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.glance.material3)
    implementation(libs.kuromoji.ipadic)
    implementation(libs.pinyin4j.core)
    implementation(libs.accompanist.drawablepainter)
    implementation(libs.accompanist.permissions)
    implementation(libs.capturable) {
        exclude(group = "androidx.compose.animation")
        exclude(group = "androidx.compose.foundation")
        exclude(group = "androidx.compose.material")
        exclude(group = "androidx.compose.runtime")
        exclude(group = "androidx.compose.ui")
    }

    // Extracts playable YouTube stream URLs, including signature deciphering — the
    // NewPipe app's own library, updated continuously as YouTube changes its obfuscation.
    // Doing this by hand (see data/youtube/SignatureCipherSolver) stopped being viable once
    // YouTube restructured how the cipher is built; this is the maintained alternative.
    implementation(libs.newpipe.extractor)
    // NewPipeExtractor la usa como implementation, así que sus clases no llegan a nuestro
    // classpath de compilación solo por depender de la librería; hay que declararla aparte.
    implementation(libs.nanojson)
    // WebSettingsCompat/WebViewFeature para el WebView que resuelve el poToken.
    implementation(libs.androidx.webkit)

    // LiteRT 2.2 supplies both the CPU Interpreter and the CompiledModel NPU API.
    // A Google Tensor AOT asset + bundled dispatch library are required for TPU execution.
    // Do not also include tensorflow-lite: its Interpreter classes duplicate this artifact.
    implementation(libs.litert)

    // Lyric alignment uses ONNX Runtime. An accepted NNAPI provider alone does not
    // establish that any particular operation ran on the Pixel TPU.
    implementation(libs.onnxruntime.android)
    // LRCLIB Lyricsfile uses constrained YAML; SafeConstructor rejects custom tags.
    implementation("org.yaml:snakeyaml:2.7")

    // Projects
    implementation(project(":shared"))
    // The music brain's pure logic (docs/brain-spec.md): Kotlin JVM, no Android dependency.
    implementation(project(":brain"))
    // Song Tap's pure logic (handoff/2026-11-20-song-tap.md): Kotlin JVM, no Android dependency.
    implementation(project(":songtap"))
    implementation(project(":automix"))
    implementation(project(":listenparty"))

    // Testing (Unit)
    testImplementation(libs.junit.jupiter.api)
    testImplementation(libs.junit.jupiter.params)
    testRuntimeOnly(libs.junit.jupiter.engine)
    // JUnit 4 (Vintage) — required for legacy JUnit 4 tests under useJUnitPlatform()
    testImplementation(libs.junit)
    testRuntimeOnly(libs.junit.vintage.engine)
    testRuntimeOnly(libs.junitplatformlauncher)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.mockk)
    testImplementation(libs.turbine)
    testImplementation(libs.truth)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.junit)
    testImplementation(libs.androidx.room.testing)
    testImplementation(kotlin("test"))
    // JVM render tests: Compose drawn by Robolectric's native graphics, saved as PNGs by Roborazzi.
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.ui.test.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)

    // Testing (Instrumentation)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.room.testing)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.truth)
    androidTestImplementation(libs.mockk)
    androidTestImplementation(libs.worktesting)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    androidTestImplementation(libs.androidx.benchmark.macro.junit4)
    androidTestImplementation(libs.androidx.uiautomator)

    // Debug
    debugImplementation(platform(libs.androidx.compose.bom))
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)

    constraints {
        // Fix vulnerabilities in transitive dependencies
        implementation(libs.netty.common)
        implementation(libs.netty.handler)
        implementation(libs.netty.codec.http)
        implementation(libs.netty.codec.http2)
        implementation(libs.bouncycastle.bcprov)
        implementation(libs.bouncycastle.bcpkix)
        implementation(libs.commons.lang3)
        implementation(libs.jdom2)
        implementation(libs.jose4j)
        implementation(libs.apache.httpclient)
    }
}

tasks.withType<Test> {
    useJUnitPlatform()
    // Roborazzi without its Gradle plugin: always write the PNGs (build/outputs/roborazzi); they are looked at,
    // not compared. Robolectric draws through its hardware renderer so layers, blend modes and blurs render.
    systemProperty("roborazzi.test.record", "true")
    systemProperty("robolectric.pixelCopyRenderMode", "hardware")
}
