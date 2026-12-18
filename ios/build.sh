#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
xcodebuild -version
xcodegen generate
args=(-project Kairos.xcodeproj -scheme Kairos -derivedDataPath DerivedData CODE_SIGNING_ALLOWED=NO)
xcodebuild "${args[@]}" -destination 'generic/platform=iOS' -configuration Release build
mkdir -p build/Payload
ditto DerivedData/Build/Products/Release-iphoneos/Kairos.app build/Payload/Kairos.app
test -x build/Payload/Kairos.app/Kairos
plutil -lint build/Payload/Kairos.app/Info.plist
(cd build && ditto -c -k --keepParent Payload Kairos-iOS.ipa && unzip -tq Kairos-iOS.ipa)
for family in iPhone iPad; do
    id=$(xcrun simctl list devices available -j | python3 -c 'import json,sys; print(next(d["udid"] for v,ds in sorted(json.load(sys.stdin)["devices"].items(),reverse=True) if "iOS" in v for d in ds if d["name"].startswith(sys.argv[1])))' "$family")
    xcodebuild "${args[@]}" -destination "platform=iOS Simulator,id=$id" -parallel-testing-enabled NO test
    xcrun simctl shutdown "$id" || true
done
