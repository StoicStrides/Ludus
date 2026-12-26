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
        debug { signingConfigs.findByName("release")?.let { signingConfig = it } }
        release {
            // Small enough to pass from phone to phone over Bluetooth.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "keep.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    // Otherwise the APK carries an encrypted list of its libraries that only Google can read.
    dependenciesInfo { includeInApk = false; includeInBundle = false }
}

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
}

apply(from = rootProject.file("gradle/privacy.gradle.kts"))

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
