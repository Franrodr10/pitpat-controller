#!/usr/bin/env bash
# Entrenos en el emulador ya arrancado: pruebas, capturas y comprobación del APK que se va a entregar.
set -uo pipefail
S=salida; mkdir -p $S/capturas; PKG=io.github.franrodr10.entrenos; FALLO=0
adb root >/dev/null 2>&1; sleep 2; adb wait-for-device
adb shell wm size 1080x2340; adb shell wm density 450; adb shell settings put global hide_error_dialogs 1
adb shell settings put global window_animation_scale 0; adb shell settings put global transition_animation_scale 0; adb shell settings put global animator_duration_scale 0
adb shell cmd locale set-device-locale es-ES >/dev/null 2>&1 || true

adb install -r entrenos/build/outputs/apk/debug/entrenos-debug.apk && adb install -r entrenos/build/outputs/apk/androidTest/debug/entrenos-debug-androidTest.apk || FALLO=1
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS || true
adb logcat -c
adb shell am instrument -w $PKG.test/androidx.test.runner.AndroidJUnitRunner | tee $S/pruebas-emulador.txt
grep -qE "^OK \(" $S/pruebas-emulador.txt || FALLO=1
# La copia es lo único que no se puede permitir fallar a veces: se repite.
for i in 1 2 3 4 5 6; do adb shell am instrument -w -e class $PKG.EntrenosTest#copia_cifrada $PKG.test/androidx.test.runner.AndroidJUnitRunner > $S/copia-$i.txt; grep -qE "^OK \(" $S/copia-$i.txt || { FALLO=1; echo "la copia falla en la vuelta $i"; }; done | tee $S/copia.txt
grep -q falla $S/copia.txt && FALLO=1
adb pull /data/media/0/Android/data/$PKG/files/fotos/. $S/capturas/ >/dev/null 2>&1 || true
adb logcat -d -t 4000 > $S/registro.txt; grep -A25 "FATAL EXCEPTION" $S/registro.txt > $S/caidas.txt || true
adb uninstall $PKG.test; adb uninstall $PKG

# El APK de entrega, firmado aquí con una clave de usar y tirar: se abre como nuevo y no se cae.
adb install -r $S/entrega-prueba.apk || FALLO=1
adb logcat -c; adb shell am start -W -n $PKG/.MainActivity; sleep 4
adb exec-out screencap -p > $S/capturas/90-entrega.png
adb shell pidof $PKG || { echo "La app de entrega no está viva"; FALLO=1; }
adb shell uiautomator dump /sdcard/v.xml >/dev/null 2>&1; adb shell cat /sdcard/v.xml | grep -q "Empecemos por el peso" || { echo "No se ve el principio"; FALLO=1; }
adb logcat -d | grep -A25 "FATAL EXCEPTION" > $S/caidas-entrega.txt && FALLO=1
echo "fallo=$FALLO" | tee $S/emulador-resultado.txt
exit $FALLO
