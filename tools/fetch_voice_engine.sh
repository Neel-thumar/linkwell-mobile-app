#!/bin/sh
# Downloads the offline voice engine (sherpa-onnx, Apache-2.0) into app/libs/, which git ignores. Run once before the first build.
# curl instead of a Gradle repository: Java cannot reach GitHub's download server on the owner's network (_CONTEXT.md, Lessons).
set -eu
V=1.13.8
SHA=b22c3fc1b6a45666d28892bb2f7694beeb77a8362d7ebd77c1a5431ec9435471
F="$(cd "$(dirname "$0")/.." && pwd)/app/libs/sherpa-onnx-$V.aar"
check() { echo "$SHA  $1" | sha256sum -c - >/dev/null 2>&1; }
if [ -f "$F" ] && check "$F"; then echo "voice engine is there"; exit 0; fi
mkdir -p "$(dirname "$F")"
curl -4 -fsSL --retry 3 -o "$F.part" "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$V/sherpa-onnx-static-link-onnxruntime-$V.aar"
check "$F.part" || { rm -f "$F.part"; echo "wrong checksum" >&2; exit 1; }
mv "$F.part" "$F"
echo "voice engine $V downloaded"
