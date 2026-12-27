import java.util.Properties
import org.gradle.internal.os.OperatingSystem
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "dev.yazin.keyboard"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.yazin.keyboard"
        minSdk = 29
        targetSdk = 36
        versionCode = 8
        versionName = "0.8"
    }

    // Release signing comes from keystore.properties (git-ignored: storeFile, storePassword, keyAlias, keyPassword)
    // or, in CI, from the KEYSTORE_FILE, KEYSTORE_PASSWORD, KEY_ALIAS and KEY_PASSWORD environment variables.
    // Without either, release builds are signed with the debug key, which is fine for sideloading your own build.
    val keystore = rootProject.file("keystore.properties").takeIf { it.exists() }
        ?.let { f -> Properties().apply { f.inputStream().use(::load) } }
        ?: System.getenv("KEYSTORE_FILE")?.takeIf { it.isNotBlank() }?.let { path ->
            Properties().apply {
                setProperty("storeFile", path)
                setProperty("storePassword", System.getenv("KEYSTORE_PASSWORD"))
                setProperty("keyAlias", System.getenv("KEY_ALIAS"))
                setProperty("keyPassword", System.getenv("KEY_PASSWORD"))
            }
        }
    signingConfigs {
        if (keystore != null) create("release") {
            storeFile = rootProject.file(keystore.getProperty("storeFile"))
            storePassword = keystore.getProperty("storePassword")
            keyAlias = keystore.getProperty("keyAlias")
            keyPassword = keystore.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName(if (keystore != null) "release" else "debug")
        }
    }

    buildFeatures { buildConfig = true }

    // Lets JVM tests construct small Android value classes (ExtractedText) used by the editor.
    testOptions { unitTests.isReturnDefaultValues = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    sourceSets["main"].assets.srcDir(rootProject.file("engine/build/dict"))
    sourceSets["main"].assets.srcDir(rootProject.file("engine/build/emoji"))
    sourceSets["main"].jniLibs.srcDir(layout.buildDirectory.dir("speech"))
    // Dictionaries are memory-mapped straight from the APK, so they must stay uncompressed.
    androidResources { noCompress += "dict" }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":engine"))
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("androidx.preference:preference-ktx:1.2.1")
    implementation("androidx.autofill:autofill:1.3.0") // inline autofill chip styles (Android 11+)
    testImplementation("junit:junit:4.13.2")
}

// speech/ (Rust, dictation on the phone) for each kind of phone, and x86_64 for the emulator. Needs rustup and the NDK.
val buildSpeech = tasks.register("buildSpeech")
for ((abi, target, clang) in listOf(
    Triple("arm64-v8a", "aarch64-linux-android", "aarch64-linux-android29-clang"),
    Triple("armeabi-v7a", "armv7-linux-androideabi", "armv7a-linux-androideabi29-clang"),
    Triple("x86_64", "x86_64-linux-android", "x86_64-linux-android29-clang"),
)) {
    val build = tasks.register<Exec>("buildSpeech-$abi") {
        val crate = rootProject.file("speech")
        val out = layout.buildDirectory.dir("speech/$abi").get().asFile
        inputs.files(fileTree(crate) { exclude("target") })
        outputs.dir(out)
        workingDir = crate
        val ndk = android.sdkDirectory.resolve("ndk").listFiles().orEmpty().maxByOrNull { it.name.substringBefore('.').toIntOrNull() ?: 0 }
        val host = if (OperatingSystem.current().isMacOsX) "darwin-x86_64" else "linux-x86_64"
        environment("CARGO_TARGET_${target.uppercase().replace('-', '_')}_LINKER", "$ndk/toolchains/llvm/prebuilt/$host/bin/$clang")
        val cargo = File(System.getProperty("user.home"), ".cargo/bin/cargo").takeIf { it.exists() }?.path ?: "cargo"
        commandLine(cargo, "build", "--release", "--locked", "--quiet", "--target", target)
        doFirst { if (ndk == null) throw GradleException("Install the Android NDK: sdkmanager 'ndk;27.0.12077973'") }
        doLast { crate.resolve("target/$target/release/libspeech.so").copyTo(out.resolve("libspeech.so"), overwrite = true) }
    }
    buildSpeech { dependsOn(build) }
}

tasks.named("preBuild") { dependsOn(":engine:buildDicts", ":engine:buildEmoji", buildSpeech) }

tasks.withType<Test>().configureEach {
    // The accuracy harness is slow (it rebuilds dictionaries); run it with -Pharness.
    systemProperty("harness", project.hasProperty("harness").toString())
    maxHeapSize = "3g"
}
