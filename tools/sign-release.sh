#!/usr/bin/env bash
# Signs a finished APK with GramTools' private key: sign-release.sh IN.apk OUT.apk
#
# SIGNING_KEY holds the key (the repository secret of that name): the password on the first line, the
# key file (PKCS12, alias "gramtools") in base64 after it. It's never written to the log.
#
# Up to 1.0.0 the app was signed with app/debug.keystore, which is public. Android 9 and later take the
# new key in its place because the old one vouches for it here, so the app goes in over an older one
# and the designs stay. From then on the phone refuses anything signed with the old key. Android 8 can't
# change keys: there the file still counts as signed with the old one.
set -euo pipefail
in=$1
out=$2
tools=${BUILD_TOOLS:-$ANDROID_HOME/build-tools/36.0.0}
[ -n "${SIGNING_KEY:-}" ] || { echo "The SIGNING_KEY secret is missing: see README.md, Signing"; exit 1; }
umask 077
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
NEW_PASS=$(printf '%s\n' "$SIGNING_KEY" | head -1 | tr -d '[:space:]')
export NEW_PASS OLD_PASS=android
printf '%s\n' "$SIGNING_KEY" | tail -n +2 | tr -d '[:space:]' | base64 -d > "$work/new.p12" || { echo "SIGNING_KEY isn't whole: paste all of the key file"; exit 1; }
old=(--ks app/debug.keystore --ks-key-alias androiddebugkey --ks-pass env:OLD_PASS --key-pass env:OLD_PASS)
new=(--ks "$work/new.p12" --ks-key-alias gramtools --ks-pass env:NEW_PASS --key-pass env:NEW_PASS)

# The old key vouches for the new one. It keeps only what the handover takes: that its app's data carries
# over, and so does the permission the app has for itself (without it phones refuse the update, with
# INSTALL_FAILED_DUPLICATE_PERMISSION). "rollback" off is what makes phones refuse the old key afterwards.
"$tools/apksigner" rotate --out "$work/lineage" \
  --old-signer "${old[@]}" --set-installed-data true --set-shared-uid false --set-permission true --set-rollback false --set-auth false \
  --new-signer "${new[@]}"
"$tools/apksigner" sign --lineage "$work/lineage" --rotation-min-sdk-version 28 --v4-signing-enabled false \
  --out "$out" "${old[@]}" --next-signer "${new[@]}" "$in"

# The right key, and not another one pasted by mistake.
got=$("$tools/apksigner" verify --min-sdk-version 28 --print-certs "$out" | grep -oE 'SHA-256 digest: [0-9a-f]{64}' | head -1 | grep -oE '[0-9a-f]{64}')
want=${EXPECTED_KEY:-$(tr -d '[:space:]' < release/signing-key.sha256)}
[ "$got" = "$want" ] || { echo "Signed with $got, but GramTools' key is $want"; rm -f "$out"; exit 1; }
echo "Signed with GramTools' key ($got)"
