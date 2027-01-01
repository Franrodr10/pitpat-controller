#!/usr/bin/env bash
set -uo pipefail
P=io.github.franrodr10.gastos; R=salida/descarga.txt; F=0
adb shell wm size 1080x2340; adb shell wm density 450
adb install /tmp/gastos.apk | tee -a $R || F=1
adb logcat -c; adb shell am start -W -n $P/.MainActivity | tee -a $R; sleep 5; adb exec-out screencap -p > salida/inicio.png
adb root >/dev/null; sleep 2; adb wait-for-device
D1=$(adb shell stat -c %i /data/data/$P/databases/gastos.db)
# Instalar encima: los datos siguen ahí.
adb install -r /tmp/gastos.apk | tee -a $R || F=1
D2=$(adb shell stat -c %i /data/data/$P/databases/gastos.db); [ -n "$D1" ] && [ "$D1" = "$D2" ] && echo "Al instalar encima se conservan los datos" | tee -a $R || F=1
adb shell am start -W -n $P/.MainActivity >/dev/null; sleep 4; adb shell pidof $P >/dev/null && echo "Abre bien" | tee -a $R || F=1
adb logcat -d | grep -A20 "FATAL EXCEPTION" | tee -a $R && F=1
echo "fallo=$F" | tee -a $R; exit $F
