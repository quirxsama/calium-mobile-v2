#!/usr/bin/env bash
# Preload the instrumented SDKs used by Robolectric 4.16 so host tests do not
# depend on a fresh Maven request from each test class.
set -euo pipefail
manifest=$(realpath "$(dirname "$0")/robolectric.sha256")
path=org/robolectric/android-all-instrumented
mkdir -p "$HOME/.m2/repository/$path"
cd "$HOME/.m2/repository/$path"
while read -r digest file; do
    if echo "$digest  $file" | sha256sum --status -c - 2>/dev/null; then continue; fi
    mkdir -p "$(dirname "$file")"
    tmp=$(mktemp "$file.XXXXXX")
    trap 'rm -f "$tmp"' EXIT
    for host in https://repo.maven.apache.org/maven2 https://maven-central.storage-download.googleapis.com/maven2; do
        if curl -fsSL --retry 3 --connect-timeout 15 --max-time 240 "$host/$path/$file" -o "$tmp" &&
            echo "$digest  $tmp" | sha256sum -c --status -; then
            mv "$tmp" "$file"
            break
        fi
    done
    test ! -f "$tmp" || { echo "Could not verify $file" >&2; exit 1; }
    trap - EXIT
done < "$manifest"
sha256sum -c "$manifest"
