# Framed (Android)

App Android tipo "Framed" (iOS) para ayudar a encuadrar paisajes. Usa CameraX y análisis en tiempo real del fotograma (luminancia) para:

- **Puntuación del paisaje/encuadre (0–100)** basada en exposición, contraste, horizonte nivelado, regla de tercios, balance e interés visual.
- **Sugerencia de zoom** (1.0x–2.0x) y recomendación de cómo encuadrar.
- **Guías de composición**: cuadrícula de tercios, línea de horizonte detectada y punto de interés.

> Nota: la "puntuación de paisaje" aquí es heurística (visión clásica, en el dispositivo) — no usa un modelo de ML externo. Funciona offline y en tiempo real. Puedes sustituir `SceneAnalyzer` por un modelo TFLite si quieres una IA entrenada.

## Estructura

```
FramedAndroid/
  app/
    src/main/java/com/framed/app/
      MainActivity.kt      # Cámara (CameraX), aplica zoom sugerido y muestra métricas
      SceneAnalyzer.kt     # Analiza la escena y genera puntuación + consejo + zoom
      OverlayView.kt       # Dibuja guías (tercios, horizonte, punto de interés)
    src/main/res/...
  build.gradle.kts
  settings.gradle.kts
```

## Cómo compilar el APK

Este entorno no incluye el SDK/Gradle de Android para compilar el APK directamente. Compílalo en una máquina con Android Studio o SDK:

1. Abre la carpeta `FramedAndroid` en **Android Studio** (Giraffe+).
2. Deja que sincronice Gradle (usa AGP 8.5.2 / Kotlin 1.9.24).
3. Conecta un teléfono Android (Android 8.0+) o usa un emulador.
4. Menú **Build > Build Bundle(s) / APK(s) > Build APK(s)**.
5. El APK quedará en `app/build/outputs/apk/debug/app-debug.apk`.

Por línea de comandos (con SDK configurado):

```bash
./gradlew assembleDebug
```

(Para generar el wrapper si lo necesitas: `gradle wrapper` con Gradle 8.7+).

## Permisos

- `CAMERA`: requerido para mostrar el visor y analizar la escena.

## Personalización rápida

- Ajusta pesos de la puntuación en `SceneAnalyzer.analyze()`.
- Cambia el rango/umbral de zoom en `SceneAnalyzer.suggestZoom()` y en `MainActivity.renderMetrics()`.
- Para usar un modelo de IA real, integra TensorFlow Lite en `SceneAnalyzer` y devuelve la puntuación del modelo.
