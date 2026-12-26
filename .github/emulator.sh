#!/usr/bin/env bash
# Starts an Android emulator on GitHub's machine and runs the tests that need a real Android.
set -uo pipefail
stop() { echo "::error title=Emulator::$1 $(tail -c 700 "${2:-/dev/null}" | tr '\n' ' ')"; exit 1; }
echo 'KERNEL=="kvm", GROUP="kvm", MODE="0666", OPTIONS+="static_node=kvm"' | sudo tee /etc/udev/rules.d/99-kvm.rules > /dev/null
sudo udevadm control --reload-rules && sudo udevadm trigger --name-match=kvm
export ANDROID_AVD_HOME="$PWD/avd"
mkdir -p "$ANDROID_AVD_HOME"
bin="$ANDROID_HOME/cmdline-tools/latest/bin"
image="system-images;android-35;default;x86_64"
# "yes" ends with an error by design, when nobody listens any more.
{ yes || true; } 2> /dev/null | "$bin/sdkmanager" --install emulator platform-tools "$image" > sdk.log 2>&1 || stop "Can't install it." sdk.log
echo no | "$bin/avdmanager" create avd --force --name ludus --package "$image" > avd.log 2>&1 || stop "Can't create it." avd.log
"$ANDROID_HOME/emulator/emulator" -avd ludus -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect -memory 3072 > emulator.log 2>&1 &
adb="$ANDROID_HOME/platform-tools/adb"
timeout 300 "$adb" wait-for-device shell 'while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 1; done' || stop "It didn't start." emulator.log
./gradlew --console=plain :app:connectedDebugAndroidTest 2>&1 | tee gradle.log
result=${PIPESTATUS[0]}
# GitHub shows ten notes at most, so it all goes in one.
echo "::notice title=On Android::$("$adb" logcat -d -s LudusTest:I | sed -n 's/.*LudusTest: //p' | sed ":a;N;\$!ba;s/\n/%0A/g")"
if [ "$result" != 0 ]; then
  echo "::error title=Build::$(grep -A8 "went wrong" gradle.log | tr '\n' ' ' | cut -c1-900)"
  "$adb" logcat -d -s AndroidRuntime:E | tail -25 | sed 's/^/::error title=Crash::/'
fi
[ "$result" = 0 ] || exit "$result"

# The finished app has had everything taken out that looks unused, so see that it can still go online.
say() { echo "::notice title=The finished app::$1"; }
LUDUS_EMULATOR=1 LUDUS_BUILD=$(sed -n 's/^\[\([0-9]*\)\]$/\1/p' app/src/main/assets/news.txt | head -1) ./gradlew --console=plain -q :app:assembleRelease || stop "The release didn't build."
"$adb" uninstall app.ludus > /dev/null 2>&1
"$adb" install app/build/outputs/apk/release/app-release.apk > install.log 2>&1 || stop "It didn't install." install.log
"$adb" logcat -c
"$adb" shell am start -W -n app.ludus/.MainActivity > /dev/null
# Taps whatever has these words on it.
tap() {
  for _ in $(seq 1 15); do
    "$adb" shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
    at=$("$adb" shell cat /sdcard/ui.xml | tr '>' '\n' | grep -m1 "text=\"$1\"" | sed -n 's/.*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1 \2 \3 \4/p')
    if [ -n "$at" ]; then set -- $at; "$adb" shell input tap $((($1 + $3) / 2)) $((($2 + $4) / 2)); return 0; fi
    sleep 2
  done
  return 1
}
tap "Friends" || stop "There's no Friends button."
tap "Go online" || stop "There's no way to go online."
for n in $(seq 1 90); do
  sleep 2
  "$adb" shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
  if "$adb" shell cat /sdcard/ui.xml | grep -q "can see you"; then say "online after about $((n * 2)) seconds"; exit 0; fi
done
"$adb" logcat -d | grep -iE "ludus|tor|AndroidRuntime" | tail -40
stop "It never got online."
