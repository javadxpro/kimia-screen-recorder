#!/usr/bin/env bash
# Prepares the RELEASE_KEYSTORE_BASE64 secret value for GitHub Actions.
#
# Creates kimia.keystore on first run (keytool prompts for passwords
# interactively - they are never written anywhere by this script), then
# writes the one-line base64 encoding to release-keystore-base64.txt.
# Both output files are git-ignored: signing material must never be
# committed. You still enter the two passwords + alias yourself as
# GitHub Secrets (see docs/SIGNING_CHECKLIST_FA.md).
set -euo pipefail

KS="${1:-kimia.keystore}"
ALIAS="${RELEASE_KEY_ALIAS:-kimia}"
OUT="release-keystore-base64.txt"

if [ ! -f "$KS" ]; then
  echo "Keystore '$KS' not found - creating it (keytool will ask for passwords)..."
  keytool -genkeypair -v -keystore "$KS" -alias "$ALIAS" \
    -keyalg RSA -keysize 2048 -validity 10000
  echo "IMPORTANT: back up '$KS' somewhere safe - future updates must use the same key."
fi

if base64 -w 0 "$KS" > "$OUT" 2>/dev/null; then
  :
else
  base64 -i "$KS" > "$OUT"
fi

echo ""
echo "Done. Now add these four repository secrets in GitHub"
echo "(Settings > Secrets and variables > Actions):"
echo "  RELEASE_KEYSTORE_BASE64    = contents of $OUT (one line)"
echo "  RELEASE_KEYSTORE_PASSWORD  = the keystore password from creation"
echo "  RELEASE_KEY_ALIAS          = $ALIAS"
echo "  RELEASE_KEY_PASSWORD       = the key password from creation"
echo "See docs/SIGNING_CHECKLIST_FA.md for the full checklist."
