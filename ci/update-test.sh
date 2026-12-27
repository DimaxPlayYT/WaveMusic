#!/usr/bin/env bash
set -euo pipefail
mkdir -p smoke
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH"
if [[ ! -w /dev/kvm ]]; then
  sudo chgrp "$(id -gn)" /dev/kvm
  sudo chmod g+rw /dev/kvm
fi
img='system-images;android-34;google_apis;x86_64'
sdkmanager --install 'emulator' "$img" > "$RUNNER_TEMP/sdk.log"
echo no | avdmanager create avd -f -n wave_test -k "$img" --device pixel_5
emulator -avd wave_test -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect -memory 2048 -cores 2 > "$RUNNER_TEMP/emu.log" 2>&1 &
cleanup() {
  if [[ $? != 0 ]]; then
    tail -60 "$RUNNER_TEMP/emu.log"
    timeout 12 adb logcat -b crash -d | tail -100 || true
  fi
  timeout 10 adb emu kill || true
}
trap cleanup EXIT
GITHUB_RUN_NUMBER=1 gradle :app:assembleDebug --max-workers=2
timeout 230 bash -c 'adb wait-for-device; until [[ "$(adb shell getprop sys.boot_completed | tr -d "\r")" == "1" ]]; do sleep 2; done'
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
