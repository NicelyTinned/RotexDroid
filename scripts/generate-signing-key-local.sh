#!/usr/bin/env bash
set -euo pipefail

# Prefer generating the signing key locally. The GitHub workflow is a convenience
# and temporarily stores the keystore/password in a private Actions artifact.
OUT_DIR="${1:-./signing-setup}"
mkdir -p "$OUT_DIR"
PASSWORD="$(openssl rand -hex 24)"
keytool -genkeypair \
  -keystore "$OUT_DIR/rotexdroid-release.p12" \
  -storetype PKCS12 \
  -storepass "$PASSWORD" \
  -keypass "$PASSWORD" \
  -alias rotexdroid \
  -keyalg RSA \
  -keysize 3072 \
  -validity 10000 \
  -dname "CN=RotexDroid Release,O=RotexDroid,C=US" \
  -noprompt
if base64 --help 2>&1 | grep -q -- '-w'; then
  base64 -w 0 "$OUT_DIR/rotexdroid-release.p12" > "$OUT_DIR/ANDROID_KEYSTORE_BASE64.txt"
else
  base64 "$OUT_DIR/rotexdroid-release.p12" | tr -d '\n' > "$OUT_DIR/ANDROID_KEYSTORE_BASE64.txt"
fi
printf '%s' "$PASSWORD" > "$OUT_DIR/ANDROID_KEYSTORE_PASSWORD.txt"
chmod 600 "$OUT_DIR"/*
printf 'Created signing material in %s. Store it securely and add its two text-file contents as GitHub repository secrets.
' "$OUT_DIR"
