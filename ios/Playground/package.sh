#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p build
stage=$(mktemp -d "$PWD/build/preview.XXXXXXXX")
trap 'rm -rf "$stage"' EXIT
app="$stage/Kairos.swiftpm"
mkdir -p "$app/Resources"
cp Playground/*.swift "$app/"
for source in Kairos/*.swift; do
    if [[ "$source" != Kairos/TV.swift ]]; then cp "$source" "$app/"; fi
done
cp -R Kairos/Assets.xcassets "$app/Resources/"
cp ../mobile/src/main/res/font/figtree_{bold,regular}.ttf ../third-party/Figtree-OFL.txt ../LICENSE "$app/Resources/"
(cd "$stage" && zip -qr Kairos-iPad.zip Kairos.swiftpm && unzip -tq Kairos-iPad.zip)
mv "$stage/Kairos-iPad.zip" build/
