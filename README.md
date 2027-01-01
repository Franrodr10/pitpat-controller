# Descargas

Apps personales para Android 10 o posterior. Ninguna tiene acceso a internet. El código está en la rama [`apps-fran`](https://github.com/Franrodr10/pitpat-controller/tree/apps-fran).

| App | Archivo | Cómo se instala |
| --- | --- | --- |
| Entrenos 1.0.0 | [Entrenos-1.0.0.apk](https://github.com/Franrodr10/pitpat-controller/raw/apps-fran-descarga/Entrenos-1.0.0.apk) | Desde el navegador del móvil |
| Gastos 0.2.0 | [Gastos-0.2.0.apk](https://github.com/Franrodr10/pitpat-controller/raw/apps-fran-descarga/Gastos-0.2.0.apk) | Desde el navegador del móvil |
| Lector 1.0.0 | [Lector-1.0.0.apk](https://github.com/Franrodr10/pitpat-controller/raw/apps-fran-descarga/Lector-1.0.0.apk) | Por cable, con un ordenador |

## Instalar Lector por cable

Google bloquea instalar desde el navegador las apps que leen notificaciones. Por cable no, y además hace falta el cable para que Android no tape los avisos con el número de la tarjeta. Se hace una sola vez.

1. **En el móvil, si es un Samsung:** Ajustes › Seguridad y privacidad › Bloqueador automático, apagado. Se vuelve a encender al terminar.
2. **En el móvil:** Ajustes › Acerca del teléfono › Información de software, y siete toques en «Número de compilación». Después, Ajustes › Opciones de desarrollador › Depuración USB, encendida.
3. **Conecta el móvil al ordenador** con el cable.
4. **En el ordenador,** pega la línea que corresponda y pulsa Intro. Cuando el móvil pregunte si permite la depuración USB, acepta.

Windows, en «Símbolo del sistema»:

```bat
cd /d "%TEMP%" && curl -L -o pt.zip https://dl.google.com/android/repository/platform-tools-latest-windows.zip && tar -xf pt.zip && curl -L -o Lector.apk https://github.com/Franrodr10/pitpat-controller/raw/apps-fran-descarga/Lector-1.0.0.apk && platform-tools\adb wait-for-device install -r Lector.apk && platform-tools\adb shell "cmd notification allow_listener io.github.franrodr10.lector/io.github.franrodr10.lector.Oido; cmd appops set --user 0 io.github.franrodr10.lector RECEIVE_SENSITIVE_NOTIFICATIONS allow; dumpsys deviceidle whitelist +io.github.franrodr10.lector" && echo LISTO
```

Mac, en «Terminal»:

```sh
cd "$TMPDIR" && curl -L -o pt.zip https://dl.google.com/android/repository/platform-tools-latest-darwin.zip && unzip -qo pt.zip && curl -L -o Lector.apk https://github.com/Franrodr10/pitpat-controller/raw/apps-fran-descarga/Lector-1.0.0.apk && ./platform-tools/adb wait-for-device install -r Lector.apk && ./platform-tools/adb shell "cmd notification allow_listener io.github.franrodr10.lector/io.github.franrodr10.lector.Oido; cmd appops set --user 0 io.github.franrodr10.lector RECEIVE_SENSITIVE_NOTIFICATIONS allow; dumpsys deviceidle whitelist +io.github.franrodr10.lector" && echo LISTO
```

5. **Al salir «LISTO»,** abre «Lector de avisos» en el móvil: tiene que poner «Leyendo avisos», sin ningún recuadro amarillo.
6. **Apaga** Opciones de desarrollador y **enciende** el Bloqueador automático. El lector sigue funcionando.

La línea descarga la herramienta oficial de Google y el lector en una carpeta temporal, instala el lector y le da tres permisos: leer las notificaciones, verlas sin tapar y no dormirse. No instala nada en el ordenador.
