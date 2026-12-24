#!/bin/bash
# test/probar.sh: pasa el APK montado a Java y juega partidas simuladas con él.
set -e; cd "$(dirname "$0")/.."; . ./env.sh; export LC_ALL=C.UTF-8
J=/usr/share/java/com.android.json.jar; A=/home/claude/gh/sable/android-35/android.jar; APK=${APK:-$(ls -t HSDeckTracker-*.apk | head -1)}
mkdir -p out/jar out/shim out/test
if [ "$APK" -nt out/jar/app.jar ]; then
  unzip -o -q -d out/jar/dex $APK classes.dex classes2.dex
  for p in "classes app" "classes2 plus2"; do set -- $p; (cd ${ENJARIFY:-/home/claude/gh/enjarify} && python3 -O -m enjarify.main -f -o $OLDPWD/out/jar/$2.jar $OLDPWD/out/jar/dex/$1.dex | tail -1); done
fi
javac -nowarn -d out/shim -cp out/jar/app.jar $(find test/shim test/shim2 -name '*.java') 2>&1 | grep -E "error" -A3 || true
kc -cp "$STD:$J:out/shim:out/apk/classes:$A" -d out/test test/AppTest.kt test/FakeSite.kt 2>&1 | grep -E "error" -A3 && exit 1 || true
java -Xmx1500m -XX:+UnlockDiagnosticVMOptions -XX:-BytecodeVerificationRemote -XX:-BytecodeVerificationLocal -Dfonts=${FONTS:-/home/claude/ocrtest/fonts} -Dassets=assets -cp "out/shim:$J:out/jar/plus2.jar:out/jar/app.jar:out/test:$A:$STD" AppTestKt ${FIXTURES:-/home/claude/gh/koloda/tests/fixtures} "$@" 2>&1
