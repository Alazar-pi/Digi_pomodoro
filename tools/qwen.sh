#!/bin/bash
set -euo pipefail
sdk="${ANDROID_HOME:-/usr/local/lib/android/sdk}"
ndk=$(find "$sdk/ndk" -mindepth 1 -maxdepth 1 -type d|sort -V|tail -1)
dir="$PWD/build-qwen"
mkdir -p "$dir"
git init -q "$dir/mft"
git -C "$dir/mft" fetch -q --depth 1 https://github.com/Edge-Intelligence-Lab/MobileFineTuner.git 8a1c8453eb2fff183a9edb9b6f537eefd2007866
git -C "$dir/mft" checkout -q FETCH_HEAD
cmake -S native -B "$dir/android" -G Ninja -DMFT="$dir/mft" -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-28 -DANDROID_STL=c++_static -DCMAKE_BUILD_TYPE=Release
cmake --build "$dir/android" --target digiq -j 4
mkdir -p phone/src/main/assets/qwen
cp "$dir/mft/LICENSE" phone/src/main/assets/qwen/LICENSE
curl -fsSL --retry 3 https://huggingface.co/Qwen/Qwen3-0.6B/resolve/main/tokenizer.json -o "$dir/tokenizer.json"
python3 tools/vocab.py "$dir/tokenizer.json"
if [[ "${DIGI_TEST_QWEN:-0}" == "1" ]]; then
 cmake -S native -B "$dir/host" -G Ninja -DMFT="$dir/mft" -DCMAKE_BUILD_TYPE=Release
 cmake --build "$dir/host" --target digiq -j 4
 cp phone/src/main/assets/qwen/config.json "$dir/"
 curl -fsSL --retry 2 https://huggingface.co/Qwen/Qwen3-0.6B/resolve/main/model.safetensors -o "$dir/model.safetensors"
 echo "f47f71177f32bcd101b7573ec9171e6a57f4f4d31148d38e382306f42996874b  $dir/model.safetensors" | sha256sum -c -
 "$dir/host/digiq" "$dir"
fi
