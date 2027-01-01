# GramTools

Posts, carousels, stories and Reels for Instagram, designed on an Android phone. Everything is made and kept on the phone.

Get the newest version from [Releases](https://github.com/jemishmayani/GramTools/releases/latest): open the `.apk` on the phone and choose Install, or Update. Designs stay when it's updated. Settings has **Check for updates**.

## Making a release

1. Put the new version in `release/version.txt`, like `1.1.0`.
2. Write what's new in `release/whats-new.md`. People read this in the app.
3. Push to `main`.

The workflow tests and builds the app, then publishes "GramTools 1.1.0" with the app file. The app offers it to everyone with an older version. A push that leaves the version as it is publishes no release, only a numbered test build ("Build 340"), which the app doesn't offer. The last eight of those are kept, so an older one can be put back.

Use a bigger last number for fixes (1.0.1), the middle one for new features (1.1.0), and the first for a big change (2.0.0).

## Signing

Every build on the releases page is signed with GramTools' private key. Phones only take an update that has it. The key isn't in this repository: it's the secret `SIGNING_KEY` (Settings > Secrets and variables > Actions), and the whole text of the key file is its value. Keep a copy of that file somewhere safe and private. If it's lost, the app can't be updated any more, and whoever has it can make updates that phones accept.

The key's fingerprint (SHA-256), which `apksigner verify --print-certs` shows for a real GramTools on Android 9 and later, is in `release/signing-key.sha256`.

Versions up to 1.0.0 were signed with `app/debug.keystore`, which is public. That file has to stay: it vouches for the new key, which is how the app goes in over an older version without losing the designs. Once 1.0.1 is on a phone with Android 9 or later, the phone refuses anything signed with the old key. Android 8 can't change keys, so there the old one still counts.
