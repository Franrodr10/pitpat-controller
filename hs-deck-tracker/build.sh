#!/bin/bash
# Parte del APK oficial de HS Deck Tracker 1.5.0, le aplica los cambios de tools/parchear.py y le añade el código de src/.
set -euo pipefail
cd "$(dirname "$0")"
VERSION=${VERSION:-2.0}; CODE=${CODE:-20}
. ./env.sh
APPJAR=${APPJAR:-/home/claude/gh/sable/android-35/android.jar}
ORIGINAL=${ORIGINAL:-/home/claude/oficial/hs.apk}   # releases/download/v1.5.0/hs-deck-tracker.apk
echo "1f297d6d802dc017717a1d1b823b72773aaeecdc0af89dee252b04e89a3a7a5c  $ORIGINAL" | sha256sum -c --quiet
APKTOOL=tools/lib/apktool.jar
OUT=out/apk; rm -rf $OUT; mkdir -p $OUT/stubs $OUT/classes $OUT/dex out/tools
# Lo añadido
javac --release 8 -nowarn -d $OUT/stubs $(find stubs -name '*.java') 2>&1 | grep -v warning || true
kc -no-jdk -cp "$STD:$APPJAR:$OUT/stubs" -d $OUT/classes src/core src/android 2>&1 | grep -E "error" -A3 && exit 1 || true
test -f $OUT/classes/com/tabernatracker/app/Plus.class
(cd $OUT/classes && zip -q -r - com) > $OUT/plus.jar
ASM=$(ls /opt/gradle/lib/asm-9*.jar /opt/gradle/lib/asm-tree-9*.jar | tr '\n' ':')
javac -nowarn -cp "$ASM" -d out/tools tools/StripIndy.java
java -cp "$ASM:out/tools" StripIndy "$STD" out/stdlib.jar >/dev/null
dalvik-exchange -JXmx1800m --dex --min-sdk-version=26 --output=$OUT/dex $OUT/plus.jar out/stdlib.jar
# La original
java -jar $APKTOOL d -q -f -o $OUT/dec "$ORIGINAL"
python3 tools/parchear.py $OUT/dec "$VERSION" "$CODE"
mkdir -p $OUT/dec/assets/ui; cp ${CARTAS:-../assets/cards.tsv} $OUT/dec/assets/; cp assets/ui/paneles.html $OUT/dec/assets/ui/
java -jar $APKTOOL b -q -o $OUT/base.apk $OUT/dec
python3 - $OUT <<'PY'
import sys, zipfile
out = sys.argv[1]
with zipfile.ZipFile(f'{out}/base.apk') as a, zipfile.ZipFile(f'{out}/entero.apk', 'w', zipfile.ZIP_DEFLATED, compresslevel=9) as b:
    names = a.namelist()
    assert 'classes2.dex' not in names and len(names) == len(set(names))
    def put(name, data, how):
        info = zipfile.ZipInfo(name, (1981, 1, 1, 1, 1, 2)); info.compress_type = how; info.external_attr = 0o644 << 16
        b.writestr(info, data, how)
    for i in a.infolist():
        put(i.filename, a.read(i), zipfile.ZIP_STORED if i.filename == 'resources.arsc' or i.compress_type == zipfile.ZIP_STORED else zipfile.ZIP_DEFLATED)
        if i.filename == 'classes.dex':
            put('classes2.dex', open(f'{out}/dex/classes.dex', 'rb').read(), zipfile.ZIP_DEFLATED)
PY
APK=HSDeckTracker-$VERSION.apk
zipalign -f -p 4 $OUT/entero.apk $OUT/aligned.apk
apksigner sign --ks clave.jks --ks-pass "${CLAVE:-pass:cambiame}" --min-sdk-version 26 --out $APK $OUT/aligned.apk
apksigner verify --min-sdk-version 26 --verbose --print-certs $APK | grep -E "Verified|SHA-256 digest" | head
ls -la $APK
