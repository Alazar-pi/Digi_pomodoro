#!/bin/bash
# Optional isolated Android emulator. Uses only an ephemeral test key and empty data.
set -eu
out="$PWD/build-manual/dist"
sdk="${ANDROID_HOME:?}"
export PATH="$sdk/platform-tools:$sdk/emulator:$sdk/cmdline-tools/latest/bin:$PATH"
sdkmanager --list >"$RUNNER_TEMP/images.txt"
# Free intermediate compiler products only once the distributable exists.
test -s "$out/Digi-unsigned.apk"
rm -rf -- build-qwen build-manual/{deps,classes,assets,dex,checks,packed.apk,base.apk}
installed=false
for spec in "28;default" "29;default" "30;default" "31;default" "34;default"; do
  image="system-images;android-$spec;x86_64"
  grep -Fq "$image" "$RUNNER_TEMP/images.txt" || continue
  echo "Test image $image"
  if sdkmanager --install emulator "$image" >"$RUNNER_TEMP/sdk-install.log" 2>&1 && test -s "$sdk/system-images/android-${spec%;*}/default/x86_64/system.img"; then
    installed=true
    break
  fi
  tr '\r' '\n' <"$RUNNER_TEMP/sdk-install.log" | tail -10
done
$installed || exit 1
df -h "$PWD"
export ANDROID_AVD_HOME="$RUNNER_TEMP/avds"
mkdir -p "$ANDROID_AVD_HOME"
avd="$ANDROID_AVD_HOME/digi_check.avd"
echo no | avdmanager create avd -n digi_check -p "$avd" -k "$image" -d pixel_4 --force
test -f "$avd/config.ini"
printf 'avd.ini.encoding=UTF-8\npath=%s\ntarget=android-%s\n' "$avd" "${spec%%;*}" >"$ANDROID_AVD_HOME/digi_check.ini"
sed -i 's/^disk.dataPartition.size.*/disk.dataPartition.size=2048M/;s/^hw.lcd.width.*/hw.lcd.width=540/;s/^hw.lcd.height.*/hw.lcd.height=1080/;s/^hw.lcd.density.*/hw.lcd.density=240/' "$avd/config.ini"
emulator -list-avds
keytool -genkeypair -keystore "$RUNNER_TEMP/check.p12" -alias check -storepass android -keypass android -keyalg RSA -dname CN=Temporary -validity 3
"$sdk/build-tools/35.0.0/apksigner" sign --ks "$RUNNER_TEMP/check.p12" --ks-pass pass:android --out "$RUNNER_TEMP/test.apk" "$out/Digi-unsigned.apk"
acceleration=auto
mkdir -p "$HOME/.android"
adb start-server
if [[ ! -w /dev/kvm ]]; then acceleration=off;export ANDROID_I_WANT_MY_TCG=yes;fi
"$sdk/emulator/emulator" -avd digi_check -accel "$acceleration" -partition-size 2048 -feature -Vulkan -no-metrics -no-window -no-audio -no-snapshot -gpu swiftshader_indirect -no-boot-anim -memory 2304 -cores 2 >"$RUNNER_TEMP/emulator.log" 2>&1 &
pid=$!
trap 'tail -35 "$RUNNER_TEMP/emulator.log"; timeout 4 adb logcat -d -b crash | tail -45; kill "$pid" || true' EXIT
for i in $(seq 1 210); do
 kill -0 "$pid" || exit 2
 if [[ "$(timeout 6 adb shell getprop sys.boot_completed 2>/dev/null|tr -d '\r')" == 1 ]]; then break;fi
 sleep 2
done
timeout 5 adb shell getprop sys.boot_completed | grep 1
adb shell wm size 540x1080
adb shell wm density 240
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb shell input keyevent 82
adb shell settings put system screen_off_timeout 1800000

adb push "$RUNNER_TEMP/test.apk" /data/local/tmp/Digi.apk
for i in 1 2; do
  if adb shell pm install -t -r /data/local/tmp/Digi.apk | grep -q Success; then break;fi
  sleep 12
done
pkg=com.francorolhaiser.digipomodoro.v06betapreview
if [[ $(adb shell getprop ro.build.version.sdk | tr -d "\r") -ge 33 ]]; then adb shell pm grant "$pkg" android.permission.POST_NOTIFICATIONS; fi
adb shell appops set "$pkg" SYSTEM_ALERT_WINDOW allow
adb shell am start -W -n "$pkg/com.francorolhaiser.digi.phone.PhoneActivity"
snap(){
 sleep 5
 adb exec-out screencap -p >"$out/$1.png"
 adb shell uiautomator dump /sdcard/view.xml >/dev/null || (sleep 3; adb shell uiautomator dump /sdcard/view.xml)
 adb exec-out cat /sdcard/view.xml >"$RUNNER_TEMP/view.xml"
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
if tap Dormir; then
  snap descanso
  tap Despertar || true
  snap despierto
fi
tap Chat
snap chat
tap Mente
snap mente
tap "Laboratorio cognitivo"
snap laboratorio
tap Sistema
snap ajustes
tap 'Activar Digi'
snap flotante
# Temporary instrumentation package only. It shares the disposable emulator key.
bt="$sdk/build-tools/35.0.0"
android="$sdk/platforms/android-35/android.jar"
probe="$RUNNER_TEMP/probe"
mkdir -p "$probe/classes" "$probe/dex"
cat >"$probe/AndroidManifest.xml" <<'XML'
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="digi.test">
  <uses-sdk android:minSdkVersion="28" android:targetSdkVersion="34"/>
  <application android:label="Digi gesture test"/>
  <instrumentation android:name="digi.test.GestureProbe" android:targetPackage="com.francorolhaiser.digipomodoro.v06betapreview"/>
</manifest>
XML
javac -source 8 -target 8 -classpath "$android" -d "$probe/classes" tools/GestureProbe.java
"$bt/d8" --lib "$android" --min-api 28 --output "$probe/dex" "$probe/classes/digi/test/GestureProbe.class"
"$bt/aapt2" link -I "$android" --manifest "$probe/AndroidManifest.xml" -o "$probe/base.apk"
(cd "$probe/dex"; zip -q "$probe/base.apk" classes.dex)
"$bt/apksigner" sign --ks "$RUNNER_TEMP/check.p12" --ks-pass pass:android --out "$probe/test.apk" "$probe/base.apk"
adb install --no-streaming -t "$probe/test.apk"
adb shell am instrument -w digi.test/digi.test.GestureProbe | tee "$out/agent.txt"
for name in double-tap shaken refuge greeting held larger; do
  adb pull "/sdcard/Android/data/$pkg/files/$name.png" "$out/$name.png"
done
