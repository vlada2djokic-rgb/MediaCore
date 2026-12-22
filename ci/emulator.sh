#!/usr/bin/env bash
set -euo pipefail
export PATH="$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
image='system-images;android-35;google_apis;x86_64'
sudo chown "$USER" /dev/kvm
sdkmanager --install emulator platform-tools "$image" > sdk-setup.log
export ANDROID_AVD_HOME="$HOME/.android/avd"
mkdir -p "$ANDROID_AVD_HOME"
echo no | avdmanager create avd --name mediacore --package "$image" --device pixel_6 --force --path "$ANDROID_AVD_HOME/mediacore.avd"
test -f "$ANDROID_AVD_HOME/mediacore.avd/config.ini"
printf "avd.ini.encoding=UTF-8\npath=%s\ntarget=android-35\n" "$ANDROID_AVD_HOME/mediacore.avd" > "$ANDROID_AVD_HOME/mediacore.ini"
emulator -list-avds | grep mediacore
adb start-server
emulator @mediacore -no-snapshot -no-window -no-audio -gpu swiftshader -no-boot-anim -cores 2 -memory 2560 > emulator.log 2>&1 &
pid=$!
trap 'tail -40 emulator.log; timeout 6 adb logcat -d -b crash | tail -80 || true; kill "$pid" || true' EXIT
sleep 6
tail -20 emulator.log
kill -0 "$pid"
timeout 120 adb wait-for-device
for i in $(seq 1 120);do
  if [[ "$(timeout 5 adb shell getprop sys.boot_completed | tr -d '\r')" == 1 ]];then echo Booted; break;fi
  sleep 2
done
kill -0 "$pid"
timeout 15 adb shell input keyevent 82
adb shell settings put global window_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb shell settings put global transition_animation_scale 0
timeout 90 adb install -r build/outputs/apk/debug/*.apk
python3 ci/device.py
