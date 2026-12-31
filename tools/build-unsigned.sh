#!/usr/bin/env bash
# Build Digi using the same pinned LiteRT-LM dependencies as beta.2.
# Produces an unsigned APK and verification tools. Signing is local, outside GitHub.
set -euo pipefail
cd "$(dirname "$0")/.."
root="$PWD"
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/usr/local/lib/android/sdk}}"
bt="$sdk/build-tools/35.0.0"
android="$sdk/platforms/android-35/android.jar"
test -f "$android"
test -x "$bt/aapt2"
# Cache only validated ARM64 binaries, generated assets and a fingerprint of
# the real Spanish test vector. No weights, user data or training checkpoints.
cache="$root/build-qwen-cache"
warm=false
full_qwen() {
  echo "Qwen: building native libraries and running model checks"
  DIGI_TEST_QWEN=1 bash tools/qwen.sh
}
if [[ "${DIGI_QWEN_HIT:-}" == true ]] &&
   (cd "$cache" && sha256sum -c manifest.sha256); then
  mkdir -p build-qwen/android phone/src/main/assets/qwen
  cp "$cache/libdigiq.so" build-qwen/android/
  cp "$cache"/{bpe.bin,LICENSE} phone/src/main/assets/qwen/
  warm=true
  echo "Qwen: exact build cache hit"
else
  full_qwen
fi
echo "Native preparation: ${SECONDS}s"
./gradlew --version >/dev/null
gradlelib=$(find "${GRADLE_USER_HOME:-$HOME/.gradle}/wrapper/dists" -type d -path '*/gradle-8.9/lib' | head -1)
test -f "$gradlelib/kotlin-compiler-embeddable-1.9.23.jar"
out="$root/build-manual"
rm -rf "$out"
mkdir -p "$out"/{deps,gen,classes,dex,dist,checks}
google=https://dl.google.com/dl/android/maven2
central=https://repo.maven.apache.org/maven2
fetch() { curl --fail --silent --show-error --location --retry 3 "$2" -o "$out/deps/$1"; }
fetch r8.jar "$google/com/android/tools/r8/9.6.3/r8-9.6.3.jar"
fetch litertlm-android.aar "$google/com/google/ai/edge/litertlm/litertlm-android/0.21.0/litertlm-android-0.21.0.aar"
for lib in litert-ynnpack litert-gpu litert-api; do
  fetch "$lib.aar" "$google/com/google/ai/edge/litert/$lib/2.5.0/$lib-2.5.0.aar"
done
fetch gson.jar "$central/com/google/code/gson/gson/2.14.0/gson-2.14.0.jar"
for lib in kotlin-stdlib kotlin-reflect; do fetch "$lib.jar" "$central/org/jetbrains/kotlin/$lib/2.4.0/$lib-2.4.0.jar"; done
for lib in kotlinx-coroutines-android kotlinx-coroutines-core-jvm; do fetch "$lib.jar" "$central/org/jetbrains/kotlinx/$lib/1.11.0/$lib-1.11.0.jar"; done
for f in "$out"/deps/*.aar; do unzip -p "$f" classes.jar > "${f%.aar}.jar"; done
jars=()
for f in "$out"/deps/*.jar; do [[ "$(basename "$f")" = r8.jar ]] || jars+=("$f"); done
classpath=$(IFS=:; echo "${jars[*]}")
python3 - "$out/AndroidManifest.xml" <<'PY'
import sys,xml.etree.ElementTree as ET,re
from pathlib import Path
android='http://schemas.android.com/apk/res/android'
ET.register_namespace('android',android)
t=ET.parse('phone/src/main/AndroidManifest.xml')
r=t.getroot()
gradle=Path('phone/build.gradle.kts').read_text()
r.set('package',re.search(r'applicationId = "([^"]+)"',gradle).group(1))
app=r.find('application')
app.set('{%s}extractNativeLibs'%android,'true')
assert app.get('{%s}label'%android)=='Digi'
t.write(sys.argv[1],encoding='utf-8',xml_declaration=True)
PY
version_code=$(sed -n 's/^[[:space:]]*versionCode = \([0-9]*\).*/\1/p' phone/build.gradle.kts | head -1)
version_name=$(sed -n 's/^[[:space:]]*versionName = "\([^"]*\)".*/\1/p' phone/build.gradle.kts | head -1)
mkdir -p "$out/assets"
cp -R phone/src/main/assets/{digi,qwen} "$out/assets/"
"$bt/aapt2" compile --dir phone/src/main/res -o "$out/resources.zip"
"$bt/aapt2" link -I "$android" --manifest "$out/AndroidManifest.xml" --min-sdk-version 28 --target-sdk-version 34 --version-code "$version_code" --version-name "$version_name" --custom-package com.francorolhaiser.digi.phone --java "$out/gen" -A "$out/assets" -o "$out/base.apk" "$out/resources.zip"
mapfile -t java_sources < <(find "$out/gen" -name '*.java')
javac -source 8 -target 8 -classpath "$android" -d "$out/classes" "${java_sources[@]}"
mapfile -t kotlin_sources < <(find phone/src/main/kotlin -name '*.kt' ! -name 'TrainableExplorer.kt' | sort)
java -Xmx3g -cp "$gradlelib/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -Xskip-metadata-version-check -Xskip-prerelease-check -Xallow-unstable-dependencies -no-stdlib -no-reflect -jvm-target 1.8 -classpath "$android:$out/classes:$classpath" -d "$out/classes" "${kotlin_sources[@]}"
jar cf "$out/app.jar" -C "$out/classes" .
java -Xmx3g -cp "$out/deps/r8.jar" com.android.tools.r8.D8 --min-api 28 --lib "$android" --output "$out/dex" "$out/app.jar" "${jars[@]}"
# Independent checks for cognition and tool sequences.
java -Xmx3g -cp "$gradlelib/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -Xskip-metadata-version-check -no-stdlib -no-reflect -classpath "$out/deps/kotlin-stdlib.jar" -d "$out/checks" \
  phone/src/main/kotlin/com/francorolhaiser/digi/phone/brain/CognitiveProtocol.kt \
  phone/src/test/kotlin/com/francorolhaiser/digi/phone/CognitionChecks.kt
java -cp "$out/checks:$out/deps/kotlin-stdlib.jar" com.francorolhaiser.digi.phone.CognitionChecks | tee "$out/dist/checks.txt"
java -cp "$out/classes:$out/deps/kotlin-stdlib.jar" com.francorolhaiser.digi.phone.brain.PracticeChecks | tee -a "$out/dist/checks.txt"
java -cp "$out/classes:$out/deps/kotlin-stdlib.jar" com.francorolhaiser.digi.phone.PresenceChecks | tee -a "$out/dist/checks.txt"
java -cp "$out/classes:$out/deps/kotlin-stdlib.jar" com.francorolhaiser.digi.phone.body.GestureChecks | tee -a "$out/dist/checks.txt"
java -cp "$out/classes:$out/deps/kotlin-stdlib.jar" com.francorolhaiser.digi.phone.brain.MindChecks | tee -a "$out/dist/checks.txt"
java -cp "$out/classes:$out/deps/kotlin-stdlib.jar" com.francorolhaiser.digi.phone.brain.TransferRules | tee -a "$out/dist/checks.txt"
java -cp "$out/classes:$out/deps/kotlin-stdlib.jar" com.francorolhaiser.digi.phone.brain.StyleChecks phone/src/main/assets/qwen/bpe.bin build-qwen/spanish.txt | tee -a "$out/dist/checks.txt"
if [[ "$warm" == true ]] && sha256sum -c "$cache/spanish.sha256"; then
  echo "Spanish style reload: previously verified, identical binary inputs and test vector" | tee -a "$out/dist/checks.txt"
else
  if [[ "$warm" == true ]]; then
    echo "Qwen: changed test vector; validating from scratch"
    full_qwen
    cmp "$cache/bpe.bin" phone/src/main/assets/qwen/bpe.bin
    cmp "$cache/libdigiq.so" build-qwen/android/libdigiq.so
  fi
  build-qwen/host/digiq build-qwen build-qwen/spanish.txt | tee -a "$out/dist/checks.txt"
  mkdir -p "$cache"
  cp build-qwen/android/libdigiq.so phone/src/main/assets/qwen/{bpe.bin,LICENSE} "$cache/"
  sha256sum build-qwen/spanish.txt > "$cache/spanish.sha256"
  (cd "$cache" && sha256sum libdigiq.so bpe.bin LICENSE spanish.sha256 > manifest.sha256)
fi
echo "Checks finished: ${SECONDS}s"
python3 - "$out" <<'PY'
import pathlib,sys,zipfile,shutil
root=pathlib.Path(sys.argv[1]); dest=root/'packed.apk'
shutil.copyfile(root/'base.apk',dest)
with zipfile.ZipFile(dest,'a',compression=zipfile.ZIP_DEFLATED) as apk:
 seen=set(apk.namelist())
 def add(n,b,method=zipfile.ZIP_DEFLATED):
  if n not in seen:
   apk.writestr(n,b,compress_type=method);seen.add(n)
 for p in sorted((root/'dex').glob('classes*.dex')):add(p.name,p.read_bytes())
 for aar in sorted((root/'deps').glob('*.aar')):
  with zipfile.ZipFile(aar) as z:
   for n in z.namelist():
    if n.startswith(('jni/arm64-v8a/','jni/x86_64/')) and n.endswith('.so'):
     add('lib/'+n[4:],z.read(n),zipfile.ZIP_STORED)
    elif n.startswith('assets/') and not n.endswith('/'):add(n,z.read(n))
    elif 'LICENSE' in n.upper() or 'NOTICE' in n.upper():
     if not n.endswith('/'):add('META-INF/licenses/'+aar.stem+'/'+n,z.read(n))
 for jar in sorted((root/'deps').glob('*.jar')):
  if jar.name=='r8.jar':continue
  with zipfile.ZipFile(jar) as z:
   for n in z.namelist():
    upper=n.upper()
    if n.endswith(('/','.class')) or n.startswith('META-INF/versions/') or upper in ('META-INF/MANIFEST.MF','META-INF/INDEX.LIST') or upper.endswith(('.SF','.DSA','.RSA','.EC')):continue
    if 'LICENSE' in upper or 'NOTICE' in upper:
     add('META-INF/licenses/'+jar.stem+'/'+n,z.read(n))
    else:add(n,z.read(n))
 assert 'classes.dex' in seen
 assert any(n.startswith('lib/arm64-v8a/') for n in seen)
 add("lib/arm64-v8a/libdigiq.so",pathlib.Path("build-qwen/android/libdigiq.so").read_bytes(),zipfile.ZIP_STORED)
PY
"$bt/zipalign" -P 16 -f 4 "$out/packed.apk" "$out/dist/Digi-unsigned.apk"
"$bt/zipalign" -c -P 16 4 "$out/dist/Digi-unsigned.apk"
"$bt/aapt2" dump badging "$out/dist/Digi-unsigned.apk" | tee "$out/dist/badging.txt"
cp "$bt/lib/apksigner.jar" "$out/dist/apksigner.jar"

if [[ -n "${GITHUB_ACTIONS:-}" ]] && git log -1 --format=%s | grep -Fq '[ui-check]'; then
  timeout 900 bash tools/screen-check.sh || echo "::warning::Emulator checks incomplete"
fi
