# Your Gift 🎄 (Android)

Una app de regalo navideño: en el centro hay un botón **«Your Gift»** y, al pulsarlo, se enciende un gran parque navideño animado:

- Árboles de Navidad con guirnaldas, esferas y estrellas que se iluminan con la música
- Casas acogedoras con ventanas y luces que parpadean al ritmo
- Nieve cayendo en tres capas, luna, estrellas y un muñeco de nieve
- Guirnaldas de luces y farolas colgadas sobre el parque
- Fuegos artificiales de fondo que estallan con los golpes de la música (y al tocar la pantalla)

## Música y «Te lo prometo»

Para no distribuir audio con derechos de autor, la app incluye una **composición instrumental romántica original** generada en el dispositivo (sin archivos externos) que sincroniza luces y fuegos artificiales con cada tiempo.

Para sonar **«Te lo prometo»** con tu propia copia legal del audio, tienes dos opciones:

1. **Desde la app:** tras abrir el regalo, pulsa **«🎵 Mi canción»** y elige el MP3 en tu teléfono. El parque reacciona a la amplitud de la canción en tiempo real.
2. **Integrada en el APK:** coloca tu archivo en `app/src/main/res/raw/te_lo_prometo.mp3` y vuelve a compilar; se reproducirá automáticamente al abrir el regalo.

## Descargar el APK

Cada push a `main` dispara `.github/workflows/build-apk.yml`, que compila `YourGift.apk` y lo publica en la pestaña **Releases** de este repositorio (también disponible como artefacto del workflow).

## Compilar en local

Requiere JDK 17 y Android SDK (platform 34, build-tools 34.0.0):

```bash
gradle assembleDebug
# o: ./gradlew assembleDebug
```

El APK se genera en `app/build/outputs/apk/debug/app-debug.apk`.

## Estructura

```
app/src/main/java/com/framed/app/
  MainActivity.kt        # Pantalla inicial, controles y selector de canción
  ChristmasParkView.kt   # Escena animada del parque (Canvas + hilo de renderizado)
  MusicEngine.kt         # Sintetizador original + MediaPlayer/Visualizer para tu MP3
```
