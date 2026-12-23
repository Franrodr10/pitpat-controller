#!/bin/bash
# Compila el APK sin Gradle: kotlinc + javac + dx + aapt + apksigner.
set -euo pipefail
cd "$(dirname "$0")"
. ./env.sh
SABLE=${SABLE:-/home/claude/gh/sable}
APPJAR=$SABLE/android-35/android.jar
RESJAR=$SABLE/android-33/android.jar
OUT=out/apk; mkdir -p $OUT/gen $OUT/r $OUT/dex $OUT/lib/arm64-v8a
find $OUT/dex -name '*.dex' -delete 2>/dev/null || true
# EDICION=compartir quita el servicio de accesibilidad: solo queda el modo de compartir pantalla
APK=TabernaTracker.apk; MANIFEST=$OUT/manifiesto/AndroidManifest.xml; mkdir -p $OUT/manifiesto
# aapt no conoce «specialUse» (Android 14): se compila con una combinación que nadie más usa y luego se cambia su valor
sed 's/foregroundServiceType="specialUse"/foregroundServiceType="phoneCall|location"/' AndroidManifest.xml > $MANIFEST
if [ "${EDICION:-}" = compartir ]; then
  APK=TabernaTracker-compartir.apk; ENTERO=$MANIFEST; MANIFEST=$OUT/compartir/AndroidManifest.xml; mkdir -p $OUT/compartir
  python3 - $ENTERO $MANIFEST <<'PY'
import re, sys
s = open(sys.argv[1], encoding='utf-8').read()
s, n = re.subn(r'\n        <service\s+android:name="com\.tabernatracker\.app\.TrackerService".*?</service>\n', '\n', s, flags=re.S)
assert n == 1
open(sys.argv[2], 'w', encoding='utf-8').write(s)
PY
fi
CLS=$OUT/classes-$(date +%s%N); mkdir -p "$CLS"
rm -f $OUT/base.apk
aapt package -f -m -J $OUT/gen -M $MANIFEST -S res -A assets -I "$RESJAR" -0 arsc -F $OUT/base.apk 2>&1 | grep -v "aapt    :" || true
test -s $OUT/base.apk
javac --release 8 -nowarn -d $OUT/r $OUT/gen/com/tabernatracker/app/R.java 2>&1 | grep -v "^warning\|^1 warning\|^3 warn" || true
kc -no-jdk -cp "$STD:$APPJAR:$OUT/r" -d "$CLS" src/core src/ocr src/android 2>&1 | grep -E "error|warning: (this|unused)|^e:" -A3 && exit 1 || true
test -f "$CLS/com/tabernatracker/app/MainActivity.class"
(cd "$CLS" && zip -q -r - com) > $OUT/app.jar; (cd $OUT/r && zip -q -r - com) > $OUT/r.jar
ASM=$(ls /opt/gradle/lib/asm-9*.jar /opt/gradle/lib/asm-tree-9*.jar | tr '\n' ':')
mkdir -p out/tools; javac -nowarn -cp "$ASM" -d out/tools tools/StripIndy.java
java -cp "$ASM:out/tools" StripIndy "$STD" out/stdlib.jar >/dev/null
dalvik-exchange -JXmx1800m --dex --min-sdk-version=26 --output=$OUT/dex $OUT/app.jar $OUT/r.jar out/stdlib.jar
cp jni/build/*.so $OUT/lib/arm64-v8a/
python3 - $OUT <<'PY'
import sys, zipfile, shutil, os
out = sys.argv[1]
with zipfile.ZipFile(f'{out}/base.apk') as a, zipfile.ZipFile(f'{out}/unsigned.apk', 'w') as b:
    for i in a.infolist():
        data = a.read(i)
        if i.filename == 'AndroidManifest.xml':
            # Valor de tipo «flags» 0xC (provisional) → 0x40000000 (specialUse)
            old, new = bytes.fromhex('080000110c000000'), bytes.fromhex('0800001100000040')
            assert data.count(old) == 1
            data = data.replace(old, new)
        b.writestr(i, data, i.compress_type)
with zipfile.ZipFile(f'{out}/unsigned.apk', 'a', zipfile.ZIP_DEFLATED, compresslevel=9) as z:
    z.write(f'{out}/dex/classes.dex', 'classes.dex')
    for so in ('libonnxruntime.so', 'libhsocr.so'):
        z.write(f'{out}/lib/arm64-v8a/{so}', f'lib/arm64-v8a/{so}')
PY
zipalign -f -p 4 $OUT/unsigned.apk $OUT/aligned.apk
apksigner sign --ks clave.jks --ks-pass "${CLAVE:-pass:cambiame}" --min-sdk-version 26 --out $APK $OUT/aligned.apk
apksigner verify --min-sdk-version 26 --verbose $APK | head -5
ls -la $APK
