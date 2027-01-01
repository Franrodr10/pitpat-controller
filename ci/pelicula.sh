#!/usr/bin/env bash
# Graba el mes inventado de Entrenos en el emulador ya arrancado.
set -uo pipefail
S=salida; mkdir -p $S/pelicula; PKG=io.github.franrodr10.entrenos; FALLO=0
adb root >/dev/null 2>&1; sleep 2; adb wait-for-device
# Todo el móvil en español: hay que reiniciar la parte de Android que no es el núcleo.
adb shell setprop persist.sys.locale es-ES; adb shell stop; adb shell setprop sys.boot_completed 0; adb shell start
for i in $(seq 1 60); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] && break; sleep 3; done; sleep 12; adb shell input keyevent 82; adb shell getprop persist.sys.locale
adb shell wm size 1080x2340; adb shell wm density 450; adb shell settings put global hide_error_dialogs 1
adb shell settings put global window_animation_scale 0; adb shell settings put global transition_animation_scale 0; adb shell settings put global animator_duration_scale 0
adb shell cmd locale set-device-locale es-ES >/dev/null 2>&1 || true
adb shell settings put system time_12_24 24; adb shell cmd alarm set-timezone Europe/Madrid || true
adb install -r entrenos/build/outputs/apk/debug/entrenos-debug.apk && adb install -r entrenos/build/outputs/apk/androidTest/debug/entrenos-debug-androidTest.apk || FALLO=1
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS || true
adb logcat -c
adb shell am instrument -w -e class $PKG.Pelicula -e pelicula si $PKG.test/androidx.test.runner.AndroidJUnitRunner | tee $S/pelicula.txt
grep -qE "^OK \(" $S/pelicula.txt || FALLO=1
adb pull /data/media/0/Android/data/$PKG/files/pelicula/. $S/pelicula/ >/dev/null 2>&1 || true
adb logcat -d -t 3000 | grep -A25 "FATAL EXCEPTION" > $S/caidas.txt || true
ls $S/pelicula | wc -l; echo "fallo=$FALLO" | tee $S/resultado.txt
exit $FALLO
