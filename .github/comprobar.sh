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
# Entrenos: la 1.1 en marcha y con datos, y la 1.2 encima, que no pueden perderse.
adb install /tmp/entrenos-viejo.apk && adb shell pm grant $E android.permission.POST_NOTIFICATIONS; adb shell am start -W -n $E/.MainActivity >/dev/null; sleep 5
toca() { adb shell uiautomator dump /sdcard/v.xml >/dev/null 2>&1; adb shell cat /sdcard/v.xml | python3 -c "
import re,sys
m=re.search(r'text=\"'+re.escape('$1')+r'\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]', sys.stdin.read()); a=list(map(int,m.groups())) if m else [0,0,0,0]; print((a[0]+a[2])//2,(a[1]+a[3])//2)" | { read x y; adb shell input tap $x $y; }; sleep 2; }
toca "Tu peso de hoy"; adb shell input text 95; toca "El peso en el que quieres estar"; adb shell input text 90; adb shell input keyevent 66; sleep 1; toca "Seguir"
ver "Tu semana tipo"; adb shell input swipe 540 1700 540 700 400; sleep 1; toca "Está bien así"
ver "Registrar otro entreno" && bien "la 1.1 está en marcha y con datos" || mal "la 1.1 no avanza"
adb shell am force-stop $E; adb install -r /tmp/Entrenos.apk && bien "Entrenos 1.2 se instala encima de la 1.1" || mal "Entrenos no se actualiza"
adb shell am start -W -n $E/.MainActivity >/dev/null; sleep 6; foto entrenos
ver "Registrar otro entreno" && bien "y sigue donde estaba, con sus datos" || mal "Entrenos ha perdido los datos"
toca "Dieta"; sleep 3; foto entrenos-menu; ver "Desayuno" && bien "con el menú de hoy ya puesto" || mal "no hay menú"
adb logcat -d | grep -A20 "FATAL EXCEPTION" | tee -a $R && F=1
echo "fallo=$F" | tee -a $R; exit $F
