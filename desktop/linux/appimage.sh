#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
test "$(uname -m)" = x86_64
cargo build --release --locked
mkdir -p target/{packages,tools}
fetch() {
    local file="target/tools/$1"
    if ! echo "$2  $file" | sha256sum -c --status 2>/dev/null; then
        curl -fLsS "https://github.com/AppImage/$3/releases/download/continuous/$4" -o "$file"
        echo "$2  $file" | sha256sum -c -
    fi
}
fetch tool e8c1169c4af66c3184d7ee110713d4be04befe671fa358e2c1591ee840553b03 appimagetool appimagetool-x86_64.AppImage
fetch runtime 617aa77314d57c8b8e4fae9c3f0b35af7b30d5529cb69e98f64f92510ed98a46 type2-runtime runtime-x86_64
chmod +x target/tools/tool
dir=$(mktemp -d "$PWD/target/Calium.XXXXXX")
trap 'rm -rf "$dir"' EXIT
chmod 755 "$dir"
linux/install.sh "$dir/usr"
ln -s usr/bin/calium-pc "$dir/AppRun"
cp "$dir/usr/share/applications/fun.calium.PC.desktop" "$dir/"
cp "$dir/usr/share/icons/hicolor/256x256/apps/fun.calium.PC.png" "$dir/"
version=$(awk -F'"' '/^version =/{print $2;exit}' Cargo.toml)
output="target/packages/Calium-PC-$version-linux-x86_64.AppImage"
ARCH=x86_64 target/tools/tool --appimage-extract-and-run --runtime-file target/tools/runtime "$dir" "$output"
"$output" --appimage-version
sha256sum "$output"
