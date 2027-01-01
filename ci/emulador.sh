#!/usr/bin/env bash
# Gastos y Lector en el emulador ya arrancado. Instala el lector con las mismas órdenes que usará Fran y comprueba que los avisos llegan enteros.
set -uo pipefail
S=salida; mkdir -p $S/capturas; PKG=io.github.franrodr10.gastos; LEC=io.github.franrodr10.lector; BANCO=com.bancsabadell.prueba; WALLET=com.google.android.apps.walletnfcrel; FALLO=0
mal() { echo "FALLO: $*" | tee -a $S/fallos.txt; FALLO=1; }
adb root >/dev/null 2>&1; sleep 2; adb wait-for-device
adb shell wm size 1080x2340; adb shell wm density 450; adb shell settings put global hide_error_dialogs 1
for e in window_animation_scale transition_animation_scale animator_duration_scale; do adb shell settings put global $e 0; done
adb shell cmd locale set-device-locale es-ES >/dev/null 2>&1 || true
b() { printf %s "$1" | base64 -w0; }
N=1; avisar() { adb shell "am broadcast -n $1/io.github.franrodr10.prueba.Emisor --ei id $N --es titulo $(b "$2") --es texto $(b "$3")" >/dev/null; N=$((N+1)); sleep 3; }
guardados() { adb shell content query --uri content://$LEC/avisos; }

adb install -r lector/build/outputs/apk/debug/lector-debug.apk || mal "instalar lector"
adb install -r avisos-de-prueba/build/outputs/apk/banco/debug/avisos-de-prueba-banco-debug.apk || mal "instalar banco de prueba"
adb install -r avisos-de-prueba/build/outputs/apk/wallet/debug/avisos-de-prueba-wallet-debug.apk || mal "instalar wallet de prueba"
for p in $BANCO $WALLET $LEC; do adb shell pm grant $p android.permission.POST_NOTIFICATIONS 2>/dev/null || true; done

# 1. Sin el paso del ordenador: ¿tapa Android un aviso con el número de la tarjeta?
adb shell am start -W -n $LEC/.MainActivity >/dev/null; sleep 2; adb exec-out screencap -p > $S/capturas/50-lector-sin-permiso.png
echo "Ajustes restringidos tras instalar por cable: $(adb shell appops get $LEC ACCESS_RESTRICTED_SETTINGS)" | tee $S/lector.txt
adb shell cmd notification allow_listener $LEC/$LEC.Oido; sleep 3
CON_TARJETA="Compra de 12,50 EUR con tarjeta 1234 en TIENDA UNO"
avisar $BANCO "Compra con tarjeta" "$CON_TARJETA"; avisar $BANCO "Codigo" "Tu codigo de verificacion es 482913"; avisar $BANCO "Compra" "Has pagado 3,40 EUR en BAR DOS"
echo "--- Antes del permiso de textos completos:" >> $S/lector.txt; guardados | tee -a $S/lector.txt
adb exec-out screencap -p > $S/capturas/51-lector-tapado.png

# 2. Con las órdenes que usará Fran.
adb shell cmd appops set --user 0 $LEC RECEIVE_SENSITIVE_NOTIFICATIONS allow || mal "permiso de textos completos"
adb shell dumpsys deviceidle whitelist +$LEC; sleep 1
avisar $BANCO "Compra con tarjeta" "$CON_TARJETA bis"; avisar $BANCO "Codigo" "Tu codigo de verificacion es 482913"; avisar $WALLET "TIENDA TRES" "9,99 € con Visa ••1234"
echo "--- Con el permiso:" >> $S/lector.txt; guardados | tee -a $S/lector.txt
guardados | grep -q "TIENDA UNO bis" || mal "el aviso con tarjeta no llega entero"
guardados | grep -q "TIENDA TRES" || mal "no llega el de Wallet"
guardados | grep -q "482913" && mal "se ha guardado un código"
# 3. Otra app, sin la firma, no puede leer los avisos.
adb shell "su 2000 content query --uri content://$LEC/avisos" > $S/lector-ajeno.txt 2>&1; grep -q "Permission Denial\|SecurityException" $S/lector-ajeno.txt || mal "los avisos se pueden leer desde fuera"
# 4. Sigue leyendo después de reiniciar el móvil.
adb exec-out screencap -p > $S/capturas/52-lector-bien.png
adb reboot; adb wait-for-device; for i in $(seq 1 90); do [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 2; done; sleep 15; adb root >/dev/null 2>&1; sleep 2; adb wait-for-device; adb shell input keyevent 82
adb shell wm size 1080x2340; adb shell wm density 450; adb shell settings put global hide_error_dialogs 1
avisar $BANCO "Compra con tarjeta" "Compra de 7,00 EUR con tarjeta 1234 en TRAS REINICIAR"
guardados | grep -q "TRAS REINICIAR" || mal "no lee tras reiniciar"
echo "--- Tras reiniciar:" >> $S/lector.txt; guardados | tail -1 >> $S/lector.txt
for p in $BANCO $WALLET; do adb shell "am broadcast -n $p/io.github.franrodr10.prueba.Emisor --ei quitar 1" >/dev/null; done

# 5. Gastos con el lector de verdad.
adb install -r gastos/build/outputs/apk/debug/gastos-debug.apk && adb install -r gastos/build/outputs/apk/androidTest/debug/gastos-debug-androidTest.apk || mal "instalar gastos"
adb logcat -c
adb shell am instrument -w $PKG.test/androidx.test.runner.AndroidJUnitRunner | tee $S/pruebas-emulador.txt
grep -qE "^OK \(" $S/pruebas-emulador.txt || mal "pruebas"
adb pull /data/media/0/Android/data/$PKG/files/fotos/. $S/capturas/ >/dev/null 2>&1 || true
adb pull /data/media/0/Android/data/$PKG/files/informe.txt $S/informe-ejemplo.txt >/dev/null 2>&1 || true
adb logcat -d -t 4000 > $S/registro.txt; grep -A25 "FATAL EXCEPTION" $S/registro.txt > $S/caidas.txt || true
adb uninstall $PKG.test; adb uninstall $PKG; adb uninstall $LEC

# 6. Los APK de entrega, con la misma firma de usar y tirar y en el otro orden: primero Gastos, después el lector.
adb install -r $S/gastos-entrega.apk || mal "instalar entrega"; adb logcat -c
adb shell am start -W -n $PKG/.MainActivity >/dev/null; sleep 4; adb exec-out screencap -p > $S/capturas/60-entrega-sin-lector.png
adb shell am force-stop $PKG; adb install -r $S/lector-entrega.apk || mal "instalar lector de entrega"
adb shell cmd notification allow_listener $LEC/$LEC.Oido; adb shell cmd appops set --user 0 $LEC RECEIVE_SENSITIVE_NOTIFICATIONS allow; sleep 3
avisar $BANCO "Compra con tarjeta" "Compra de 12,50 EUR con tarjeta 1234 en TIENDA CUATRO"
adb shell am start -W -n $PKG/.MainActivity >/dev/null; sleep 4; adb exec-out screencap -p > $S/capturas/61-entrega.png
adb shell uiautomator dump /sdcard/v.xml >/dev/null 2>&1; adb shell cat /sdcard/v.xml | grep -q "TIENDA CUATRO" || mal "la entrega no enseña el pago"
adb logcat -d | grep -A25 "FATAL EXCEPTION" > $S/caidas-entrega.txt && mal "una caída"
echo "fallo=$FALLO" | tee $S/emulador-resultado.txt
exit $FALLO
