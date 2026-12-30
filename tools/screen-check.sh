#!/bin/bash
# Optional isolated Android emulator. Uses only an ephemeral test key and empty data.
set -eu
out="$PWD/build-manual/dist"
sdk="${ANDROID_HOME:?}"
export PATH="$sdk/platform-tools:$sdk/emulator:$sdk/cmdline-tools/latest/bin:$PATH"
image='system-images;android-34;google_apis;x86_64'
df -h "$PWD"
sdkmanager --install emulator "$image" >/dev/null
# Free the native test weights and intermediates after all non-UI tests.
rm -f "$PWD/build-qwen/model.safetensors"
df -h "$PWD"
echo no | avdmanager create avd -n digi_check -k "$image" -d pixel_4 --force >/dev/null
sed -i "s/^disk.dataPartition.size.*/disk.dataPartition.size=2048M/" "$HOME/.android/avd/digi_check.avd/config.ini" || true
keytool -genkeypair -keystore "$RUNNER_TEMP/check.p12" -alias check -storepass android -keypass android -keyalg RSA -dname CN=Temporary -validity 3
"$sdk/build-tools/35.0.0/apksigner" sign --ks "$RUNNER_TEMP/check.p12" --ks-pass pass:android --out "$RUNNER_TEMP/test.apk" "$out/Digi-unsigned.apk"
# Use the KVM group only for this emulator on a hosted disposable runner.
launch=()
acceleration=auto
ls -l /dev/kvm || true
if [[ "${RUNNER_ENVIRONMENT:-}" == github-hosted && -c /dev/kvm && ! -w /dev/kvm ]] && getent group kvm >/dev/null && sudo -n -u "$(id -un)" -g kvm test -w /dev/kvm; then
 launch=(sudo -n -u "$(id -un)" -g kvm env "ANDROID_HOME=$sdk" "HOME=$HOME")
fi
if [[ ! -w /dev/kvm && ${#launch[@]} == 0 ]]; then acceleration=off;fi
"${launch[@]}" "$sdk/emulator/emulator" -avd digi_check -accel "$acceleration" -partition-size 2048 -no-window -no-audio -no-snapshot -gpu swiftshader_indirect -no-boot-anim -memory 2304 -cores 2 >"$RUNNER_TEMP/emulator.log" 2>&1 &
pid=$!
trap 'tail -35 "$RUNNER_TEMP/emulator.log"; timeout 4 adb logcat -d -b crash | tail -45; kill "$pid" || true' EXIT
for i in $(seq 1 105); do
 kill -0 "$pid" || exit 2
 if [[ "$(timeout 6 adb shell getprop sys.boot_completed 2>/dev/null|tr -d '\r')" == 1 ]]; then break;fi
 sleep 2
done
timeout 5 adb shell getprop sys.boot_completed | grep 1
adb shell wm size 720x1440
adb shell wm density 320
adb shell input keyevent 82
adb install -t "$RUNNER_TEMP/test.apk"
pkg=com.francorolhaiser.digipomodoro.v06betapreview
adb shell pm grant "$pkg" android.permission.POST_NOTIFICATIONS
adb shell appops set "$pkg" SYSTEM_ALERT_WINDOW allow
adb shell am start -W -n "$pkg/com.francorolhaiser.digi.phone.PhoneActivity"
snap(){
 sleep 2
 adb shell uiautomator dump /sdcard/view.xml >/dev/null
 adb exec-out cat /sdcard/view.xml >"$RUNNER_TEMP/view.xml"
 adb exec-out screencap -p >"$out/$1.png"
 grep -q "$pkg" "$RUNNER_TEMP/view.xml"
 echo "Screen $1 OK"
}
tap(){
 python3 - "$RUNNER_TEMP/view.xml" "$1" "${2:-1}" <<'PY'
import sys,re,subprocess,xml.etree.ElementTree as ET
for n in ET.parse(sys.argv[1]).iter('node'):
 if n.get('text','').endswith(sys.argv[2]) or sys.argv[2] in n.get('content-desc',''):
  a,b,c,d=map(int,re.findall(r'\d+',n.get('bounds')))
  subprocess.run(['adb','shell','; '.join(['input tap %d %d'%((a+c)//2,(b+d)//2)]*int(sys.argv[3]))],check=True)
  break
else: raise SystemExit("Missing "+sys.argv[2])
PY
}
snap inicio
tap Chat
snap chat
tap Mente
snap mente
tap Ajustes
snap ajustes
tap 'Activar Digi'
snap flotante
tap 'Activa para conversar' 2 || adb shell 'input tap 554 1060; input tap 554 1060'
sleep 1; adb exec-out screencap -p >"$out/vineta.png"
adb shell uiautomator dump /sdcard/view.xml >/dev/null
adb exec-out cat /sdcard/view.xml >"$RUNNER_TEMP/view.xml"
grep -q 'Micrófono' "$RUNNER_TEMP/view.xml"
