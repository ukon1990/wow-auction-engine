#!/usr/bin/env bash
# Signs a release manifest with the PEM private key in $RELEASE_SIGNING_KEY (CI maps the feed's environment secret,
# APP_RELEASE_SIGNING_KEY or ADDON_RELEASE_SIGNING_KEY, to it) and writes <manifest>.sig: the base64
# Ed25519 signature over the exact manifest bytes. Usage: sign-manifest.sh <manifest>
set -euo pipefail
manifest="${1:?usage: sign-manifest.sh <manifest>}"
: "${RELEASE_SIGNING_KEY:?RELEASE_SIGNING_KEY is not set}"
key="$(mktemp)"
trap 'rm -f "$key"' EXIT
chmod 600 "$key"
printf '%s\n' "$RELEASE_SIGNING_KEY" >"$key"
openssl pkeyutl -sign -rawin -inkey "$key" -in "$manifest" | base64 | tr -d '\n' >"$manifest.sig"
echo "Wrote $manifest.sig"
