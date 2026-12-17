#!/bin/bash
# Use the installed GNOME runtime for both build-init slots. No in-sandbox compilation.
set -euo pipefail
cd "$(dirname "$0")/.."
cargo build --release --locked
id=fun.calium.PC
work=$(mktemp -d "$PWD/target/flatpak.XXXXXX")
trap 'rm -rf "$work"' EXIT
mkdir -p target/packages
flatpak build-init "$work/build" "$id" org.gnome.Platform org.gnome.Platform 51
linux/install.sh "$work/build/files"
flatpak build-finish --command=calium-pc --share=network --share=ipc --socket=wayland \
  --socket=fallback-x11 --socket=pulseaudio --device=dri --own-name=org.mpris.MediaPlayer2.Calium \
  --filesystem=xdg-run/discord-ipc-0:ro --filesystem=xdg-run/app/com.discordapp.Discord/discord-ipc-0:ro "$work/build"
flatpak build --runtime "$work/build" /usr/lib64/ld-linux-x86-64.so.2 --list /app/bin/calium-pc
flatpak build-export "$work/repo" "$work/build" preview
flatpak build-bundle "$work/repo" "target/packages/$id.flatpak" "$id" preview
