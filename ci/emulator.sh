#!/usr/bin/env bash
set -euo pipefail
export PATH="$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
image='system-images;android-35;google_apis;x86_64'
sudo chown "$USER" /dev/kvm
sdkmanager --install emulator platform-tools "$image" > sdk-setup.log
echo no | avdmanager create avd --name mediacore --package "$image" --device pixel_6 --force
emulator @mediacore -no-snapshot -no-window -no-audio -gpu swiftshader_indirect -no-boot-anim -cores 2 -memory 2560 > emulator.log 2>&1 &
pid=$!
trap 'adb logcat -d -b crash | tail -100 || true; tail -20 emulator.log; kill "$pid" || true' EXIT
timeout 240 adb wait-for-device
for i in $(seq 1 120);do
  if [[ "$(adb shell getprop sys.boot_completed | tr -d '\r')" == 1 ]];then break;fi
  sleep 2
done
adb shell input keyevent 82
adb shell settings put global window_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb shell settings put global transition_animation_scale 0
adb install -r build/outputs/apk/debug/*.apk
python3 ci/device.py
