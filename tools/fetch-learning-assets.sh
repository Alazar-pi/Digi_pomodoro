#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
dir=phone/src/main/assets/learning
mkdir -p "$dir"
fetch() {
  local name="$1" sha="$2" url="$3"
  if [[ -f "$dir/$name" ]] && printf '%s  %s\n' "$sha" "$dir/$name" | sha256sum --check --status; then
    return
  fi
  curl --fail --location --retry 3 --output "$dir/$name.part" "$url"
  printf '%s  %s\n' "$sha" "$dir/$name.part" | sha256sum --check
  mv "$dir/$name.part" "$dir/$name"
}
fetch stories15M.bin cd590644d963867a2b6e5a1107f51fad663c41d79c149fbecbbb1f95fa81f49a https://huggingface.co/karpathy/tinyllamas/resolve/main/stories15M.bin
fetch tokenizer.bin 50a52ef822ee9e83de5ce9d0be0a025a773d019437f58b5ff9dcafb063ece361 https://raw.githubusercontent.com/karpathy/llama2.c/master/tokenizer.bin
