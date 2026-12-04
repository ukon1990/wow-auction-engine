#!/usr/bin/env bash
# Generates the Ed25519 key pair that signs one release feed's manifest (docs/desktop-app.md, "Manifest signatures"):
# `app` (this repository's desktop releases) or `addons` (the addon repository's releases). Writes the public key into
# the app's resources and prints the private key once: store it as the environment secret APP_RELEASE_SIGNING_KEY
# (environment desktop-release here) or ADDON_RELEASE_SIGNING_KEY (environment addon-release in the addon repository),
# never as a repository secret, never commit it. Usage: release-key.sh app|addons [public-key-file]
set -euo pipefail
feed="${1:-}"
case "$feed" in
  app) secret=APP_RELEASE_SIGNING_KEY env=desktop-release ;;
  addons) secret=ADDON_RELEASE_SIGNING_KEY env=addon-release ;;
  *) echo "usage: release-key.sh app|addons [public-key-file]" >&2; exit 2 ;;
esac
public="${2:-$(dirname "$0")/../src/main/resources/release-public-key-$feed.pem}"
private="$(openssl genpkey -algorithm ed25519)"
openssl pkey -pubout -out "$public" <<<"$private"
echo "Public key written to $public (commit it)."
echo
echo "Private key for the secret $secret of the GitHub environment $env (do not commit or keep a copy):"
echo "$private"
