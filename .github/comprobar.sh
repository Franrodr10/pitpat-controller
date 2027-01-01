#!/usr/bin/env bash
# Lo que hará Fran, con los archivos públicos y en un móvil limpio.
set -uo pipefail
R=salida/descarga.txt; F=0; G=io.github.franrodr10.gastos; L=io.github.franrodr10.lector; E=io.github.franrodr10.entrenos
bien() { echo "BIEN: $*" | tee -a $R; }; mal() { echo "FALLO: $*" | tee -a $R; F=1; }
foto() { adb exec-out screencap -p > "salida/$1.png"; }
ver() { for i in 1 2 3 4 5; do adb shell uiautomator dump /sdcard/v.xml >/dev/null 2>&1; adb shell cat /sdcard/v.xml | grep -q "$1" && return 0; sleep 3; done; return 1; }
adb shell wm size 1080x2340; adb shell wm density 450; adb shell settings put global hide_error_dialogs 1
# La versión anterior, abierta una vez, y la nueva encima.
adb install /tmp/gastos-viejo.apk && adb shell am start -W -n $G/.MainActivity >/dev/null; sleep 6; adb shell am force-stop $G
adb root >/dev/null; sleep 2; adb wait-for-device
adb shell ls /data/data/$G/databases | grep -q "^gastos.db" && bien "la 0.1 había creado sus datos" || mal "la 0.1 no creó datos"
adb install -r /tmp/Gastos.apk && bien "Gastos 0.2 se instala encima de la 0.1" || mal "no se actualiza"
adb logcat -c; adb shell am start -W -n $G/.MainActivity >/dev/null; sleep 5; foto gastos
ver "El lector de avisos no está instalado" && bien "Gastos abre y avisa de que falta el lector" || mal "Gastos no abre bien"
adb shell ls /data/data/$G/databases | grep -q "^gastos.db" && mal "quedan datos de la 0.1" || bien "no queda nada de la 0.1"
# La misma línea que pegará en el ordenador, desde «wait-for-device».
LINEA=$(grep -A40 '^Mac' README.md | grep 'wait-for-device' | sed 's/.*adb wait-for-device/adb wait-for-device/; s#\./platform-tools/adb#adb#g')
cp /tmp/Lector.apk Lector.apk; echo "$LINEA"; bash -c "$LINEA" | tee salida/linea.txt; grep -q LISTO salida/linea.txt && bien "la línea del ordenador llega al final" || mal "la línea del ordenador"
rm -f Lector.apk; sleep 3; adb shell am start -W -n $L/.MainActivity >/dev/null; sleep 4; foto lector
ver "Leyendo avisos" && ! adb shell cat /sdcard/v.xml | grep -q "paso del ordenador" && bien "el lector queda leyendo y con los textos completos" || mal "al lector le falta algo"
adb shell am start -W -n $G/.MainActivity >/dev/null; sleep 5; foto gastos-con-lector
ver "Aquí saldrá cada pago en cuanto llegue su aviso" && bien "Gastos ve el lector" || mal "Gastos no ve el lector"
if [ -f /tmp/Entrenos.apk ]; then
adb install /tmp/Entrenos.apk && adb shell am start -W -n $E/.MainActivity >/dev/null; sleep 5; foto entrenos
ver "Empecemos por el peso" && bien "Entrenos abre" || mal "Entrenos no abre"
adb install -r /tmp/Entrenos.apk && bien "Entrenos se instala encima"
fi
adb logcat -d | grep -A20 "FATAL EXCEPTION" | tee -a $R && F=1
echo "fallo=$F" | tee -a $R; exit $F
