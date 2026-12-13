#!/usr/bin/env bash
set -euo pipefail

variant=${1:?Expected debug or release}
output=${2:?Expected an output directory}
: "${ANDROID_HOME:?Set ANDROID_HOME to the Android SDK}"
signer="$ANDROID_HOME/build-tools/36.0.0/apksigner"
aapt="$ANDROID_HOME/build-tools/36.0.0/aapt"
test -x "$signer" && test -x "$aapt" || { echo 'Install Android build-tools 36.0.0.' >&2; exit 1; }

# The key lives outside the checkout and is never included in the artifact.
umask 077
signing_dir=$(mktemp -d)
trap 'rm -rf -- "$signing_dir"' EXIT
export AXMANAGER_SIGNING_FILE="$signing_dir/build.keystore"
case "$variant" in
    debug)
        if [[ -n ${AXMANAGER_DEBUG_SIGNING_KEY_BASE64:-}${AXMANAGER_DEBUG_STORE_PASSWORD:-}${AXMANAGER_DEBUG_KEY_ALIAS:-}${AXMANAGER_DEBUG_KEY_PASSWORD:-} ]]; then
            : "${AXMANAGER_DEBUG_SIGNING_KEY_BASE64:?Set all four debug signing secrets}"
            : "${AXMANAGER_DEBUG_STORE_PASSWORD:?Set all four debug signing secrets}"
            : "${AXMANAGER_DEBUG_KEY_ALIAS:?Set all four debug signing secrets}"
            : "${AXMANAGER_DEBUG_KEY_PASSWORD:?Set all four debug signing secrets}"
            printf '%s' "$AXMANAGER_DEBUG_SIGNING_KEY_BASE64" | base64 --decode > "$AXMANAGER_SIGNING_FILE"
            export AXMANAGER_STORE_PASSWORD="$AXMANAGER_DEBUG_STORE_PASSWORD"
            export AXMANAGER_KEY_ALIAS="$AXMANAGER_DEBUG_KEY_ALIAS"
            export AXMANAGER_KEY_PASSWORD="$AXMANAGER_DEBUG_KEY_PASSWORD"
        else
            export AXMANAGER_STORE_PASSWORD=android AXMANAGER_KEY_ALIAS=androiddebugkey AXMANAGER_KEY_PASSWORD=android
            keytool -genkeypair -keystore "$AXMANAGER_SIGNING_FILE" -storetype JKS \
                -alias "$AXMANAGER_KEY_ALIAS" -keyalg RSA -keysize 2048 -validity 10000 \
                -storepass:env AXMANAGER_STORE_PASSWORD -keypass:env AXMANAGER_KEY_PASSWORD \
                -dname 'CN=Android Debug,O=Android,C=US'
        fi
        gradle_args=(:manager:testDebugUnitTest :manager:assembleDebug)
        ;;
    release)
        : "${AXMANAGER_SIGNING_KEY_BASE64:?Set the release keystore secret}"
        : "${AXMANAGER_STORE_PASSWORD:?Set the release keystore password secret}"
        : "${AXMANAGER_KEY_ALIAS:?Set the release key alias secret}"
        : "${AXMANAGER_KEY_PASSWORD:?Set the release key password secret}"
        printf '%s' "$AXMANAGER_SIGNING_KEY_BASE64" | base64 --decode > "$AXMANAGER_SIGNING_FILE"
        gradle_args=(:manager:testDebugUnitTest :manager:assembleRelease -Pandroid.injected.build.abi=arm64-v8a)
        ;;
    *) echo "Unsupported build variant: $variant" >&2; exit 1 ;;
esac
unset AXMANAGER_SIGNING_KEY_BASE64
unset AXMANAGER_DEBUG_SIGNING_KEY_BASE64 AXMANAGER_DEBUG_STORE_PASSWORD AXMANAGER_DEBUG_KEY_ALIAS AXMANAGER_DEBUG_KEY_PASSWORD

bash ./gradlew "${gradle_args[@]}" --no-daemon --max-workers=2
unset AXMANAGER_STORE_PASSWORD AXMANAGER_KEY_PASSWORD AXMANAGER_KEY_ALIAS

# Prefer AGP's final output, with its intermediates as a fallback for ABI splits.
apk=$(python3 - "$variant" <<'PY'
import json
from pathlib import Path
import sys

variant = sys.argv[1]
for folder in ("outputs", "intermediates"):
    metadata = Path("manager/build") / folder / "apk" / variant / "output-metadata.json"
    if not metadata.is_file():
        continue
    data = json.loads(metadata.read_text(encoding="utf-8"))
    if data["variantName"] != variant or data["applicationId"] != "frb.axeron.manager":
        sys.exit("Unexpected APK metadata")
    expected = [] if variant == "debug" else [{"filterType": "ABI", "value": "arm64-v8a"}]
    matches = [element["outputFile"] for element in data["elements"] if element["filters"] == expected]
    if not matches:
        continue
    if len(matches) != 1 or Path(matches[0]).name != matches[0]:
        sys.exit("Expected one APK file name")
    apk = metadata.parent / matches[0]
    if apk.is_file():
        print(apk)
        break
else:
    sys.exit(f"No matching {variant} APK found")
PY
)
"$signer" verify --print-certs "$apk"
badging=$("$aapt" dump badging "$apk")
grep -q "^package: name='frb.axeron.manager'" <<< "$badging"
grep -q "^launchable-activity:" <<< "$badging"
grep -q "^native-code: .*'arm64-v8a'" <<< "$badging"
python3 tools/verify_apk_native.py "$apk"

mkdir -p "$output"
install -m 644 "$apk" "$output/AxManager-$variant.apk"
