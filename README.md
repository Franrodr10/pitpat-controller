# Apps de Fran

Tres apps Android personales en un mismo proyecto: **Gastos**, **Lector** (lee los avisos para Gastos) y **Entrenos**. Viven en esta rama de `pitpat-controller` porque no se puede crear un repositorio nuevo desde aquí; no comparten código con la app de la cinta.

**Descargas e instalación:** rama [`apps-fran-descarga`](https://github.com/Franrodr10/pitpat-controller/tree/apps-fran-descarga).

## Regla de este repositorio

Es público. Aquí no entra nunca un saldo, un movimiento, una clave, un presupuesto, un peso ni una captura con datos reales. Las pruebas usan datos inventados.

Ninguna de las tres apps pide permiso de internet: una comprobación impide publicar un APK que lo tenga.

## Gastos 0.2 y Lector 1.0

Cada pago entra por dos caminos y se cuenta una sola vez:

1. **Avisos.** Lector guarda las notificaciones de Sabadell y de Google Wallet, tal cual. Gastos las convierte en movimientos.
2. **Listado del banco.** Una vez a la semana se importa el Excel que descarga Sabadell. Confirma los avisos, añade lo que no avisó y deja de contar lo que el banco no tiene.

Van en dos apps porque Google bloquea instalar desde el navegador cualquier app que lea notificaciones. Lector se instala una vez por cable y casi nunca cambia; Gastos no lleva ese permiso y se actualiza desde el navegador.

| Módulo | Contenido |
| --- | --- |
| `motor-gastos` | Kotlin puro: entender avisos, leer `.xls`, `.xlsx`, texto y Norma 43, emparejar sin duplicar e informe sin datos personales |
| `gastos` | Android: Room y pantallas en Compose |
| `lector` | Android: servicio de notificaciones, filtro por app y proveedor de datos cerrado a apps con la misma firma |
| `avisos-de-prueba` | Hace de banco y de Google Wallet en el emulador. No se publica |

## Entrenos 1.0

Entrenamientos, dieta y descanso. Propone cambios y nunca los aplica sin que se acepten.

| Módulo | Contenido |
| --- | --- |
| `motor-entrenos` | Kotlin puro: carga, peso, plan de comida y las reglas que proponen |
| `entrenos` | Android: Room, recordatorios y pantallas en Compose |
| `comun` | Copia cifrada y piezas de pantalla compartidas |

## Compilar

GitHub Actions compila y prueba en un emulador con Android 16 a cada cambio (`.github/workflows`). Los APK salen sin firmar; se firman fuera con la clave de Fran, que no está aquí.
