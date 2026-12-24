# HS Deck Tracker con guía de mulligan y paneles

Versión modificada (diciembre de 2026) de [HS Deck Tracker for Android](https://github.com/stroexd/hs-deck-tracker-android) 1.5.0, © stroexd y colaboradores, con licencia GPL-3.0. No es una versión oficial: los fallos de aquí no hay que contárselos a su autor.

Parte del APK oficial 1.5.0 y le añade código aparte. El seguimiento de las partidas, los mazos, el meta, la colección y el historial son los de la original.

## Qué cambia

- **Mulligan:** sobre cada carta ofrecida, cuánta gente se la queda y cuánto gana con ella en la mano inicial, según la parte pública de HSReplay.net (Bronce a Oro, últimos 30 días). Con 8 partidas o más, también lo que ganas tú.
- **Paneles:** la pestaña de estadísticas abre los de Taberna Tracker: filtros por fechas, mazo, héroe, rival y turno; días, tendencia, enfrentamientos, niveles del meta y la guía de mulligan de cada mazo. Las estadísticas originales siguen a un toque, abajo del todo.
- **Español:** la app está traducida, y además entiende el botón de turno del juego («LISTO» y «ESPERANDO»), que la original no reconoce (`src/core/Spanish.kt`).
- **Abrirse sola** al entrar en Hearthstone, con el permiso de acceso a datos de uso (en los ajustes de los paneles).
- **Sin** servicio de accesibilidad (solo comparte pantalla) y **sin** autoactualización.
- Se instala encima de Taberna Tracker 1.x y convierte sus mazos y partidas (`src/core/Migration.kt`).

## Cómo está hecho

| Archivo | Contenido |
|---|---|
| `tools/parchear.py` | Los cambios sobre el APK desmontado con apktool. Cada uno comprueba que encuentra lo que espera |
| `src/android/Plus.kt` | Lo que llama la app original: al arrancar, en cada captura leída y al tocar una pestaña |
| `src/android/MulliganWindow.kt` | Los carteles sobre las cartas |
| `src/android/PanelActivity.kt`, `assets/ui/paneles.html` | Los paneles |
| `src/core` | Lectura del mulligan, estadísticas y datos de HSReplay. No depende de Android |
| `original/` | Código fuente de la 1.5.0 oficial, sin los modelos de lectura del ruso ni las imágenes de la tienda (están en su repositorio) |

## Compilar

`./build.sh` necesita el APK oficial 1.5.0 (`ORIGINAL=ruta`), `tools/lib/apktool.jar` (Apktool 2.12.1), un compilador de Kotlin, `dalvik-exchange`, `zipalign`, `apksigner` y el `android.jar` de la API 35 (`APPJAR=ruta`). La clave de firma no está aquí.

`test/probar.sh` pasa el APK montado a Java con [enjarify](https://github.com/Storyyeller/enjarify) y juega partidas simuladas con él; `test/paneles.py` recorre los paneles en un navegador.
