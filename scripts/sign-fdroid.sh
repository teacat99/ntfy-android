#!/usr/bin/env bash
# Sign the assembled F-Droid release locally. Keep both inputs outside the checkout.
set -euo pipefail
cd "$(dirname "$0")/.."
tools="${ANDROID_HOME:?Set ANDROID_HOME}/build-tools/36.0.0"
keystore="${NTFY_KEYSTORE:-$HOME/.local/share/ntfy-android/teacat-release.p12}"
password="${NTFY_PASSWORD_FILE:-$HOME/.config/ntfy-android/release.pass}"
alias_name="${NTFY_KEY_ALIAS:-teacat}"
unsigned=app/build/outputs/apk/fdroid/release/app-fdroid-release-unsigned.apk
[[ -r "$keystore" && -r "$password" && -r "$unsigned" ]] || {
    echo 'Missing signing files or unsigned APK. See README.md.' >&2
    exit 1
}
badging=$("$tools/aapt2" dump badging "$unsigned")
version=$(sed -n "s/^package: .*versionName='\([^']*\)'.*/\1/p" <<< "$badging")
[[ "$badging" == "package: name='io.github.teacat99.ntfy' "* && "$version" =~ ^[0-9.]+-teacat\.[0-9]+$ ]] || {
    echo "Unexpected package or version" >&2
    exit 1
}
name="ntfy-$version-fdroid.apk"
out="releases/v$version"
mkdir -p "$out"
"$tools/zipalign" -c -P 16 4 "$unsigned"
"$tools/apksigner" sign --ks "$keystore" --ks-key-alias "$alias_name" \
    --ks-pass "file:$password" --v4-signing-enabled false --out "$out/$name" "$unsigned"
"$tools/apksigner" verify --verbose --print-certs "$out/$name"
(cd "$out" && sha256sum "$name" > SHA256SUMS && sha256sum -c SHA256SUMS)
