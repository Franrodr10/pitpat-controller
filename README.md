# HS Deck Tracker con mulligan y paneles

> App independiente de PitPat Controller. Vive en esta rama solo para poder descargarla.

**Descarga directa:** [HSDeckTracker-2.0.apk](https://github.com/Franrodr10/pitpat-controller/raw/taberna-tracker/HSDeckTracker-2.0.apk) (Android 8 o posterior)

Es [HS Deck Tracker for Android](https://github.com/stroexd/hs-deck-tracker-android), de stroexd, con la guía de mulligan de HSReplay y los paneles de Taberna Tracker añadidos. Se instala encima de Taberna Tracker y conserva sus mazos y partidas. Código y detalles en [`hs-deck-tracker`](hs-deck-tracker). Licencia GPL-3.0.

---

# Taberna Tracker 1.7 (versión anterior)

**Descarga directa:** [TabernaTracker-1.7-compartir.apk](https://github.com/Franrodr10/pitpat-controller/raw/taberna-tracker/TabernaTracker-1.7-compartir.apk)

Tracker de mazos para Hearthstone en Android. Lee la pantalla con reconocimiento de texto dentro del móvil.

- Android 8 o posterior, 64 bits (arm64). El seguimiento automático necesita Android 11.
- Los datos de la comunidad (mazos, niveles, enfrentamientos, mulligan, Descubrir y Arena) salen de la parte pública de HSReplay.net: Bronce a Oro, sin cuenta. No es una API oficial y puede cambiar. Ojo: con el parámetro `Region` rechaza las consultas.
- `Pools.kt` interpreta el texto inglés de las cartas para saber qué puede salir de cada efecto al azar. Si no entiende una frase, no enseña nada. Las imágenes salen de HearthstoneJSON y se guardan en la caché del móvil.
- `WatchService` (con `AutoStart.kt`, que decide) espera a que se abra Hearthstone y saca él solo el permiso de compartir pantalla (`AskActivity`). Usa el acceso a datos de uso, no la accesibilidad. Hasta Android 13 el permiso se reutiliza mientras la app siga viva; desde el 14 hay que aceptarlo en cada sesión.
- `ArtFinder.kt` y `HandReader.kt` reconocen las cartas del mazo por su dibujo en la mano (cerrada o desplegada), en la mesa y al robarlas, varias veces por segundo; la cuenta pesada está en `jni/hsocr.c`. `VisionGameTracker.kt` lo combina con el texto.
- `DeckEffects.kt` lee en el texto de cada carta si mete o destruye cartas del mazo, y los porcentajes de robo se recalculan con lo que hay de verdad.
- `SyncJob` lo pone todo al día una vez al día; las cartas nuevas vienen de HearthstoneJSON.com.
- Licencia GPL-3.0 (`LICENSE`). Se basa en [HS Deck Tracker for Android](https://github.com/stroexd/hs-deck-tracker-android), de stroexd y colaboradores. Los archivos derivados lo indican en su primera línea.

## Descargar

- `TabernaTracker-1.7.apk`: seguimiento automático (servicio de accesibilidad).
- `TabernaTracker-1.7-compartir.apk`: sin accesibilidad; se comparte la pantalla en cada partida. Es la que hay que usar si el móvil bloquea la otra.

## Carpetas

| Carpeta | Contenido |
|---|---|
| `src/core` | Seguimiento, mazos, estadísticas. No depende de Android |
| `src/ocr`, `jni` | Lectura de texto (PP-OCRv5 sobre ONNX Runtime) y búsqueda de dibujos. `jni/build.sh` compila la parte en C |
| `src/android` | Servicios, ventana flotante y actividad |
| `assets/ui` | Pantallas de la app (HTML) |
| `test` | Partida simulada, capturas de la ventana y de la interfaz |
| `tools` | Generador de `cards.tsv` y comprobaciones |

## Compilar

`EDICION=compartir ./build.sh` genera una edición sin el servicio de accesibilidad, para móviles donde Play Protect bloquea la instalación.

`build.sh` no usa Gradle. Necesita `kotlinc`, `aapt`, `dalvik-exchange`, `zipalign`, `apksigner` y los `android.jar` de las API 33 y 35 (rutas en `env.sh` y `build.sh`).
`jni/build/libonnxruntime.so` es ONNX Runtime 1.28.2 para arm64, tal como se distribuye en el paquete npm `@siteed/sherpa-onnx.rn` 2.0.2.

`clave.jks` firma el APK. No está en este repositorio.

## Cartas que trae la app

La app se actualiza sola, pero conviene partir de una base reciente:

    pip download hearthstone-data --no-deps && unzip hearthstone_data-*.whl
    python3 tools/gencards.py hearthstone_data/CardDefs.xml assets/cards.tsv
    ./build.sh
