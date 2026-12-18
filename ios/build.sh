#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
xcodebuild -version
args=(-project Kairos.xcodeproj -scheme Kairos -derivedDataPath DerivedData)
mkdir -p build
stage=$(mktemp -d "$PWD/build/export.XXXXXXXX")
trap 'rm -rf "$stage"' EXIT

package_app() {
    xcodegen generate
    xcodebuild "${args[@]}" -destination 'generic/platform=iOS' -configuration Release CODE_SIGNING_ALLOWED=NO build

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
}

run_tests() {
    local family=$1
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
    xcrun simctl bootstatus "$id" -b
    bundle="$stage/$family.xcresult"
    xcodebuild "${args[@]}" -destination "platform=iOS Simulator,id=$id" -parallel-testing-enabled NO \
        -resultBundlePath "$bundle" test
    mkdir -p build/screenshots
    xcrun xcresulttool export attachments --path "$bundle" --output-path "build/screenshots/$family" || true
    xcrun simctl shutdown "$id" || true
}

case "${1:-all}" in
    package) package_app ;;
    iPhone|iPad) run_tests "$1" ;;
    all) package_app; run_tests iPhone; run_tests iPad ;;
    *) echo "Use package, iPhone, iPad or all" >&2; exit 2 ;;
esac
