plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.ludus"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.ludus"
        minSdk = 33
        targetSdk = 36
        // Goes up each time, so every build installs over the previous one.
        versionCode = (System.getenv("LUDUS_BUILD") ?: System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "0.2.$versionCode"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Every phone with Android 13 or later has one of these. Tor is big, so leave out the rest.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }

    signingConfigs {
        // The key never lives in the repo. Without it, builds are signed
        // with a throwaway key: they install, but not over a build with a different key.
        System.getenv("LUDUS_KEYSTORE")?.takeIf { it.isNotBlank() }?.let { path ->
            create("release") {
                storeFile = file(path)
                storePassword = System.getenv("LUDUS_KEYSTORE_PASSWORD")
                keyAlias = "ludus"
                keyPassword = System.getenv("LUDUS_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        // The emulator needs its own.
        debug { signingConfigs.findByName("release")?.let { signingConfig = it }; ndk { abiFilters += "x86_64" } }
        release {
            // Small enough to pass from phone to phone over Bluetooth.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "keep.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            // Only to try the finished app on GitHub's emulator, which is a different kind of machine from a phone.
            if (System.getenv("LUDUS_EMULATOR") != null) ndk { abiFilters += "x86_64" }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    // Otherwise the APK carries an encrypted list of its libraries that only Google can read.
    // Packed away, which halves how long Tor takes to pass from phone to phone.
    packaging { jniLibs.useLegacyPackaging = true }
    dependenciesInfo { includeInApk = false; includeInBundle = false }
}

// TorTest needs a newer Java than Android does, because the Tor library was built with one.
tasks.withType<Test>().configureEach { System.getenv("LUDUS_TEST_JAVA")?.let { executable = "$it/bin/java" } }

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":core"))
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation(platform("androidx.compose:compose-bom:2025.10.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    // Reaches friends who are far away, without a server. It only runs while somebody has gone online.
    implementation("info.guardianproject:tor-android:0.4.9.18.1")

    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test:rules:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
}

apply(from = rootProject.file("gradle/privacy.gradle.kts"))

// The Tor library says that it wants a newer SDK, but uses nothing from it.
tasks.configureEach { if (name.matches(Regex("check.*AarMetadata"))) enabled = false }

// Everybody's told what's new after an update, so a release has to say something.
val checkNews = tasks.register("checkNews") {
    val news = file("src/main/assets/news.txt")
    val build = android.defaultConfig.versionCode
    inputs.file(news); inputs.property("build", build)
    doLast { check(news.readLines().any { it.trim() == "[$build]" }) { "news.txt doesn't say what's new in version $build" } }
}
tasks.configureEach { if (name == "assembleRelease") dependsOn(checkNews) }

// What Desk needs to run on a computer. See "Look at it" in README.md.
tasks.register("deskPath") {
    val jars = configurations.named("debugRuntimeClasspath").map { c -> c.incoming.artifactView { attributes { attribute(Attribute.of("artifactType", String::class.java), "android-classes-jar") } }.files }
    val classes = layout.buildDirectory.dir("tmp/kotlin-classes/debug")
    val r = layout.buildDirectory.file("intermediates/compile_and_runtime_not_namespaced_r_class_jar/debug/processDebugResources/R.jar")
    dependsOn("compileDebugKotlin", "processDebugResources")
    inputs.files(jars)
    doLast { println("PATH=" + (listOf(classes.get().asFile, r.get().asFile) + jars.get().files).joinToString(":")) }
}
