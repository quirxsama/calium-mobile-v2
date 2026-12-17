#!/usr/bin/env bash
# Run from desktop/ under xvfb-run and a private dbus-run-session.
set -euo pipefail
binary=${1:-target/release/calium-pc}
test -x "$binary"
work=$(mktemp -d)
export XDG_CONFIG_HOME="$work/config" XDG_CACHE_HOME="$work/cache" XDG_DATA_HOME="$work/data"
export CALIUM_TIMINGS=1
# A remote catalog outage must not prevent the local controls from loading.
export https_proxy=http://127.0.0.1:1 HTTPS_PROXY=http://127.0.0.1:1 no_proxy='' NO_PROXY=''
"$binary" >"$work/log" 2>&1 &
pid=$!
cleanup() {
    kill "$pid" 2>/dev/null || true
    wait "$pid" 2>/dev/null || true
    rm -rf "$work"
}
trap cleanup EXIT
for _ in {1..100}; do
    kill -0 "$pid"
    if grep -q '^toolbar_ready_ms=' "$work/log"; then
        break
    fi
    sleep 0.2
done
grep -E '^toolbar_ready_ms=[0-9]+$' "$work/log"
test -d "$work/config/calium"
test ! -e "$work/config/calium/desktop.json"
gdbus wait --session --timeout 10 org.mpris.MediaPlayer2.Calium
mpris() {
    gdbus call --session --timeout 5 --dest org.mpris.MediaPlayer2.Calium \
        --object-path /org/mpris/MediaPlayer2 --method "$@"
}
mpris org.freedesktop.DBus.Properties.Get org.mpris.MediaPlayer2 Identity | grep -F 'Calium PC'
mpris org.mpris.MediaPlayer2.Player.PlayPause
kill -0 "$pid"
