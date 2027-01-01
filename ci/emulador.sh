#!/usr/bin/env bash
# Se ejecuta con el emulador ya arrancado: pasa las pruebas, recoge las capturas y comprueba el APK que se va a entregar.
set -uo pipefail
S=salida; mkdir -p $S/capturas; PKG=io.github.franrodr10.gastos; FALLO=0
adb root >/dev/null 2>&1; sleep 2; adb wait-for-device
# Como el S24 Ultra: FHD+ y su densidad.
adb shell wm size 1080x2340; adb shell wm density 450
adb shell settings put global window_animation_scale 0; adb shell settings put global transition_animation_scale 0; adb shell settings put global animator_duration_scale 0
adb shell cmd locale set-device-locale es-ES >/dev/null 2>&1 || true

adb install -r gastos/build/outputs/apk/debug/gastos-debug.apk && adb install -r gastos/build/outputs/apk/androidTest/debug/gastos-debug-androidTest.apk || FALLO=1
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS || true
adb logcat -c
adb shell am instrument -w $PKG.test/androidx.test.runner.AndroidJUnitRunner | tee $S/pruebas-emulador.txt
grep -qE "^OK \(" $S/pruebas-emulador.txt || FALLO=1
adb pull /sdcard/Android/data/$PKG/files/fotos/. $S/capturas/ >/dev/null 2>&1 || adb pull /data/media/0/Android/data/$PKG/files/fotos/. $S/capturas/ || true
adb pull /data/media/0/Android/data/$PKG/files/informe.txt $S/informe-ejemplo.txt >/dev/null 2>&1 || true
adb logcat -d -t 4000 > $S/registro.txt; grep -A25 "FATAL EXCEPTION" $S/registro.txt > $S/caidas.txt || true
adb uninstall $PKG.test; adb uninstall $PKG

# El APK de entrega, firmado aquí con una clave de usar y tirar: se abre, pide el bloqueo del móvil y no se cae.
adb install -r $S/entrega-prueba.apk || FALLO=1
adb logcat -c; adb shell am start -W -n $PKG/.MainActivity; sleep 4
adb exec-out screencap -p > $S/capturas/40-entrega.png
adb shell pidof $PKG || { echo "La app de entrega no está viva"; FALLO=1; }

# La vuelta del banco con el navegador y la página públicas de verdad.
adb shell 'echo "chrome --disable-fre --no-default-browser-check --no-first-run" > /data/local/tmp/chrome-command-line'
adb shell am set-debug-app --persistent com.android.chrome
adb shell input keyevent 3
adb shell "am start -a android.intent.action.VIEW -d 'https://franrodr10.github.io/pitpat-controller/gastos/vuelta/?code=prueba&state=x' -p com.android.chrome" | tee $S/vuelta.txt
sleep 15; adb exec-out screencap -p > $S/capturas/50-vuelta-navegador.png
arriba() { adb shell dumpsys activity activities | grep -m1 -E "topResumedActivity|mResumedActivity"; }
echo "Tras cargar: $(arriba)" | tee -a $S/vuelta.txt
if ! arriba | grep -q "$PKG/"; then
  adb shell uiautomator dump /sdcard/v.xml >/dev/null 2>&1; adb pull /sdcard/v.xml $S/vuelta.xml >/dev/null 2>&1
  P=$(python3 -c "
import re,sys
m=re.search(r'text=\"Volver a Gastos\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]', open('$S/vuelta.xml').read())
print(*( [(int(m[1])+int(m[3]))//2,(int(m[2])+int(m[4]))//2] if m else []))" 2>/dev/null)
  echo "Botón en: $P" | tee -a $S/vuelta.txt; [ -n "$P" ] && adb shell input tap $P; sleep 4
  echo "Tras pulsar: $(arriba)" | tee -a $S/vuelta.txt
  adb exec-out screencap -p > $S/capturas/51-vuelta-app.png
fi
arriba | grep -q "$PKG/" || { echo "La vuelta del banco no abre la app"; FALLO=1; }

adb shell locksettings set-pin 1234; adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity; sleep 4
adb exec-out screencap -p > $S/capturas/41-bloqueo.png
adb shell input text 1234; adb shell input keyevent 66; sleep 3; adb exec-out screencap -p > $S/capturas/42-desbloqueada.png
adb logcat -d | grep -A25 "FATAL EXCEPTION" > $S/caidas-entrega.txt && FALLO=1
adb shell locksettings clear --old 1234
echo "fallo=$FALLO" | tee $S/emulador-resultado.txt
exit $FALLO
