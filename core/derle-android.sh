#!/usr/bin/env bash
# Rust çekirdeğini Android için derler ve Kotlin bağlantılarını üretir.
# Kullanım: core/derle-android.sh <jniLibs klasörü> <kotlin kaynak klasörü>
# Gerekenler: rustup hedefleri (aarch64-linux-android armv7-linux-androideabi x86_64-linux-android),
# cargo-ndk, ANDROID_NDK_HOME.
set -euo pipefail
KOK="$(cd "$(dirname "$0")" && pwd)"
JNI="${1:?jniLibs klasörü}"
KT="${2:?kotlin klasörü}"
cd "$KOK"
cargo ndk -t arm64-v8a -t armeabi-v7a -t x86_64 -o "$JNI" build --release
cargo build --release
LIB="$KOK/target/release/libmotorota_core.so"
cargo run --release --features cli --bin uniffi-bindgen -- generate --library "$LIB" --language kotlin --out-dir "$KT" --no-format
echo "Rust çekirdeği hazır: $JNI , $KT"
