#!/usr/bin/env bash
# Build the Naql APK without Gradle: aapt2 + javac + d8 + zipalign + apksigner.
set -euo pipefail
VERSION="${1:?usage: build.sh <version-name> [keystore] [password]}"
KS="${2:-}"
KSPASS="${3:-}"
BT="${BT:?set BT to build-tools dir}"
PLATFORM="${PLATFORM:?set PLATFORM to android.jar}"
JAVA_HOME="${JAVA_HOME:-}"
export PATH="${JAVA_HOME:+$JAVA_HOME/bin:}$PATH"

cd "$(dirname "$0")"
rm -rf build && mkdir -p build/classes build/dex
"$BT/aapt2" compile --dir app/res -o build/res.zip
"$BT/aapt2" link -o build/base.apk -I "$PLATFORM" --manifest app/AndroidManifest.xml \
  --min-sdk-version 24 --target-sdk-version 34 --version-name "$VERSION"
javac -nowarn -source 8 -target 8 -bootclasspath "$PLATFORM" -encoding UTF-8 \
  -d build/classes $(find app/java core -name "*.java")
"$BT/d8" --lib "$PLATFORM" --min-api 24 --release --output build/dex $(find build/classes -name "*.class")
python3 - "$VERSION" <<'PY'
import sys, zipfile, shutil
shutil.copy('build/base.apk', 'build/unaligned.apk')
z = zipfile.ZipFile('build/unaligned.apk', 'a', zipfile.ZIP_DEFLATED)
z.write('build/dex/classes.dex', 'classes.dex')
z.close()
PY
"$BT/zipalign" -f 4 build/unaligned.apk build/aligned.apk
if [ -n "$KS" ]; then
  "$BT/apksigner" sign --ks "$KS" --ks-pass "pass:$KSPASS" --key-pass "pass:$KSPASS" \
    --out "naql-transfer-$VERSION.apk" build/aligned.apk
else
  cp build/aligned.apk "naql-transfer-$VERSION-unsigned.apk"
fi
echo "built naql-transfer-$VERSION.apk"
