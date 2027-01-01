# AsistVoz Universal

App Android nativa en Kotlin + Jetpack Compose para controlar el teléfono con comandos de voz **100 % offline**, sin anuncios ni suscripciones. Esta es la **edición universal e independiente** de AsistVoz, basada en la versión personal v1.0.39 y publicada desde la rama `universal`.

> **Nota de seguridad:** AsistVoz Universal es una app personal de código abierto, firmada para actualizaciones directas mediante APK; **no está publicada en Google Play**. Descarga el APK únicamente desde este repositorio oficial.

## Independencia de la app personal

- `applicationId`: `com.asistvoz.universal` (instalable junto a `com.asistvoz.app` sin sobrescribirla).
- Nombre visible: **AsistVoz Universal**.
- Versión: `1.0.1-universal` (`versionCode 1000001`).
- Las actualizaciones automáticas están desactivadas en esta variante para no instalar encima los releases personales `v1.0.x`.
- Artefacto y Release propios: `AsistVoz-Universal.apk` y tags `universal-v*`.

## Motor de voz

- **Vosk** (`vosk-model-small-es-0.42`) con gramática restringida: comandos reales + alias del Diccionario de jerga.
- **Dos túneles con Sherpa-ONNX** (`3dspeaker_speech_campplus_sv_zh-cn_16k-common.onnx`):
  - Túnel 1: portero biométrico por energía RMS + embedding sobre la frase completa; si no es tu voz, el audio no llega a Vosk.
  - Túnel 2: Vosk recibe el audio validado (con prefill de ~1,5 s) y se cierra tras 2 s de gracia con `recognizer.reset()`.
- **Palabra de activación configurable** en español (por defecto `asistente, compu`). Si escribes `jarvis` se añaden automáticamente sus variantes fonéticas.
- **Push-to-talk** (burbuja flotante verde neón, Tile de Ajustes Rápidos y notificación): salta la palabra de activación y la verificación de voz para ejecución instantánea y silencia `STREAM_MUSIC` durante 5 s.
- **Llave de voz Sherpa-ONNX**: calibración en 6 tomas de 2,5 s con tonos variados, toma extra de refuerzo, centroide + puntuación combinada, umbral 30–80 % (55 % por defecto; 55–70 % sugerido con perfil importado). Apagada por defecto hasta que el usuario grabe sus tomas.
- **Perfil maestro importado**: importa audios MP3/M4A/WAV/OGG/OPUS (SAF) decodificados de forma nativa a 16 kHz mono; ventanas de 2,5 s, máx. 10 segmentos por archivo y 60 por perfil, hasta 20 embeddings representativos + centroide maestro, con modo Reemplazar o Sumar.
- **Control de pantalla**: acciones para encender y mostrar el desbloqueo, mantener la pantalla encendida (`AsistVoz:KeepScreenOn`, máx. 30 min, se libera al detener la escucha) y permitir apagar la pantalla.

## Universalidad y onboarding

- **Código de país para WhatsApp** configurable en Ajustes y en el onboarding (por defecto `+507`; incluye `+52`, `+34`, `+1`, `+57`, `+51`, etc.).
- **Asistente de bienvenida** de 4 pantallas la primera vez (Bienvenida, Permisos esenciales, País y palabra de activación, Llave de voz opcional), con opción de volver a verlo desde el menú de Ajustes.
- Avisos para fabricantes restrictivos (HyperOS/MIUI, Samsung, OPPO, Realme): «Ajustes restringidos» y desactivar optimización de batería en APKs fuera de Play Store.

## Resto de funciones

- Panel táctil, macros/secuencias, bucles con parada de emergencia, gestos y clic por accesibilidad, WhatsApp (contacto, mensaje y búsqueda de grupos), temporizador/alarma, música, linterna, URLs, respaldo JSON SAF y selector de color neón con 6 iconos dinámicos (`MainActivityGreen/Cyan/Purple/Pink/Red/Amber`).
- Tema Negro + color de acento neón (verde `#00FF1A` por defecto), fondo `#000000` y superficies grafito `#0D110E`.

## Compilación

GitHub Actions compila el APK firmado desde la rama `universal`, usando los modelos Vosk y Sherpa-ONNX y el keystore fijo de los Secrets. El artefacto se publica como `AsistVoz-Universal.apk` y el Release independiente se crea con tags `universal-v*` (por ejemplo `universal-v1.0.0`), sin modificar los tags personales `v1.0.x`.
