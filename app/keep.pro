# Crash reports from a phone should still make sense, so only unused code goes and nothing is renamed.
-dontobfuscate
# Tor's own code reaches into these by name.
-keep class org.torproject.jni.** { *; }
-keep class net.freehaven.tor.control.** { *; }
