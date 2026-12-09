import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val repoRoot: File = rootProject.projectDir.parentFile

/** `-Pmdm.abis=x86_64` for an emulator; phones are arm64-v8a. */
val abis = (findProperty("mdm.abis") as String? ?: "arm64-v8a").split(',').map(String::trim)

/** The certificate verifier's Android half must be the version Cargo.lock has. */
val verifierVersion: String = repoRoot.resolve("Cargo.lock").readLines().let { lines ->
    val at = lines.indexOfFirst { it.trim() == "name = \"rustls-platform-verifier-android\"" }
    check(at >= 0) { "rustls-platform-verifier-android isn't in Cargo.lock" }
    lines.drop(at + 1).first { it.trim().startsWith("version = ") }.substringAfter('"').substringBefore('"')
}

/** Release signing, from a properties file kept outside the repository. */
val keystore: Properties? = System.getenv("MDM_KEYSTORE_PROPS")?.takeIf { it.isNotBlank() }?.let { path ->
    Properties().apply { File(path).inputStream().use { load(it) } }
}

android {
    namespace = "io.github.hald2020aa.mdm"
    compileSdk = 36
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "io.github.hald2020aa.mdm"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"
        ndk { abiFilters += abis }
    }

    signingConfigs {
        keystore?.let { props ->
            create("release") {
                storeFile = File(props.getProperty("storeFile"))
                storePassword = props.getProperty("storePassword")
                keyAlias = props.getProperty("keyAlias")
                keyPassword = props.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = keystore?.let { signingConfigs.getByName("release") }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    sourceSets.getByName("main") {
        jniLibs.srcDir(layout.buildDirectory.dir("rustJniLibs"))
        assets.srcDir(layout.buildDirectory.dir("licenseAssets"))
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":core"))
    val composeBom = platform("androidx.compose:compose-bom:2025.10.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.documentfile:documentfile:1.1.0")
    implementation("androidx.window:window:1.4.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("org.rustls:rustls-platform-verifier:$verifierVersion")
}

/** libmdmmobile.so: crates/mobile (the MDM engines) built with cargo-ndk. */
val cargoBuild = tasks.register<Exec>("cargoBuild") {
    workingDir = repoRoot
    val out = layout.buildDirectory.dir("rustJniLibs").get().asFile
    val args = mutableListOf("cargo", "ndk", "--platform", "26", "--link-libcxx-shared", "-o", out.path)
    abis.forEach { args += listOf("-t", it) }
    args += listOf("build", "--release", "-p", "mdm-mobile")
    commandLine(args)
}

val licenseAssets = tasks.register<Copy>("licenseAssets") {
    from(repoRoot) { include("LICENSE", "ATTRIBUTION-UPSTREAM.md") }
    into(layout.buildDirectory.dir("licenseAssets"))
}

tasks.named("preBuild") {
    dependsOn(licenseAssets)
    if (findProperty("mdm.skipCargo") != "true") dependsOn(cargoBuild)
}
