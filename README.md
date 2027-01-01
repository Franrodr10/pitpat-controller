# Apps de Fran

Dos apps Android personales en un mismo proyecto: **Gastos** (esta entrega) y **Entrenos** (después). Viven en esta rama de `pitpat-controller` porque no se puede crear un repositorio nuevo desde aquí; no comparten código con la app de la cinta.

**Descarga de Gastos:** rama [`apps-fran-descarga`](https://github.com/Franrodr10/pitpat-controller/tree/apps-fran-descarga).

## Regla de este repositorio

Es público. Aquí no entra nunca un saldo, un movimiento, una clave, un presupuesto ni una captura con datos reales. Las pruebas usan datos inventados.

## Gastos 0.1

Conecta una cuenta en solo lectura con Enable Banking y enseña los movimientos tal cual los manda el banco. Sirve para saber, durante una semana, qué llega y cómo está escrito. Todavía no clasifica.

| Módulo | Contenido |
| --- | --- |
| `motor-gastos` | Kotlin puro: clave y firma, llamadas a Enable Banking, emparejado sin duplicados, límite de lecturas e informe sin datos personales |
| `gastos` | Android: Room, almacén seguro de la clave, tarea periódica y pantallas en Compose |
| `ci/emulador.sh` | Pruebas en Android 16 con un banco simulado, capturas y comprobación del APK de entrega |

- **Permisos:** internet, estado de la red, huella y avisos. Una comprobación impide publicar un APK que pida leer SMS o notificaciones, o usar accesibilidad.
- **Clave:** la importa Fran en su móvil y queda en Android Keystore, sin poder extraerse. No está en el código ni en el APK.
- **Lecturas:** como mucho cuatro al día por permiso, y seis horas de espera si el banco se queja.
- **Página de vuelta:** `web/app/gastos` en la rama `main`, publicada con GitHub Pages.

## Compilar

`./gradlew :motor-gastos:test :gastos:assembleRelease`, o dejar que lo haga GitHub Actions en cada cambio (`.github/workflows/apps.yml`). El APK sale sin firmar; se firma fuera con la clave de Fran, que no está aquí.
