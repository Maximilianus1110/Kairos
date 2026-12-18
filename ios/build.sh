#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
xcodebuild -version
xcodegen generate
args=(-project Kairos.xcodeproj -scheme Kairos -derivedDataPath DerivedData)
xcodebuild "${args[@]}" -destination 'generic/platform=iOS' -configuration Release CODE_SIGNING_ALLOWED=NO build

# Stage a fresh app bundle so a second build cannot retain obsolete resources.
mkdir -p build
stage=$(mktemp -d "$PWD/build/export.XXXXXXXX")
trap 'rm -rf "$stage"' EXIT
app="$stage/Payload/Kairos.app"
mkdir -p "$stage/Payload"
ditto DerivedData/Build/Products/Release-iphoneos/Kairos.app "$app"
test -x "$app/Kairos"
plutil -lint "$app/Info.plist"
test "$(plutil -extract MinimumOSVersion raw "$app/Info.plist")" = '17.0'
lipo -verify_arch arm64 "$app/Kairos"
(cd "$stage" && ditto -c -k --keepParent Payload Kairos-iOS.ipa && unzip -tq Kairos-iOS.ipa)
mv "$stage/Kairos-iOS.ipa" build/Kairos-iOS.ipa
shasum -a 256 build/Kairos-iOS.ipa

for family in iPhone iPad; do
    id=$(xcrun simctl list devices available -j | python3 -c '
import json, sys
devices = json.load(sys.stdin)["devices"]
for runtime in sorted(devices, reverse=True):
    if ".iOS-" not in runtime:
        continue
    for device in devices[runtime]:
        if device["name"].startswith(sys.argv[1]):
            print(device["udid"])
            print("Testing", device["name"], runtime, file=sys.stderr)
            sys.exit(0)
sys.exit("No available " + sys.argv[1] + " simulator")
' "$family")
    bundle="$stage/$family.xcresult"
    xcodebuild "${args[@]}" -destination "platform=iOS Simulator,id=$id" -parallel-testing-enabled NO \
        -resultBundlePath "$bundle" test
    xcrun xcresulttool export attachments --path "$bundle" --output-path "build/screenshots/$family" || true
    xcrun simctl shutdown "$id" || true
done
