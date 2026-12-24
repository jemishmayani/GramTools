#!/usr/bin/env bash
# Publishes a finished APK on the releases page: as "Build N" (N counts the changes in main), and as
# "Latest build", whose address never changes. Older builds stay, up to KEEP of them, so one can be
# put back over a newer one. Needs gh signed in, and the whole history checked out.
set -euo pipefail
apk=$1
keep=${KEEP:-8}
sha=$(git rev-parse HEAD)
n=$(git rev-list --count HEAD)
work=$(mktemp -d)
note="To go back to this build, download it and install it over the one you have. Make a backup in Settings first: designs saved in a newer build may not open in an older one, but they stay on the phone and open again in the newer one."

builds() { gh release list --limit 100 --json tagName --jq '.[].tagName' | grep -E '^build-[0-9]+$' | sort -t- -k2 -n || true; }

# changes FROM TO: what was changed between two builds, one line each.
changes() { git log --no-merges --format='- %s' "$1..$2" | head -40; }

# publish N APK SHA NOTES [gh options]
publish() {
  cp "$2" "$work/GramTools-$1.apk"
  if gh release view "build-$1" > /dev/null 2>&1; then
    gh release upload "build-$1" "$work/GramTools-$1.apk" --clobber
  else
    gh release create "build-$1" "$work/GramTools-$1.apk" --target "$3" --title "Build $1" --notes "$4" "${@:5}"
  fi
}

last=$(builds | tail -1)
if [ -z "$last" ] && gh release view latest > /dev/null 2>&1; then
  # The first time: the build that's on the page now is kept as well.
  old=$(gh release view latest --json body --jq .body | grep -oE '\b[0-9a-f]{7}\b' | head -1 || true)
  if [ -n "$old" ] && git cat-file -e "$old^{commit}" 2> /dev/null && gh release download latest -p GramTools-latest.apk -D "$work"; then
    on=$(git rev-list --count "$old")
    if [ "$on" != "$n" ]; then
      publish "$on" "$work/GramTools-latest.apk" "$(git rev-parse "$old")" "$note" --latest=false
      last="build-$on"
    fi
  fi
fi

what=""
if [ -n "$last" ] && [ "$last" != "build-$n" ]; then
  git fetch -q origin "refs/tags/$last:refs/tags/$last" 2> /dev/null || true
  what=$(changes "$last" "$sha" 2> /dev/null || true)
fi
publish "$n" "$apk" "$sha" "${what:+New in this build:
$what

}$note" --latest

cp "$apk" "$work/GramTools-latest.apk"
gh release view latest > /dev/null 2>&1 || gh release create latest --prerelease --title "Latest build" --notes "Newest build from main."
gh release upload latest "$work/GramTools-latest.apk" --clobber
gh release edit latest --notes "Newest build from main: build $n, ${sha:0:7} ($(date -u '+%Y-%m-%d %H:%M UTC'))"

# Only the oldest go, and only ones this script made.
builds | head -n "-$keep" | while read -r tag; do
  echo "Removing $tag"
  gh release delete "$tag" --yes --cleanup-tag
done
rm -rf "$work"
