/**
 * Ludus must never report to anyone. These checks stop the build if a library appears that isn't Tor or part of
 * Android's or Kotlin's own open-source toolkits, or if the finished app asks Android for any permission that isn't
 * listed here.
 *
 * It does need the internet permission, for playing with friends who are far away. So they also stop the build if any
 * part of it that isn't about Tor could open a connection.
 */
val checkSockets = tasks.register("checkSockets") {
    val source = files("src/main", rootProject.file("core/src/main")).asFileTree.matching { include("**/*.kt", "**/*.java") }
    inputs.files(source)
    doLast {
        // Tor.kt starts it, and TorNode.kt talks to it on the phone itself. Neither knows any other way out.
        val tor = setOf("Tor.kt", "TorNode.kt")
        val ways = Regex("""java\.net\.|javax\.net|java\.nio\.channels|android\.net\.(?!Uri\b|ConnectivityManager\b|Network\b)|android\.webkit|DownloadManager|HttpURLConnection|\bSocket\(|\bURL\(|okhttp|ktor""")
        val found = source.files.filter { it.name !in tor }.flatMap { f -> f.readLines().withIndex().filter { ways.containsMatchIn(it.value) }.map { "${f.name}:${it.index + 1}" } }
        check(found.isEmpty()) { "Only Tor.kt and TorNode.kt may connect to anything: $found" }
    }
}

val checkLibraries = tasks.register("checkLibraries") {
    val libraries = configurations.named("releaseRuntimeClasspath").flatMap { it.incoming.artifacts.resolvedArtifacts }
        .map { all -> all.map { it.id.componentIdentifier.displayName }.toSortedSet().toList() }
    inputs.property("libraries", libraries)
    doLast {
        val allowed = listOf(
            "project :core", "androidx.", "org.jetbrains.", "org.jetbrains:annotations:", "org.jspecify:",
            "com.google.guava:listenablefuture:",
            // Tor itself, and nothing else from its makers. See Tor.kt.
            "info.guardianproject:tor-android:",
        )
        val others = libraries.get().filter { lib -> allowed.none(lib::startsWith) }
        check(others.isEmpty()) { "Not allowed in Ludus: $others" }
    }
}

val checkPermissions = tasks.register("checkPermissions") {
    val manifest = layout.buildDirectory.file("intermediates/merged_manifest/release/processReleaseMainManifest/AndroidManifest.xml")
    dependsOn("processReleaseMainManifest")
    inputs.file(manifest)
    doLast {
        val allowed = setOf(
            "android.permission.BLUETOOTH_ADVERTISE", "android.permission.BLUETOOTH_CONNECT", "android.permission.BLUETOOTH_SCAN",
            "android.permission.VIBRATE",
            // For friends who are far away, through Tor and nothing else. See checkSockets.
            "android.permission.INTERNET",
            // To notice when the phone has changed networks, which Tor doesn't.
            "android.permission.ACCESS_NETWORK_STATE", "android.permission.CHANGE_NETWORK_STATE",
            // So that a table far away doesn't freeze while its host looks at a message.
            "android.permission.FOREGROUND_SERVICE", "android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE",
            // For passing new versions from phone to phone. It opens Android's own installer, which always asks.
            "android.permission.REQUEST_INSTALL_PACKAGES",
            // Android's own toolkit declares this one for the app's private use. It gives access to nothing.
            "app.ludus.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
        )
        val asked = Regex("""<uses-permission[^>]*?android:name="([^"]+)"""").findAll(manifest.get().asFile.readText())
            .map { it.groupValues[1] }.toSet()
        check((asked - allowed).isEmpty()) { "Ludus would ask for ${asked - allowed}" }
    }
}

tasks.named("preBuild") { dependsOn(checkLibraries, checkSockets) }
tasks.configureEach { if (name == "assembleRelease") dependsOn(checkPermissions) }
