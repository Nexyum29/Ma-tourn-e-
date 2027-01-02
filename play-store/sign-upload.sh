#!/usr/bin/env bash
# Sign a validated unsigned bundle using an independently backed-up upload key.
# Only the signed artifact is retained. Never persist or print a private key.
set -euo pipefail
umask 077
export LC_ALL=C
: "${HENT_PLAY_UPLOAD_KEYSTORE_B64:?Missing upload keystore}"
: "${HENT_PLAY_UPLOAD_STORE_PASSWORD:?Missing store password}"
: "${HENT_PLAY_UPLOAD_KEY_PASSWORD:?Missing key password}"
: "${HENT_PLAY_UPLOAD_KEY_ALIAS:?Missing key alias}"
: "${HENT_PLAY_UPLOAD_CERT_SHA256:?Missing independently verified public certificate fingerprint}"
[[ $# == 2 ]] || { echo 'Usage: sign-upload.sh unsigned.aab signed.aab' >&2; exit 2; }
input=$(realpath "$1")
output=$(realpath -m "$2")
[[ -f "$input" && ! -e "$output" && "$input" != "$output" ]] || exit 2
if unzip -Z1 "$input" | grep -Ei '^META-INF/[^/]+\.(RSA|DSA|EC)$' >/dev/null; then
  echo 'Refuse an already signed archive' >&2; exit 2
fi
expected=$(printf '%s' "$HENT_PLAY_UPLOAD_CERT_SHA256" | tr -d ':[:space:]' | tr '[:lower:]' '[:upper:]')
[[ "$expected" =~ ^[0-9A-F]{64}$ ]] || { echo 'Invalid certificate fingerprint' >&2; exit 2; }
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
printf '%s' "$HENT_PLAY_UPLOAD_KEYSTORE_B64" | base64 --decode > "$tmp/upload.p12"
unset HENT_PLAY_UPLOAD_KEYSTORE_B64
# Compare the real certificate, not the alias or display name alone.
fingerprint() { openssl x509 -in "$1" -noout -fingerprint -sha256 | cut -d= -f2 | tr -d ':[:space:]' | tr '[:lower:]' '[:upper:]'; }
keytool -exportcert -rfc -keystore "$tmp/upload.p12" -storetype PKCS12 \
  -storepass:env HENT_PLAY_UPLOAD_STORE_PASSWORD -alias "$HENT_PLAY_UPLOAD_KEY_ALIAS" > "$tmp/cert.pem"
[[ "$(fingerprint "$tmp/cert.pem")" == "$expected" ]] || { echo 'Upload certificate mismatch' >&2; exit 3; }
jarsigner -keystore "$tmp/upload.p12" -storetype PKCS12 \
  -storepass:env HENT_PLAY_UPLOAD_STORE_PASSWORD -keypass:env HENT_PLAY_UPLOAD_KEY_PASSWORD \
  -digestalg SHA-256 -signedjar "$tmp/signed.aab" "$input" "$HENT_PLAY_UPLOAD_KEY_ALIAS"
jarsigner -verify "$tmp/signed.aab" > "$tmp/verification.txt"
grep -q 'jar verified.' "$tmp/verification.txt"
keytool -printcert -rfc -jarfile "$tmp/signed.aab" > "$tmp/signed-cert.pem"
[[ "$(fingerprint "$tmp/signed-cert.pem")" == "$expected" ]] || { echo 'Signed certificate mismatch' >&2; exit 3; }
mv "$tmp/signed.aab" "$output"
printf 'Verified upload certificate: %s\n' "$expected"
