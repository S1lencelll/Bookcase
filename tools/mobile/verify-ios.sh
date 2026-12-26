#!/usr/bin/env bash
# Local Mac and GitHub Actions run exactly the same checks. No signing identity or store access.
set -euo pipefail
cd "$(dirname "$0")/../.."
case "$(uname -s)-$(uname -m)" in
  Darwin-arm64)  target=IosSimulatorArm64; test_task=iosSimulatorArm64Test ;;
  Darwin-x86_64) target=IosX64; test_task=iosX64Test ;;
  *) echo "Use a Mac with Xcode and an iPhone simulator." >&2; exit 1 ;;
esac
if [[ -z "${DEVELOPER_DIR:-}" && -d /Applications/Xcode_26.2.app ]]; then
  export DEVELOPER_DIR=/Applications/Xcode_26.2.app/Contents/Developer
fi
xcodebuild -version
python3 tools/mobile/check.py
out="$PWD/build/mobile"
derived="$PWD/build/AppleDerivedData"
evidence="$PWD/build/phone-evidence"
phase=${1:-all}
case "$phase" in
  all|shared|test-sources|boot|tests|framework|simulator|device|device-quick) ;;
  *) echo "Unknown verification phase" >&2; exit 2 ;;
esac
# Never mix personal test packages or DerivedData with the paired release artifacts.
package=StarReader-unsigned.ipa
export ORG_GRADLE_PROJECT_starreaderQuickIos=false
if [[ "$phase" = device-quick ]]; then
  out="$PWD/build/iphone-quick"
  derived="$PWD/build/AppleDerivedDataQuick"
  package=StarReader-quick-unsigned.ipa
  export ORG_GRADLE_PROJECT_starreaderQuickIos=true
  # Keep one compiler on the host and leave memory for Xcode.
  export GRADLE_OPTS="${GRADLE_OPTS:-} -Dorg.gradle.workers.max=1"
fi
mkdir -p "$out" "$evidence" "$derived"
common=(-project iosApp/StarReader.xcodeproj -scheme StarReader -derivedDataPath "$derived" "STARREADER_REPOSITORY=${GITHUB_REPOSITORY:-}")

if [[ "$phase" = all || "$phase" = shared || "$phase" = test-sources ]]; then
  # Do not linkDebugTest here. Kotlin's test task already links its own executable.
  ./gradlew -p shared "compileTestKotlin$target"
fi

if [[ "$phase" = all || "$phase" = shared || "$phase" = tests ]]; then
  # Kotlin/Native runs simctl spawn --standalone. Only XCTest needs the full iOS boot.
  ./gradlew -p shared "$test_task"
fi

if [[ "$phase" = all || "$phase" = framework ]]; then
  # Both large Kotlin links run before the full simulator takes up memory.
  ./gradlew -p shared "linkDebugFramework$target"
fi

if [[ "$phase" = all || "$phase" = boot ]]; then
  device=$(xcrun simctl list devices available -j | python3 tools/mobile/select-simulator.py "$(xcrun --sdk iphonesimulator --show-sdk-version)")
  python3 tools/mobile/boot_simulator.py "$device"
fi

if [[ "$phase" = all || "$phase" = simulator ]]; then
  run="$derived/Reader-$(date +%s)-$$.xcresult"
  device=$(xcrun simctl list devices available -j | python3 tools/mobile/select-simulator.py "$(xcrun --sdk iphonesimulator --show-sdk-version)")
  # A rerun can be missing the Linux artifact. Local builds always generate fresh data.
  if [[ "${GITHUB_ACTIONS:-}" != true || ! -s shared/build/mobile-fixtures/demo-screens.json ]]; then
    ./gradlew -p shared desktopTest --tests com.starreader.mobile.MobileRenderTest
  fi
  test -s shared/build/mobile-fixtures/demo-screens.json
  sim=(-destination "platform=iOS Simulator,id=$device" -sdk iphonesimulator)
  # Xcode provides ad-hoc simulator signing for the UI test runner.
  result=0
  xcodebuild "${common[@]}" "${sim[@]}" -configuration Debug -resultBundlePath "$run" \
      -parallel-testing-enabled NO STARREADER_TEST_ASSETS=YES \
      'SWIFT_ACTIVE_COMPILATION_CONDITIONS=$(inherited) DEBUG STARREADER_SCREEN_FIXTURE' test || result=$?
  if [[ -d "$run" ]]; then
    raw="$evidence/export-$$"
    mkdir -p "$raw"
    xcrun xcresulttool export attachments --path "$run" --output-path "$raw/attachments"
    python3 tools/mobile/screenshots.py "$raw" "$evidence" || result=1
  fi
  if [[ "$result" != 0 ]]; then exit "$result"; fi
  simapp="$derived/Build/Products/Debug-iphonesimulator/StarReader.app"
  xcrun lipo "$simapp/StarReader" -verify_arch "$(uname -m)"
  xcrun simctl install "$device" "$simapp"
  cp "$evidence/shelf.png" "$out/iPhone.png"
  cp "$simapp/Info.plist" "$out/Info.plist"
  python3 tools/mobile/check.py --ios "$out/Info.plist"
  ditto -c -k --keepParent "$simapp" "$out/StarReader-Simulator.zip"
  # Only shut down the selected simulator on a disposable hosted runner.
  if [[ "${RUNNER_ENVIRONMENT:-}" = github-hosted ]]; then xcrun simctl shutdown "$device" || true; fi
fi

if [[ "$phase" = all || "$phase" = device || "$phase" = device-quick ]]; then
  ./gradlew -p shared linkReleaseFrameworkIosArm64
  xcodebuild "${common[@]}" -configuration Release -destination 'generic/platform=iOS' -sdk iphoneos \
    "ORG_GRADLE_PROJECT_starreaderQuickIos=$ORG_GRADLE_PROJECT_starreaderQuickIos" \
    CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO build
  deviceapp="$derived/Build/Products/Release-iphoneos/StarReader.app"
  xcrun lipo "$deviceapp/StarReader" -verify_arch arm64
  test ! -e "$deviceapp/demo-screens.json"
  cp "$deviceapp/Info.plist" "$out/DeviceInfo.plist"
  stage=$(mktemp -d "$derived/package.XXXXXX")
  mkdir "$stage/Payload"
  ditto "$deviceapp" "$stage/Payload/StarReader.app"
  ditto -c -k --norsrc --keepParent "$stage/Payload" "$out/$package"
  python3 tools/mobile/check.py --ios "$out/DeviceInfo.plist" --ipa "$out/$package"
  if [[ "$phase" = device-quick ]]; then
    (cd "$out" && shasum -a 256 "$package" > "$package.sha256" && shasum -a 256 -c "$package.sha256")
  fi
fi
