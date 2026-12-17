#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
prefix=${1:?installation prefix}
id=fun.calium.PC
install -Dm755 target/release/calium-pc "$prefix/bin/calium-pc"
install -Dm644 linux/$id.desktop "$prefix/share/applications/$id.desktop"
# The existing single-entry ICO embeds the original 256x256 PNG.
icon="$prefix/share/icons/hicolor/256x256/apps/$id.png"
install -d "$(dirname "$icon")"
tail -c +23 calium.ico > "$icon"
chmod 644 "$icon"
install -Dm644 -t "$prefix/share/licenses/calium-pc" ../LICENSE ../NOTICE README.md
python3 package.py --linux-notices "$prefix/share/licenses/calium-pc"
