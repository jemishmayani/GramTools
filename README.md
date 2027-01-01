# GramTools

Posts, carousels, stories and Reels for Instagram, designed on an Android phone. Everything is made and kept on the phone.

Get the newest version from [Releases](https://github.com/jemishmayani/GramTools/releases/latest): open the `.apk` on the phone and choose Install, or Update. Designs stay when it's updated. Settings has **Check for updates**.

## Making a release

1. Put the new version in `release/version.txt`, like `1.1.0`.
2. Write what's new in `release/whats-new.md`. People read this in the app.
3. Push to `main`.

The workflow tests and builds the app, then publishes "GramTools 1.1.0" with the app file. The app offers it to everyone with an older version. A push that leaves the version as it is publishes no release, only a numbered test build ("Build 340"), which the app doesn't offer. The last eight of those are kept, so an older one can be put back.

Use a bigger last number for fixes (1.0.1), the middle one for new features (1.1.0), and the first for a big change (2.0.0).

Every build is signed with the same key (`app/debug.keystore`), which is what lets a new version go in over the old one. Keep it.
