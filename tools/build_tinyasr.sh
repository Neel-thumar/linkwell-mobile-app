#!/bin/sh
# Builds TinyASR (Telegram, Apache-2.0) and its bridge (app/src/main/cpp/tinyasr_jni.c) into app/libs/jni/, which git ignores.
# Needs cargo with the targets aarch64-linux-android and x86_64-linux-android, and NDK=<folder of the Android NDK>.
# Without this step the app builds too; voice mode then only listens with the phone's own recognition.
set -eu
COMMIT=c2e03f26442ab2e4b9e14c3919a85eede2f86d84
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
WORK="${TINYASR_WORK:-$HOME/.cache/linkwell-tinyasr}"
BIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
[ -x "$BIN/clang" ] || { echo "set NDK to the Android NDK folder" >&2; exit 1; }
if [ ! -d "$WORK/.git" ]; then git clone -q --depth 1 --filter=blob:none --no-checkout https://github.com/dkaraush/tinyasr.git "$WORK"; fi
cd "$WORK"
git cat-file -e "$COMMIT^{commit}" 2>/dev/null || git fetch -q --depth 1 --filter=blob:none origin "$COMMIT"
# The code only: the models are about 1.3 GB.
git sparse-checkout set --no-cone /src/ /include/ /Cargo.toml /LICENSE /README.md
git checkout -q -f "$COMMIT"
# While it waits for speech, TinyASR drops all but the newest piece, and the soft start of the first word with it: keep 0.48 s.
sed -i 's/^\( *\)self\.open0 = n;$/\1self.open0 = self.open0.max(n.saturating_sub(12));/' src/file.rs
[ "$(grep -c 'saturating_sub(12)' src/file.rs)" = 1 ] || { echo "src/file.rs changed: look at the fix for lost first words" >&2; exit 1; }
for T in aarch64:arm64-v8a x86_64:x86_64; do
  A="${T%%:*}"; OUT="$ROOT/app/libs/jni/${T##*:}"
  cargo rustc -q --release --features c-api --target "$A-linux-android" --crate-type staticlib
  mkdir -p "$OUT"
  "$BIN/$A-linux-android26-clang" -shared -O2 -Wall -Wextra -Wno-unused-parameter -fvisibility=hidden -Iinclude -o "$OUT/libtinyasr_jni.so" \
    "$ROOT/app/src/main/cpp/tinyasr_jni.c" "target/$A-linux-android/release/libtinyasr.a" \
    -lm -Wl,--no-undefined,--gc-sections,--exclude-libs,ALL,-z,max-page-size=16384 -s
  ls -l "$OUT/libtinyasr_jni.so"
done
