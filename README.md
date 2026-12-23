# AsistVoz

App Android nativa en Kotlin + Jetpack Compose para controlar el teléfono con comandos de voz **100 % offline**, sin anuncios ni suscripciones. El reconocimiento usa [Vosk](https://alphacephei.com/vosk/) con el modelo `vosk-model-small-es-0.42`. Internet solo se usa para comprobar si hay una nueva versión en GitHub Releases y descargar el APK.

## Características

- Escucha en segundo plano con servicio en primer plano (`foregroundServiceType="microphone"`) y notificación persistente de baja prioridad con acción **Detener**.
- Gramática restringida dinámica: se construye un array JSON con todas las frases normalizadas de los comandos guardados + `[unk]` y se pasa a `Recognizer(model, 16000f, grammarJson)`. Al añadir, editar o borrar comandos se recarga en caliente sin reiniciar la app.
- Enfriamiento de 2 000 ms por acción para evitar ejecuciones duplicadas.
- Acciones: encender/apagar linterna (`CameraManager.setTorchMode`), llamar a un número (`ACTION_CALL`), llamar por WhatsApp (`LLAMAR_WHATSAPP`, buscando el contacto en `ContactsContract.Data` con MIME `vnd.android.cursor.item/vnd.com.whatsapp.voip.call` y comparando los últimos 8 dígitos), abrir una app por `packageName`, reproducir un MP3/WAV local (`MediaPlayer` con permiso persistente de `OpenDocument`).
- **Respaldo de llamada WhatsApp (`ABRIR_CHAT_WHATSAPP`):** abre `https://api.whatsapp.com/send?phone=507<últimos 8 dígitos>` con `setPackage("com.whatsapp")` para abrir el chat si la llamada VoIP directa no responde (por ejemplo en HyperOS).
- **Cesión del micrófono antes de llamar:** al ejecutar `LLAMAR_WHATSAPP` o `LLAMAR_CONTACTO`, `CommandExecutor` pide al servicio que cierre Vosk (`Recognizer`/`Model`) y libere `AudioRecord`, espera a que el micrófono quede libre y deja un margen de 300 ms antes de abrir la app de llamadas. El servicio queda en pausa con notificación **Reanudar escucha** y también se reanuda automáticamente al volver a AsistVoz.
- Extracción del modelo Vosk desde `assets/model-es` a `filesDir/model-es` en el primer arranque, con estado de carga en pantalla.
- Comandos personalizados guardados con `SharedPreferences` + JSON (sin base de datos ni kapt/KSP).
- **Diccionario global de jerga / alias fonéticos** (`SharedPreferences` + JSON):
  - Pestaña **Diccionario** en la pantalla principal para añadir, editar y eliminar entradas `SlangEntry(id, word, aliases)`.
  - Botón **🎙️ Grabar cómo lo escucha Vosk**: pausa la escucha, abre un `Recognizer(model, 16000f)` en modo libre durante 3 s, captura la transcripción y la añade como alias. También permite añadir o quitar alias a mano.
  - Expansión automática de la gramática: si una palabra de una frase coincide con una entrada, se generan combinaciones con sus alias (producto cartesiano si hay varias) apuntando al comando original. Límites: 12 alias por palabra, 24 variantes por frase y 400 frases en la gramática. Al guardar cambios se recarga la gramática en caliente.
- Autoactualizador integrado: consulta `https://api.github.com/repos/angelrosariobv-cpu/AsistVoz/releases/latest`, compara la versión, descarga el APK con barra de progreso y abre el instalador mediante `FileProvider`.
- Tema oscuro Material 3, botón central de escucha con estados **Escuchando / Detenido / Cargando modelo**, tarjeta de última frase detectada, aviso de optimización de batería y versión visible.

## Comandos precargados

En el primer inicio se crean dos comandos:

| Frase principal | Acción | Sinónimos incluidos |
| --- | --- | --- |
| `cell proyectate` | Encender linterna | `cel proyectate`, `cel proyecta`, `cell proyecta` |
| `apagate` | Apagar linterna | `apaga` |

> Nota: el vocabulario del modelo pequeño de español no contiene `proyectate` ni `apagate` como palabras sueltas, y Vosk ignora las palabras desconocidas de una gramática. Por eso los comandos de ejemplo incluyen variantes que sí existen en el vocabulario y que Vosk devuelve al pronunciar esas mismas frases (`cel proyecta`, `apaga`). Para tus propios comandos usa palabras claras del español; las tildes se eliminan automáticamente y se conservan `ñ` y `ü`.

## Compilación con GitHub Actions

El proyecto está pensado para compilarse solo en la nube (no requiere Android Studio ni SDK local):

- Workflow: `.github/workflows/build-apk.yml`.
- Se ejecuta en `push` a `main`, en tags `v*` y con `workflow_dispatch`.
- Descarga y descomprime `vosk-model-small-es-0.42.zip` en `app/src/main/assets/model-es/` (el modelo no se sube a Git).
- Usa JDK 17 (Temurin), `./gradlew assembleDebug` y sube el artefacto `AsistVoz-APK`.
- En tags `v*`, además publica el GitHub Release con `AsistVoz.apk` adjunto mediante `softprops/action-gh-release@v2` y `contents: write`.

### Secrets necesarios para la firma

Para que cada APK nuevo se instale encima del anterior sin borrar datos ni dar error de firma, todas las compilaciones usan el mismo keystore. El keystore **no** está en el repositorio; se guarda en GitHub Secrets:

| Secret | Contenido |
| --- | --- |
| `ASISTVOZ_KEYSTORE_BASE64` | `keystore/asistvoz.keystore` codificado en base64 (`base64 -w0`) |
| `ASISTVOZ_STORE_PASSWORD` | Contraseña del almacén |
| `ASISTVOZ_KEY_ALIAS` | Alias de la clave (`asistvoz`) |
| `ASISTVOZ_KEY_PASSWORD` | Contraseña de la clave |

El workflow restaura `keystore/asistvoz.keystore` y pasa las credenciales como propiedades de Gradle (`-PasistvozStorePassword`, `-PasistvozKeyAlias`, `-PasistvozKeyPassword`). Para compilar en local (opcional) basta con colocar el mismo archivo en `keystore/asistvoz.keystore` y pasar esas propiedades; `keystore/` está en `.gitignore`.

> Seguridad: este sistema de firma es de uso personal. Quien tenga acceso al repositorio público no tiene la clave, pero si la clave se filtra podría firmar APKs que el teléfono aceptaría como actualización. No lo uses para publicar en Google Play.

## Publicar una actualización

1. Sube los cambios a `main` (se compila y sube el artefacto `AsistVoz-APK`, sin release).
2. Actualiza `appVersionName` en `gradle.properties` (por ejemplo `1.0.1`).
3. Crea y sube un tag: `git tag v1.0.1 && git push origin v1.0.1`.
4. El workflow usa el tag como `versionName` y calcula `versionCode = mayor·1 000 000 + menor·1 000 + parche`, compila y publica el Release `v1.0.1` con `AsistVoz.apk`.
5. En el teléfono, la app detecta el release nuevo al abrirse o al pulsar **Buscar actualización**, descarga el APK y abre el instalador. La primera vez Android pedirá permitir «Instalar apps desconocidas» para AsistVoz.

## Permisos

- `RECORD_AUDIO`: reconocimiento de voz.
- `POST_NOTIFICATIONS` (Android 13+): notificación del servicio.
- `FOREGROUND_SERVICE` y `FOREGROUND_SERVICE_MICROPHONE`: servicio en primer plano con micrófono (Android 14).
- `CALL_PHONE`: realizar llamadas normales; si se deniega, el comando abre el marcador.
- `READ_CONTACTS`: buscar el contacto de WhatsApp por número para las llamadas por WhatsApp; se pide al elegir/guardar `LLAMAR_WHATSAPP` y al activar la escucha si hay comandos de WhatsApp.
- `SYSTEM_ALERT_WINDOW`: permiso declarado para mostrar avisos y abrir WhatsApp desde el servicio en segundo plano en fabricantes restrictivos (HyperOS/MIUI).
- `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`: botón «Optimizar batería» para evitar que Android cierre el servicio.
- `INTERNET` y `REQUEST_INSTALL_PACKAGES`: autoactualización desde GitHub Releases.
- `CAMERA` no es necesario: el flash se controla con `CameraManager.setTorchMode` y se manejan las excepciones si no hay flash o la cámara está ocupada.

## Estructura

```
app/src/main/java/com/asistvoz/app/
  MainActivity.kt
  audio/       VoiceListenerService, CommandExecutor, ModelInstaller, FreeRecognizerRecorder, VoiceState
  data/        ActionType, VoiceCommand, CommandRepository, TextNormalizer, SlangEntry, SlangDictionaryRepository, SlangGrammar
  update/      AppUpdater, VersionUtils
  ui/          MainScreen, MainViewModel, CommandEditorDialog, SlangEditorDialog, UpdateDialog, ActionUi, theme/
app/src/main/assets/model-es/   (solo .gitkeep; el modelo lo añade el workflow)
.github/workflows/build-apk.yml
```

## Stack

- Kotlin 2.0.20, AGP 8.5.2, Gradle 8.7, JDK 17.
- `compileSdk = 34`, `targetSdk = 34`, `minSdk = 26`.
- Jetpack Compose (BOM 2024.06.00), Material 3, tema oscuro.
- `com.alphacephei:vosk-android:0.3.75` (última versión en Maven Central).
