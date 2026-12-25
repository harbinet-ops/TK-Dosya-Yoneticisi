#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
dest="app/src/main/assets/models"
mkdir -p "$dest"
fetch() {
  local name="$1" url="$2" hash="$3" target="$dest/$1" temp
  if [[ -f "$target" ]] && printf '%s  %s\n' "$hash" "$target" | sha256sum --check --status; then
    echo "Verified cached model: $name"
    return
  fi
  temp="$(mktemp "$dest/.download.XXXXXXXX")"
  if ! curl --fail --silent --show-error --location --retry 3 --connect-timeout 20 --max-time 240 --proto '=https' "$url" -o "$temp"; then
    rm -f "$temp"; return 1
  fi
  if ! printf '%s  %s\n' "$hash" "$temp" | sha256sum --check --status; then
    rm -f "$temp"; echo "Model checksum mismatch: $name" >&2; return 1
  fi
  mv -f "$temp" "$target"
  echo "Verified model: $name"
}
fetch migan_pipeline_v2.onnx 'https://huggingface.co/andraniksargsyan/migan/resolve/406830d0fa60666da0071c342ad2fbc8f30c5c64/migan_pipeline_v2.onnx' '6f1f3530a1a2324b19752018ce756088b07973cda8d7d890034ace5c8a48c40b'
fetch magic_touch.tflite 'https://storage.googleapis.com/mediapipe-models/interactive_segmenter/magic_touch/float32/1/magic_touch.tflite' 'e24338a717c1b7ad8d159666677ef400babb7f33b8ad60c4d96db4ecf694cd25'
