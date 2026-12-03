#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${ANDROID_PLATFORM_JAR:?Set ANDROID_PLATFORM_JAR to an Android 35 platform android.jar}"
: "${ANDROID_BUILD_TOOLS:?Set ANDROID_BUILD_TOOLS to the Android build-tools 35 directory}"
: "${LUNO_KEYSTORE:?Set LUNO_KEYSTORE to a local PKCS12 signing keystore}"
: "${LUNO_KEY_PASS_FILE:?Set LUNO_KEY_PASS_FILE to the local keystore password file}"
alias_name="${LUNO_KEY_ALIAS:-remote-luno}"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
mkdir -p "$work"/{cls,dex,test} dist
mkdir -p "$work/assets"
cp assets/IRDB-LICENSE.txt assets/IRDB-REVISION.txt assets/phone-models.tsv.gz assets/PHONE-MODELS-SOURCE.txt "$work/assets/"
if [[ -f assets/catalog.tsv ]]; then
  cp assets/catalog.tsv "$work/assets/"
else
  gzip -dc assets/catalog.tsv.gz > "$work/assets/catalog.tsv"
fi
compile() {
  if command -v javac >/dev/null; then javac --release 8 "$@"
  else java -jar "${ECJ_JAR:?Install javac or set ECJ_JAR}" -8 -proc:none "$@"
  fi
}
compile -encoding UTF-8 -d "$work/test" src/com/remoteluno/app/{Catalog,IrSignal,IrLab,PjLink,UpdatePolicy,Ipp,PhoneModel}.java tests/{CatalogTest,PjLinkTest,LabTest,UpdatePolicyTest,IppTest,PhoneModelTest}.java
java -cp "$work/test" com.remoteluno.app.CatalogTest "$work/assets/catalog.tsv"
java -cp "$work/test" com.remoteluno.app.PjLinkTest
java -cp "$work/test" com.remoteluno.app.LabTest "$work/assets/catalog.tsv"
java -cp "$work/test" com.remoteluno.app.UpdatePolicyTest
java -cp "$work/test" com.remoteluno.app.IppTest
java -cp "$work/test" com.remoteluno.app.PhoneModelTest assets/phone-models.tsv.gz
compile -encoding UTF-8 -classpath "$ANDROID_PLATFORM_JAR" -d "$work/cls" src/com/remoteluno/app/*.java
python3 - "$work/cls" "$work/classes.jar" <<'PY'
from pathlib import Path
import sys,zipfile
root=Path(sys.argv[1])
with zipfile.ZipFile(sys.argv[2],'w') as archive:
    for source in sorted(root.rglob('*.class')):
        archive.write(source,source.relative_to(root))
PY
"$ANDROID_BUILD_TOOLS/d8" --release --min-api 26 --lib "$ANDROID_PLATFORM_JAR" --output "$work/dex" "$work/classes.jar"
"$ANDROID_BUILD_TOOLS/aapt2" compile --dir res -o "$work/res.zip"
"$ANDROID_BUILD_TOOLS/aapt2" link -I "$ANDROID_PLATFORM_JAR" --manifest AndroidManifest.xml -A "$work/assets" -o "$work/raw.apk" "$work/res.zip"
python3 - "$work/raw.apk" "$work/dex/classes.dex" <<'PY'
import sys, zipfile
with zipfile.ZipFile(sys.argv[1],'a',zipfile.ZIP_DEFLATED) as z:
    z.write(sys.argv[2],'classes.dex')
    assert z.testzip() is None
PY
"$ANDROID_BUILD_TOOLS/zipalign" -f -p 4 "$work/raw.apk" "$work/aligned.apk"
"$ANDROID_BUILD_TOOLS/apksigner" sign --ks "$LUNO_KEYSTORE" --ks-key-alias "$alias_name" --ks-pass "file:$LUNO_KEY_PASS_FILE" --out dist/Remote-Luno-1.3.3.apk "$work/aligned.apk"
"$ANDROID_BUILD_TOOLS/apksigner" verify --verbose --print-certs dist/Remote-Luno-1.3.3.apk
"$ANDROID_BUILD_TOOLS/aapt2" dump badging dist/Remote-Luno-1.3.3.apk | head -40
(cd dist; sha256sum Remote-Luno-1.3.3.apk > Remote-Luno-1.3.3.apk.sha256)
