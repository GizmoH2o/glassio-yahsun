import java.util.Properties
import org.gradle.kotlin.dsl.support.serviceOf
import org.gradle.process.ExecOperations

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Kept in local.properties, which is not committed: the Trakt and Nuvio keys, and the release signing key's settings.
val localProps = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

android {
    // The code's package; the app installs as its own (applicationId), apart from the original Glassio
    // (com.glasslauncher.tv), so both can be on one TV.
    namespace = "com.glasslauncher.tv"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.glassioyahsun.tv"
        // Live TV's channels in the TV's search: a name of the app's own (two installed apps can't share one).
        resValue("string", "live_search_authority", "$applicationId.live.search")
        minSdk = 28
        targetSdk = 35
        versionCode = 64
        versionName = "6.0.0"
        // TV boxes are ARM: the depth model's native library only for those (keeps the download small).
        ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a") }
        // Trakt app (PKCE, no secret).
        buildConfigField("String", "TRAKT_CLIENT_ID", "\"${localProps.getProperty("TRAKT_CLIENT_ID", "")}\"")
        buildConfigField("String", "NUVIO_ANON_KEY", "\"${localProps.getProperty("NUVIO_ANON_KEY", "")}\"")
        buildConfigField("String", "TMDB_READ_TOKEN", "\"${localProps.getProperty("TMDB_READ_TOKEN", "")}\"")
        buildConfigField("String", "SIMKL_CLIENT_ID", "\"${localProps.getProperty("SIMKL_CLIENT_ID", "")}\"")
    }
    // Glassio Yahsun's release key (RELEASE_STORE_FILE and the rest in local.properties). Without it, a release build
    // is signed with the local debug key instead: fine to try, but it won't update a published release
    // (tools/release.sh refuses to publish it).
    val releaseStore = localProps.getProperty("RELEASE_STORE_FILE")?.let { file(it) }?.takeIf { it.exists() }
    signingConfigs {
        if (releaseStore != null) create("release") {
            storeFile = releaseStore
            storePassword = localProps.getProperty("RELEASE_STORE_PASSWORD")
            keyAlias = localProps.getProperty("RELEASE_KEY_ALIAS")
            keyPassword = localProps.getProperty("RELEASE_KEY_PASSWORD")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName(if (releaseStore != null) "release" else "debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // NewPipe Extractor uses java.nio / java.time below Android 13.
        isCoreLibraryDesugaringEnabled = true
    }
    buildFeatures { compose = true; buildConfig = true }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    // Unit tests run on the computer (./gradlew testDebugUnitTest); Android calls return defaults there.
    testOptions { unitTests.isReturnDefaultValues = true }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

// On Windows something (the virus scanner, usually) still holds the last build's classes.dex for a moment, and R8
// can't write over it ("being used by another process"): its folder goes first, waiting up to 15 s for the lock.
tasks.matching { it.name == "minifyReleaseWithR8" }.configureEach {
    val out = layout.buildDirectory.dir("intermediates/dex/release/minifyReleaseWithR8").get().asFile
    doFirst {
        for (i in 0 until 30) {
            if (!out.exists() || out.deleteRecursively()) break
            Thread.sleep(500)
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("io.coil-kt.coil3:coil-compose:3.3.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.3.0")
    // WebDAV backups (PROPFIND, MKCOL): the version coil already brings, named so it stays.
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.coil-kt.coil3:coil-video:3.3.0")
    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.11.1")
    implementation("androidx.media3:media3-exoplayer-rtsp:1.11.1")
    implementation("androidx.media3:media3-ui:1.11.1")
    // Shuffle in other apps' music players (their MediaSessionCompat).
    implementation("androidx.media:media:1.7.0")
    implementation("androidx.webkit:webkit:1.14.0")
    implementation("com.google.zxing:core:3.5.3")
    // Trailers played by Glassio's own player (no YouTube page): finds the trailer's video and sound streams.
    implementation("com.github.teamnewpipe:NewPipeExtractor:v0.26.5")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")
    implementation("dev.mobile:dadb:1.2.10")
    // Depth effect on photos: runs a small depth model (downloaded on first use) on the TV.
    implementation("com.google.ai.edge.litert:litert:1.4.0")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    // The backup's lock, checked on the computer: ./gradlew testReleaseUnitTest (tools/release.sh runs it).
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}

// The full guide's reader (rust/guide), for the TV's two kinds of processor. Without Rust on the computer the app is built
// without it and reads the guide with its own reader (slower): tools/release.sh doesn't publish that.
val guideLibs = layout.buildDirectory.dir("generated/guideLibs")
val rustGuide = rootProject.file("rust/guide")
val buildGuideReader by tasks.registering {
    inputs.files(fileTree(rustGuide) { exclude("target") })
    outputs.dir(guideLibs)
    val sdk = android.sdkDirectory
    val out = guideLibs.get().asFile
    val exec = serviceOf<ExecOperations>()
    doLast {
        out.deleteRecursively()
        val windows = System.getProperty("os.name").startsWith("Windows")
        val cargo = (System.getenv("PATH") ?: "").split(File.pathSeparator).map { File(it, if (windows) "cargo.exe" else "cargo") }.firstOrNull { it.exists() }
        val ndk = File(sdk, "ndk").listFiles()?.filter { File(it, "toolchains/llvm/prebuilt").exists() }?.maxByOrNull { it.name }
        if (cargo == null || ndk == null) {
            logger.warn("No Rust or no Android NDK here: built without the fast guide reader")
            return@doLast
        }
        val bin = File(File(ndk, "toolchains/llvm/prebuilt").listFiles()!!.first(), "bin")
        for ((abi, target, clang) in listOf(
            Triple("armeabi-v7a", "armv7-linux-androideabi", "armv7a-linux-androideabi28-clang"),
            Triple("arm64-v8a", "aarch64-linux-android", "aarch64-linux-android28-clang"))) {
            val built = exec.exec {
                isIgnoreExitValue = true
                workingDir = rustGuide
                environment("CARGO_TARGET_" + target.uppercase().replace('-', '_') + "_LINKER", File(bin, if (windows) "$clang.cmd" else clang).path)
                // Pages of 16 KB, which newer devices have.
                environment("CARGO_TARGET_" + target.uppercase().replace('-', '_') + "_RUSTFLAGS", "-Clink-arg=-Wl,-z,max-page-size=16384")
                commandLine(cargo.path, "build", "--release", "--locked", "--quiet", "--lib", "--target", target)
            }
            if (built.exitValue != 0) throw GradleException("rust/guide didn't build for $abi (above). No Android targets yet? rustup target add $target")
            File(rustGuide, "target/$target/release/libglassio_guide.so").copyTo(File(out, "$abi/libglassio_guide.so"), overwrite = true)
        }
    }
}
android.sourceSets["main"].jniLibs.srcDir(guideLibs)
tasks.named("preBuild") { dependsOn(buildGuideReader) }

// The changelog goes into the app, for What's new after an update.
val copyChangelog by tasks.registering(Copy::class) {
    from(rootProject.file("CHANGELOG.md"))
    into(layout.buildDirectory.dir("generated/changelog"))
}
android.sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/changelog"))
tasks.named("preBuild") { dependsOn(copyChangelog) }
