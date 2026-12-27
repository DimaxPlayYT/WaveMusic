#!/usr/bin/env bash
set -euo pipefail
mkdir -p smoke
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH"
if [[ ! -w /dev/kvm ]]; then
  sudo chgrp "$(id -gn)" /dev/kvm
  sudo chmod g+rw /dev/kvm
fi
export ANDROID_USER_HOME="$HOME/.android"
export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
mkdir -p "$ANDROID_AVD_HOME"
img='system-images;android-34;google_apis;x86_64'
sdkmanager --install 'emulator' "$img" > "$RUNNER_TEMP/sdk.log"
avd="$ANDROID_AVD_HOME/wave_test.avd"
echo no | avdmanager create avd -f -n wave_test -p "$avd" -k "$img" --device pixel_5
test -f "$avd/config.ini"
if [[ ! -f "$ANDROID_AVD_HOME/wave_test.ini" ]]; then
  printf 'avd.ini.encoding=UTF-8\npath=%s\ntarget=android-34\n' "$avd" > "$ANDROID_AVD_HOME/wave_test.ini"
fi
emulator -list-avds | grep -x wave_test
emulator -avd wave_test -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader -no-metrics -memory 2048 -cores 2 > "$RUNNER_TEMP/emu.log" 2>&1 &
emu_pid=$!
cleanup() {
  if [[ $? != 0 ]]; then
    tail -60 "$RUNNER_TEMP/emu.log"
    timeout 12 adb logcat -b crash -d | tail -100 || true
  fi
  timeout 10 adb emu kill || true
}
trap cleanup EXIT
sleep 6
kill -0 "$emu_pid"
GITHUB_RUN_NUMBER=1 gradle :app:assembleDebug --max-workers=2
kill -0 "$emu_pid"
timeout 150 bash -c 'adb wait-for-device; until [[ "$(adb shell getprop sys.boot_completed | tr -d "\r")" == "1" ]]; do sleep 2; done'
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb shell settings put global animator_duration_scale 0
apk=app/build/outputs/apk/debug/app-debug.apk
pkg=com.wavemusic.preview
launch() {
  adb shell am start -W -n "$pkg/com.wavemusic.MainActivity"
  sleep 6
  adb shell pidof "$pkg"
  adb shell dumpsys activity activities | grep -E '(ResumedActivity|topResumedActivity|mResumedActivity).*com.wavemusic.preview' || {
    adb shell dumpsys window | grep -E 'mCurrentFocus.*com.wavemusic.preview'
  }
  adb exec-out screencap -p > "smoke/$1.png"
}
adb install -g "$apk"
launch before
adb shell run-as "$pkg" mkdir -p files
adb shell run-as "$pkg" touch files/update-marker
adb shell am force-stop "$pkg"
GITHUB_RUN_NUMBER=2 gradle :app:assembleDebug --max-workers=2
adb install -r -g "$apk"
adb shell run-as "$pkg" ls files/update-marker
adb shell dumpsys package "$pkg" | grep 'versionCode=8002 '
launch after
echo 'Update verified: application data preserved, app running.'
