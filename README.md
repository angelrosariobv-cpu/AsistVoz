# AsistVoz

App Android nativa en Kotlin + Jetpack Compose para controlar el teléfono con comandos de voz **100 % offline**, sin anuncios ni suscripciones. El reconocimiento usa [Vosk](https://alphacephei.com/vosk/) con el modelo `vosk-model-small-es-0.42`. Internet solo se usa para comprobar si hay una nueva versión en GitHub Releases y descargar el APK.

## Características

- Escucha en segundo plano con servicio en primer plano (`foregroundServiceType="microphone"`) y notificación persistente de baja prioridad con acción **Detener**.
- **Sin gramática forzada (v1.0.23):** la escucha continua usa siempre `Recognizer(model, 16000f)` en Modo Libre; el mapa expandido de comandos/jerga se consulta solo para coincidencia exacta del texto restante tras la palabra de activación exacta. La lista visible en «Ver gramática activa» es informativa y nunca se aplica como gramática restrictiva.
- Enfriamiento de 2 000 ms por acción para evitar ejecuciones duplicadas.
- Acciones: encender/apagar linterna (`CameraManager.setTorchMode`), llamar a un número (`ACTION_CALL`), abrir un contacto de WhatsApp (`ABRIR_CHAT_WHATSAPP`, visible como **Abrir contacto (WhatsApp)**), abrir una app por `packageName`, abrir páginas web/enlaces (`ABRIR_URL`), reproducir un MP3/WAV local (`MediaPlayer` con permiso persistente de `OpenDocument`), buscar música (`BUSCAR_MUSICA`), capturar pantalla, deslizar hacia abajo, hacer clic en un punto de la pantalla (`CLICK_PANTALLA`), temporizador flexible y macros/secuencias de varios pasos.
- **Abrir contacto (WhatsApp):** lanza `https://api.whatsapp.com/send?phone=<número>` con `setPackage("com.whatsapp")` y `FLAG_ACTIVITY_NEW_TASK`. Si el número ya incluye el código de país (`507` u otro, normalmente más de 8 dígitos) se conserva; si es un número local de 8 dígitos o menos se le antepone `507`. El servicio de escucha sigue funcionando con normalidad; no se pausa el micrófono.
- **Compatibilidad:** si una versión anterior guardó un comando con la acción `LLAMAR_WHATSAPP`, al cargarlo se trata automáticamente como `ABRIR_CHAT_WHATSAPP` sin borrarlo ni producir errores.
- **Selector de contactos:** en el diálogo de comando, para `LLAMAR_CONTACTO` y `ABRIR_CHAT_WHATSAPP` se mantiene el campo manual y se añade el botón **Elegir contacto**. Abre el selector nativo de teléfonos (`ACTION_PICK` sobre `CommonDataKinds.Phone.CONTENT_URI`), limpia espacios/guiones del número, lo rellena y muestra el nombre del contacto elegido.
- **Selector de aplicaciones:** para `ABRIR_APP` se mantiene el campo de `packageName` y se añade **Elegir aplicación**, que abre un diálogo con búsqueda y la lista alfabética de apps con `MAIN`/`LAUNCHER` (icono, nombre y `packageName`). Al tocar una app se rellena el paquete automáticamente. La visibilidad en Android 11+ se apoya en `<queries>` con el intent `MAIN`/`LAUNCHER`.
- **Llave de voz estable (3 textos × 2 repeticiones) y entrenamiento de palabra clave (v1.0.24):**
  - **Calibración 3×2:** el diálogo de **Grabar mi huella de voz (lectura guiada)** recorre 3 textos fonéticamente variados (comandos/tono normal, vocales/ritmo fluido, consonantes/volumen medio) y pide leer cada uno 2 veces (6 pasadas), mostrando `Texto X de 3 • Repetición Y de 2`, palabras iluminadas en verde neón `#00FF1A` con glow, progreso `X / Y palabras` y hasta 30 s por pasada.
  - **Anti-caída y múltiples centroides:** se descartan vectores `spk` vacíos y segmentos con menos de 3 palabras o menos de 900 ms de voz. Se guarda un centroide normalizado por texto (3) más el promedio global en `VoiceKeyRepository`. La validación en `onResult` calcula `cosineSimilarity` contra todos los vectores guardados y usa la máxima similitud (`maxSimilarity`).
  - **Umbral:** por defecto 0.45 (rango del deslizador 0.25–0.80), adecuado para comandos cortos en Android/Vosk.
  - **Entrenamiento guiado de palabra clave:** botón **🎯 Entrenar palabra clave (5 tomas)** debajo del campo de palabra de activación. Abre un modal negro + verde neón que pide repetir la palabra clave 5 veces (~2,5 s por toma) en Modo Libre; guarda la transcripción cruda normalizada de cada toma como variante exacta, evita duplicados, muestra chips verdes neón con `×` para borrar tomas raras y permite **Añadir otra toma**.
  - **Detección estricta:** si existen variantes entrenadas se usan solo esas como disparador exacto (`\b(variante1|variante2|...)\b`); si no hay, se usan los alias manuales. El reconocedor continuo sigue siempre en Modo Libre.
  - **Última frase detectada:** muestra siempre la frase cruda reconocida por Vosk y el porcentaje de similitud de la Llave de voz (`Similitud de voz (Llave de voz): X%`).
- **Modo Libre permanente, wake word exacta y teleprompter de calibración (v1.0.23):**
  - **Sin gramática forzada:** `VoiceListenerService` crea siempre `Recognizer(model, 16000f)` en Modo Libre (sin `grammarJson`) para la escucha continua en segundo plano. La lista de comandos y alias del `SlangDictionary` solo se usa para la búsqueda exacta del mapa expandido (`expandedMap[comandoRestante]`), nunca como gramática restrictiva de Vosk, eliminando el efecto «mono con máquina de escribir».
  - **Palabra de activación estricta:** el campo de la tarjeta **Exigir palabra de activación** admite alias exactos separados por coma (por defecto `jarvis, yarvis, yarbis`). En `onResult` (nunca en `onPartialResult`) se normaliza el texto y se buscan únicamente coincidencias exactas de palabra(s) completa(s), equivalentes a `\b(jarvis|yarvis|yarbis)\b`; se prohíben prefijos, subcadenas y fuzzy matching (`jabón`, `jacinto`, `jamás` se descartan al 100 %). Se recorta solo el texto posterior a la última aparición exacta y se busca coincidencia exacta en el mapa expandido; si no existe se muestra `Ignorado ('jarvis'): no existe el comando 've al punto'`.
  - **Doble filtro con la Llave de voz:** si la Llave de voz está activa y hay huella guardada, la similitud coseno debe cumplir el umbral antes de ejecutar. Si falla, se muestra `Ignorado ('jarvis'): no coincide tu voz (X%)`.
  - **Teleprompter de calibración guiada:** el botón **Grabar mi huella de voz (lectura guiada)** abre un diálogo con el texto guía fonéticamente variado. Las palabras se muestran en gris `#667068` y se iluminan en verde neón `#00FF1A` con un sutil glow conforme Vosk las reconoce por `onPartialResult`/`onResult`, con coincidencia secuencial, pequeño margen de tolerancia (hasta 2 palabras saltadas y distancia de edición 1 en palabras largas) y barra de progreso `X / Y palabras`. La calibración dura como máximo 30 s: guarda la huella promediada y normalizada si se completó el texto o se leyó al menos el 60 %; si se leyó menos, pide repetir la lectura sin guardar una huella deficiente.
- **Llave de voz offline (vosk-model-spk-0.4) y ENCENDER_PANTALLA (v1.0.21):**
  - **Modelo de locutor empaquetado:** el workflow descarga `vosk-model-spk-0.4` desde Alphacephei si no está en `app/src/main/assets/vosk-model-spk-0.4`, y `ModelInstaller` lo extrae a `filesDir/vosk-model-spk-0.4` junto al modelo de reconocimiento. Se carga una única instancia de `SpeakerModel` en `SpeakerModelHolder` y se reutiliza en el reconocimiento en vivo y en la calibración.
  - **UI en la pantalla principal:** tarjeta **Solo responder a mi voz (Llave de voz)** con interruptor persistente, botón **Grabar mi huella de voz (20 s)** con contador, barra de progreso y muestras capturadas, botón **Borrar huella de voz** y deslizador **Sensibilidad / Umbral de similitud** (0.40–0.85, por defecto 0.65). La calibración pausa la escucha si estaba activa, graba 20 s con `VoiceKeyCalibrator`, promedia todos los vectores `spk` válidos, los normaliza y los guarda como JSON en SharedPreferences, y reanuda la escucha al terminar.
  - **Validación en `onResult`:** con la Llave de voz activa y una huella guardada, `VoiceListenerService` extrae el vector `spk` del resultado JSON de Vosk y calcula la similitud por coseno frente al vector guardado. Si es menor al umbral, ignora el comando y muestra `Ignorado: no coincide tu voz (similitud: X%)` en **Última frase detectada**; si supera el umbral, ejecuta el comando y muestra `Voz verificada (similitud: X%)` en el feedback.
  - **ENCENDER_PANTALLA:** nueva acción de sistema que usa `PowerManager.newWakeLock(SCREEN_BRIGHT_WAKE_LOCK or ACQUIRE_CAUSES_WAKEUP or ON_AFTER_RELEASE, "AsistVoz::WakeScreen")` con `acquire(3000L)` (liberación automática a los 3 s). Añade permiso `WAKE_LOCK` y está disponible también en Panel, Probar y pasos de `MACRO`.
- **Centro de control táctil, burbuja flotante, gestos ampliados y bucles (v1.0.20):**
  - **Burbuja flotante (`FloatingButtonService`):** interruptor **Mostrar burbuja flotante** en la pantalla principal (requiere `SYSTEM_ALERT_WINDOW`; si falta se abre `Settings.ACTION_MANAGE_OVERLAY_PERMISSION`). Burbuja circular negra/verde neón de 52 dp, arrastrable y con imán a los bordes izquierdo/derecho. Al tocarla guarda el volumen actual de `STREAM_MUSIC`, lo silencia temporalmente, envía `ACTION_PUSH_TO_TALK` para limpiar el búfer de Vosk y escuchar en modo prioridad 5 s con borde verde pulsante y vibración; al ejecutar el comando o cumplirse los 5 s restaura el volumen original, vibra y vuelve a la escucha normal. Si hay un bucle activo, tocar la burbuja lo detiene al instante.
  - **Pestaña Panel (`LazyVerticalGrid` de 2 columnas):** tercera pestaña junto a Comandos y Diccionario con botones grandes negro grafito, borde y resplandor verde neón para ejecutar cualquier comando o macro con un toque. Nuevo campo `mostrarEnPanel` en `VoiceCommand` (activado por defecto y compatible con comandos/respaldos antiguos) con interruptor **Mostrar en el panel** en el diálogo de edición. En Comandos cada tarjeta añade el botón **Probar** (▶) para ejecutar al instante.
  - **Nuevos gestos:** `DESLIZAR_ARRIBA` (gesto vertical del 25 % al 75 % en el centro horizontal, ~300 ms), `DOBLE_CLICK_PANTALLA` (dos pulsaciones de 50 ms separadas ~100 ms) y `CLICK_MANTENIDO` (pulsación de 800 ms configurable entre 150 y 5000 ms). Los tres usan el mismo selector visual de mira verde neón de `ActionValueInput` tanto en comandos normales como en pasos de `MACRO`.
  - **Bucle por tiempo (`REPETIR`):** el diálogo de comando añade la sección **Repetir acción (bucle)** con duración total e intervalo en segundos y chips rápidos (15/30/60/120 s y 1/2/5/10 s). El comando guarda `repeatDurationSeconds` y `repeatIntervalSeconds`; `CommandExecutor` ejecuta la acción (o la secuencia completa si es `MACRO`) cada intervalo hasta completar la duración. Mientras dura, aparece el banner **Detener bucle** en la parte superior y tocar la burbuja flotante también cancela la corrutina al instante. Estado compartido por proceso mediante `CommandDispatcher` y `VoiceState.isRepeating`.
- **Selector de valor reutilizable en macros y BUSCAR_GRUPO_WHATSAPP (v1.0.19):**
  - **ActionValueInput compartido:** nueva función `ActionValueInput(action, value, onValueChange, error)` que concentra la entrada de valor de cada acción y se usa exactamente igual en el diálogo de comando normal y en cada paso de `MACRO`. Ambos formularios muestran así el selector nativo de contactos (`LLAMAR_CONTACTO`, `ABRIR_CHAT_WHATSAPP`, `MENSAJE_WHATSAPP`), el selector de apps instaladas (`ABRIR_APP`), el selector de archivo de audio (`REPRODUCIR_AUDIO`), los chips rápidos de tiempo de 1, 3, 5, 10, 15 y 30 min (`TEMPORIZADOR`), el botón **Elegir punto en pantalla** con overlay de mira verde neón (`CLICK_PANTALLA`) y los campos con pista de enlace (`https://music.youtube.com/...`, `https://chat.whatsapp.com/...`) para `ABRIR_URL` y `BUSCAR_MUSICA`.
  - **Respaldo y enlaces en BUSCAR_MUSICA:** si el valor de `BUSCAR_MUSICA` es un enlace (YouTube Music, YouTube, etc.), se abre directamente con `ACTION_VIEW`; si es texto, se mantiene la búsqueda `MEDIA_PLAY_FROM_SEARCH` con fallback a YouTube Music.
  - **Resúmenes legibles en pasos de MACRO:** cada tarjeta de paso muestra un resumen como `Abrir app: WhatsApp`, `Click en pantalla: 50%, 30%`, `Temporizador: 5 min`, `Buscar grupo WhatsApp: La Banda`, etc., y la tarjeta del comando MACRO usa los mismos resúmenes en lugar de solo títulos o códigos.
  - **BUSCAR_GRUPO_WHATSAPP:** nueva acción cuyo valor es el nombre exacto del grupo (ej. `La Banda`). Abre WhatsApp, espera ~1000 ms, busca y pulsa el botón de búsqueda (por contentDescription «Buscar»/«Search» o ID), escribe el nombre con `ACTION_SET_TEXT`, espera ~700 ms y hace `ACTION_CLICK` en el primer resultado cuyo texto coincida. Todo ocurre con `AsistVozAccessibilityService` (`canRetrieveWindowContent`, `flagReportViewIds` y `flagRetrieveInteractiveWindows`); si el servicio está apagado o no encuentra el botón/campo/resultado, muestra un Toast con el motivo. En una MACRO el paso espera a completar la búsqueda antes de continuar con la siguiente pausa.
- **Click sintético en pantalla y Abrir URL (v1.0.18):**
  - **CLICK_PANTALLA:** nueva acción de accesibilidad que guarda coordenadas relativas `x%,y%` (por ejemplo `0.50,0.85` para el centro horizontal y la parte inferior), independientes de la densidad de píxeles. `AsistVozAccessibilityService.performTap(xPercent, yPercent)` convierte los porcentajes con `resources.displayMetrics.widthPixels`/`heightPixels`, crea un `Path.moveTo(x, y)` y lanza un `GestureDescription.StrokeDescription(path, 0L, 50L)` con `dispatchGesture`. Si la accesibilidad no está activa al ejecutar, se muestra un Toast y se abren los ajustes de Accesibilidad (`Settings.ACTION_ACCESSIBILITY_SETTINGS`).
  - **Selector visual del punto (overlay):** en el diálogo de comando, al elegir **Click en pantalla** aparecen el botón **Elegir punto en pantalla** y dos campos opcionales **X (%)** e **Y (%)**. Si falta el permiso `SYSTEM_ALERT_WINDOW` se solicita con `Settings.ACTION_MANAGE_OVERLAY_PERMISSION`; con permiso se minimiza AsistVoz y `PointPickerOverlayService` muestra un overlay transparente a pantalla completa (`TYPE_APPLICATION_OVERLAY`) con una mira/círculo verde neón `#00FF1A` que se toca o arrastra, más los botones flotantes **Guardar punto** y **Cancelar**. Al guardar se cierra el overlay, vuelve AsistVoz y el diálogo se rellena automáticamente con `x%,y%` (por ejemplo `0.50,0.85`). También disponible en pasos `CLICK_PANTALLA` de una macro.
  - **ABRIR_URL:** abre páginas web y enlaces (por ejemplo YouTube Music) con `Intent(Intent.ACTION_VIEW, Uri.parse(url))` y `FLAG_ACTIVITY_NEW_TASK`. Si el valor no empieza por `http://` o `https://`, se antepone `https://` automáticamente antes de parsear. El editor muestra la pista `https://music.youtube.com/`.
  - **Macros con ambas acciones:** `CLICK_PANTALLA` y `ABRIR_URL` se pueden usar dentro de `MACRO` (por ejemplo: Paso 1 `ABRIR_URL` de YouTube Music → pausa de 2500 ms → Paso 2 `CLICK_PANTALLA` sobre el botón de Play/Aleatorio). Las pausas rápidas del editor de pasos ahora son 0, 500, 1000, 2000, 2500 y 3000 ms.
- **Exportar / Importar respaldo JSON y optimización de rendimiento (v1.0.17):**
  - **Respaldo JSON único:** `BackupRepository` serializa `{ "version": 1, "commands": [...], "slangDictionary": [...] }` con todos los comandos (incluidas macros) y todas las entradas/alias del diccionario. El menú de engranaje de la cabecera ofrece **Exportar respaldo** e **Importar respaldo** usando Storage Access Framework (`CreateDocument("application/json")` con `asistvoz_backup.json` y `OpenDocument()` con `arrayOf("application/json")`), sin permisos de almacenamiento.
  - **Importar:** al elegir el archivo se muestra un diálogo con el conteo y opciones **Combinar** (agrega solo comandos y entradas de jerga que no existan por id/frases/palabra) o **Reemplazar todo**. Guarda comandos y jerga en `SharedPreferences`, incrementa la revisión y envía una sola recarga (`GrammarRevision.bump` + `notifyGrammarChanged`) al servicio. Un Toast confirma cuántos comandos y alias se importaron/exportaron.
  - **Glow optimizado:** `Modifier.neonGlow` usa `drawWithCache` con capas precalculadas (sin `Paint`, `drawIntoCanvas` ni `setShadowLayer` ni `shadow()`), y el resplandor fuerte queda solo en la tarjeta principal **Escuchando** (y su botón circular) y el FAB **+**; chips, pestañas, chip de versión y tarjetas de ajustes mantienen borde verde neón sin glow costoso.
  - **UI fluida:** las actualizaciones de texto parcial (`onPartialResult`) se limitan a ~4 por segundo (`250 ms`) antes de tocar el `StateFlow`; `LazyColumn` mantiene `key = { it.id }` en comandos y diccionario.
  - **Segundo plano:** hilo `AsistVoz-Vosk` con `Process.THREAD_PRIORITY_BACKGROUND`; carga del modelo Vosk, `Recognizer`, lectura de SharedPreferences, expansión de jerga y serialización JSON en `Dispatchers.IO`; se garantiza una única instancia de `Model`/`SpeechService` liberando (`stop()`, `shutdown()`, `close()`) antes de recrear; la gramática no se reconstruye en cada `onResult`, solo al iniciar/recargar por cambios guardados.
- **Escucha rápida (Tile + notificación), wake word flexible, efectos de audio y Modo libre por defecto (v1.0.16):**
  - **Tile de Ajustes Rápidos:** nuevo `AsistVozTileService` registrado en el manifiesto para añadir AsistVoz al panel de HyperOS/Android. Al pulsarlo envía `ACTION_PUSH_TO_TALK` a `VoiceListenerService`.
  - **Botón «Escuchar ahora»** en la notificación persistente con la misma acción `ACTION_PUSH_TO_TALK`.
  - **`ACTION_PUSH_TO_TALK`:** si la escucha está activa, descarta por completo el búfer actual recreando en caliente `SpeechService` + `Recognizer` (nueva sesión limpia); si estaba apagada, arranca la escucha con búfer nuevo. Entra en **modo prioridad 5 s** con vibración corta al iniciar y al terminar: ignora `isMusicActive` y la palabra de activación, busca coincidencia exacta directa en el mapa de comandos + alias y, al ejecutar el comando o cumplirse los 5 s, vuelve automáticamente a la escucha continua normal con todos los filtros.
  - **Wake word flexible en escucha continua:** en `onResult` ya no se exige `startsWith(wakeWord)`; se busca la palabra de activación como palabra completa en cualquier parte de la frase (equivalente a `\b$wakeWord\b`) y se toma solo el texto posterior a la **última** aparición, normalizado, antes de buscar en el mapa exacto. Ejemplo: «bla bla telefono captura» → «captura». La gramática en modo restringido sigue anteponiendo la palabra de activación.
  - **Efectos de audio por hardware:** al crear `SpeechService` se obtiene el `audioSessionId` de su `AudioRecord` interno y se activan `NoiseSuppressor.create(sessionId)` y `AcousticEchoCanceler.create(sessionId)` si `isAvailable()` es true; se liberan al recrear o cerrar la sesión.
  - **Modo libre (sin gramática) por defecto:** `RecognitionModeRepository.isFreeMode` devuelve `true` cuando aún no hay preferencia guardada, para evitar que la gramática restringida fuerce ruido aleatorio hacia los comandos.
  - Se añadió permiso `VIBRATE` para las vibraciones cortas del modo rápido.
- **Protecciones anti-falsos positivos por audio de videos, palabra de activación y anti-rebote (v1.0.15):**
  - **Ignorar si hay video/música sonando:** interruptor persistente en la pantalla principal (activado por defecto) guardado en `RecognitionModeRepository`. Antes de ejecutar un comando, `VoiceListenerService` consulta `AudioManager.isMusicActive()`; si hay audio multimedia activo y el comando no es `MUSICA_PLAY_PAUSA`, `MUSICA_SIGUIENTE`, `MUSICA_ANTERIOR`, `SUBIR_VOLUMEN`, `BAJAR_VOLUMEN` o `MODO_SILENCIO`, no lo ejecuta y muestra en el subtítulo de **Última frase detectada**: `Ignorado: multimedia activa`.
  - **Palabra de activación opcional:** interruptor + campo editable (por defecto `telefono`, se guarda normalizado en SharedPreferences). Si está activo, `onResult` exige que la frase contenga esa palabra completa (v1.0.16 la busca en cualquier parte y usa el texto posterior a la última aparición; en v1.0.15 exigía el inicio), la quita y busca el resto en el mapa de comandos/alias; si no aparece, se descarta y se muestra `Ignorado: falta palabra de activación «…»`. En modo gramática, `buildGrammarFromLookup` / `buildGrammarPreview` anteponen la palabra de activación a cada frase expandida y el servicio recarga la gramática al cambiarla.
  - **Anti-rebote global de 1.5 s:** campo `lastExecutionTimeMs` en `VoiceListenerService`; se ignora cualquier comando ejecutado a menos de 1500 ms del último comando ejecutado, además del enfriamiento existente de 2 s por acción.
  - **Fuente de micrófono más limpia:** `SpeechService` de `vosk-android:0.3.75` solo expone `SpeechService(Recognizer, float)` y crea internamente su `AudioRecord` con `MediaRecorder.AudioSource.VOICE_RECOGNITION` (16 kHz mono PCM 16 bits), la fuente recomendada para voz con cancelación de eco; el servicio lo registra en Logcat (`SpeechService con AudioSource.VOICE_RECOGNITION interno de Vosk`). No existe API pública para sustituirla por `VOICE_COMMUNICATION` en esa versión del motor.
  - Los nuevos ajustes de la pantalla principal usan el tema Negro + Verde Neón con borde verde y glow cuando están activos.
- **Macros en secuencia, búsqueda de música, gestos de pantalla y temporizador flexible (v1.0.14):**
  - **BUSCAR_MUSICA:** nueva acción que lanza `Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)` con `SearchManager.QUERY` y `FLAG_ACTIVITY_NEW_TASK`; si ninguna app responde, abre el fallback `https://music.youtube.com/search?q=<búsqueda>` con `ACTION_VIEW`.
  - **CAPTURA_PANTALLA y DESLIZAR_ABAJO:** mediante `AsistVozAccessibilityService` (`GLOBAL_ACTION_TAKE_SCREENSHOT` con validación Android 9+ y `dispatchGesture` con un trazo vertical del 75 % al 25 % de la pantalla en ~300 ms). Si la accesibilidad no está activa, se muestra un Toast y se abren los ajustes de Accesibilidad. El servicio declara `canPerformGestures` y `canTakeScreenshot`.
  - **TEMPORIZADOR mejorado:** acepta minutos directos (`5` = 5 min), unidades explícitas (`5m`, `30s`) y valores antiguos en segundos (`300` = 5 min). El editor añade chips rápidos de 1, 3, 5, 10, 15 y 30 minutos. Se ejecuta `AlarmClock.ACTION_SET_TIMER` con `EXTRA_LENGTH` en segundos, `EXTRA_MESSAGE` («Temporizador 5 min») y `EXTRA_SKIP_UI = true`.
  - **MACRO / Secuencias:** nueva acción `MACRO` que guarda una lista JSON de `MacroStep(actionType, value, delayMs)` en `VoiceCommand.value`. En `CommandExecutor` se ejecuta una corrutina en `Dispatchers.Main` que recorre los pasos en orden llamando a `executeSingleAction(step.actionType, step.value)` con `delay(step.delayMs)` entre pasos y bloquea macros anidadas. El editor permite añadir, eliminar, subir/bajar pasos, elegir acción y valor y seleccionar pausas rápidas de 0, 500, 1000 o 2000 ms. La tarjeta del comando resume `Secuencia: X pasos (Paso 1: … → Paso 2: …)`.
- **Mapa centralizado de alias y coincidencia exacta estricta (v1.0.13):**
  - Nueva función única `buildExpandedCommandMap(commands, slangEntries)` que normaliza todo y construye `fraseNormalizada -> VoiceCommand` insertando cada frase original y todas las variantes con alias del SlangDictionary (palabra completa reemplazada por cada alias, incluidas `cueco → chueco`). Se usa para el `grammarJson` de Vosk y para la búsqueda exacta en `onResult`, tanto en modo gramática como en **Modo libre (sin gramática)**.
  - Se eliminaron los topes de alias por palabra, de variantes por frase y de total de frases que podían omitir un alias (por ejemplo si «chueco» quedaba después del alias 12); ahora el mapa y la gramática son completos.
  - `onResult` exige coincidencia exacta de toda la frase en el mapa (`expandedMap[textoNormalizado]`), sin búsqueda parcial; ignora cualquier texto con `[unk]` y descarta frases con más palabras que las frases de comando conocidas. Así una conversación larga que solo contiene «pausa» o «reproduce» no dispara nada.
  - Si `onResult` no encuentra coincidencia, la tarjeta **Última frase detectada** muestra en gris `Sin comando para: 'textoNormalizado'` y se registra en Logcat con etiqueta `AsistVoz`.
- **Alias completos, resplandor neón real e ícono con halo (v1.0.12):**
  - **Mapeo de alias corregido:** se eliminó el tope global de 400 frases que podía dejar variantes de jerga fuera del mapa `expandedPhrase -> VoiceCommand`. Ahora todos los comandos y todas sus variantes (por ejemplo `cueco → chueco`) están tanto en el mapa de búsqueda como en la gramática JSON, y se usan igual en modo gramática y en **Modo libre (sin gramática)**. Al dispararse por alias se registra en Logcat (`Alias aplicado`) y se muestra `"chueco" → ejecutó "cueco"` en el aviso verde y en **Última frase detectada**.
  - **Glow neón real:** nuevo modificador `Modifier.neonGlow` (`drawBehind` + `drawIntoCanvas` con `setShadowLayer` en #00FF1A alpha 0.6 y radio 16–24 dp, más capas de luz con caída radial). Se aplica al borde de la tarjeta **Escuchando**, al anillo del botón de detener, al chip de versión, a la pestaña activa (Comandos / Diccionario) y al botón flotante **+**.
  - **Ícono con halo:** `ic_launcher_foreground.xml` añade dos halos radiales verdes (#8000FF1A → #0000FF1A) detrás del micrófono, mantiene el micrófono en #00FF1A nítido y añade un brillo interno #B3FFB8 en la cápsula superior sobre fondo negro puro.
- **Tema Negro + Verde Neón, falsos positivos y diccionario verificable (v1.0.11):**
  - Paleta Material 3 negro puro (#000000), tarjetas grafito (#0D110E) con bordes sutiles y acento verde neón (#00FF1A). El botón «Escuchando» usa fondo #0B120C, borde y resplandor verde neón; el chip de versión tiene borde fino verde; la pestaña activa y el FAB usan relleno verde con texto/ícono negro. El ícono adaptativo pasa a fondo negro y micrófono verde neón.
  - Las acciones solo se ejecutan en `onResult` (resultado final tras silencio), nunca en `onPartialResult` ni en `onFinalResult`; coincidencia exacta normalizada contra el mapa expandido, sin `contains`. Se ignoran `[unk]` y textos demasiado cortos.
  - **Modo libre (sin gramática)** queda como preferencia persistente normal en SharedPreferences para escuchar sin forzar las palabras a la lista de comandos.
  - **Grabación de alias:** se detiene automáticamente a los 2 s o con el botón **Detener**, colapsa repeticiones consecutivas y el texto capturado aparece en el campo editable **Alias (editable)** antes de añadirlo.
  - Las tarjetas de comando muestran **Alias activos: "frase expandida 1", "frase expandida 2"** cuando el diccionario de jerga aplica a sus frases.
  - La tarjeta de última frase muestra la traducción usada, por ejemplo `"chueco" → ejecutó "llama al mas cueco"`.
- **Modo libre de diagnóstico y sin caché de gramática (v1.0.10):**
  - Se eliminó el respaldo en memoria de la gramática anterior: cada creación del `Recognizer` usa directamente el JSON reconstruido desde SharedPreferences + diccionario de jerga en ese instante. Si falla la creación con la gramática nueva se informa el error y no se vuelve a la gramática vieja.
  - Nuevo interruptor **Modo libre (sin gramática)** en la pantalla principal: guarda la preferencia en `RecognitionModeRepository`, recarga el servicio y crea `Recognizer(model, 16000f)` sin `grammarJson` para comprobar rápidamente si Vosk reconoce «siguiente», «atrás» o alias como «chueco» sin la restricción de gramática.
  - El modo activo se indica en la tarjeta de última frase y en el diálogo **Ver gramática activa**; también se registra en Logcat con etiqueta `AsistVoz`.
- **Recarga real de Vosk y visor de gramática (v1.0.9):**
  - `VoiceListenerService` usa ahora `SpeechService` + `RecognitionListener` de Vosk (`onPartialResult`, `onResult`, `onFinalResult`). Al iniciar y en cada `ACTION_RELOAD_GRAMMAR` lee desde cero `CommandRepository` y `SlangDictionaryRepository` (SharedPreferences) y construye de nuevo el mapa expandido y el JSON de gramática.
  - Para recargar de verdad, detiene y libera por completo el `SpeechService` anterior (`stop()` y `shutdown()`), cierra su `Recognizer` y crea una instancia nueva `Recognizer(model, 16000f, grammarJson)` + `SpeechService`. Los callbacks tardíos del reconocedor anterior se ignoran por generación.
  - La comparación de comandos se hace solo con `onResult`/`onFinalResult` contra el mapa expandido con jerga; `onPartialResult` solo actualiza la última frase mostrada.
  - Cada carga registra `Log.d("AsistVoz", "Gramática cargada: $grammarJson")` y la pantalla principal incluye **Ver gramática activa**, un diálogo con la lista exacta de frases (incluidos comandos nuevos y alias expandidos).
  - Cada guardado o borrado de comando/jerga sigue enviando `ACTION_RELOAD_GRAMMAR` y actualizando la revisión persistente que el servicio vigila cada segundo.
- **Recarga de gramática y depuración (v1.0.8):**
  - Cada vez que se guarda, edita o elimina un comando o una entrada del diccionario de jerga se guarda con `commit()` y se envía explícitamente `ACTION_RELOAD_GRAMMAR` a `VoiceListenerService`, que recrea el `Recognizer` con la gramática nueva. Además se incrementa una revisión persistente (`GrammarRevision`) que el servicio comprueba en caliente, de modo que la recarga no se pierde aunque el intent no llegue o el servicio esté en otra instancia.
  - El servicio lee siempre comandos y jerga frescos desde SharedPreferences, nunca de una copia en memoria.
  - `TextNormalizer` pasa a normalizar a ASCII: minúsculas, sin tildes ni diéresis (`ñ` → `n`, `ü` → `u`), sin puntuación y con espacios simples, para que coincida con el vocabulario del modelo pequeño de Vosk.
  - La gramática expandida por jerga se usa tanto en el JSON de Vosk como en el mapa de búsqueda de comandos (por ejemplo, `apagate xuxa` + `xuxa → chucha, sucha` genera `apagate chucha` y `apagate sucha`).
  - Al grabar cómo lo escucha Vosk desde el diccionario se detiene por completo el servicio de fondo y se espera a que libere el micrófono antes de abrir el reconocedor libre; al terminar se reanuda la escucha con la gramática actualizada.
  - La tarjeta «Última frase detectada» muestra debajo **Gramática activa: X frases | Y alias** y deja visible `[unk]` cuando Vosk oye voz pero no coincide con ninguna frase.
- **Controles de sistema, audio, música, temporizador y mensajes (v1.0.7):**
  - `BLOQUEAR_PANTALLA` y `MENU_APAGADO` mediante `AsistVozAccessibilityService` (`GLOBAL_ACTION_LOCK_SCREEN` y `GLOBAL_ACTION_POWER_DIALOG`). Si el servicio no está activo, se muestra un aviso y se abren los ajustes de Accesibilidad. En la pantalla principal aparece el botón **Activar accesibilidad** mientras no esté habilitado.
  - `MODO_SILENCIO`, `MODO_VIBRAR`, `MODO_NORMAL`, `SUBIR_VOLUMEN` y `BAJAR_VOLUMEN` con `AudioManager`. El modo silencio comprueba el acceso a «No molestar» y redirige a sus ajustes si falta.
  - `MUSICA_ANTERIOR`, `MUSICA_PLAY_PAUSA` y `MUSICA_SIGUIENTE` con `dispatchMediaKeyEvent` (`ACTION_DOWN` + `ACTION_UP`).
  - `TEMPORIZADOR` acepta minutos directos o unidades (`5`, `5m`, `30s`, `300`) y `ALARMA` (`HH:mm` en `valor`) con `AlarmClock.ACTION_SET_TIMER` / `ACTION_SET_ALARM` y `EXTRA_SKIP_UI = true`.
  - `MENSAJE_WHATSAPP` con `valor` en formato `numero|mensaje`, abriendo `https://api.whatsapp.com/send?phone=...&text=...`; el editor muestra el selector de contacto y el campo opcional **Mensaje preescrito**.
  - El selector de acciones del editor está agrupado por categorías (Llamadas y WhatsApp, Linterna, Apps y multimedia, Sonido y música, Temporizador y alarma, Sistema y pantalla).
- Extracción del modelo Vosk desde `assets/model-es` a `filesDir/model-es` en el primer arranque, con estado de carga en pantalla.
- Comandos personalizados guardados con `SharedPreferences` + JSON (sin base de datos ni kapt/KSP).
- **Diccionario global de jerga / alias fonéticos** (`SharedPreferences` + JSON):
  - Pestaña **Diccionario** en la pantalla principal para añadir, editar y eliminar entradas `SlangEntry(id, word, aliases)`.
  - Botón **🎙️ Grabar cómo lo escucha Vosk**: pausa la escucha, abre un `Recognizer(model, 16000f)` en modo libre durante 2 s (o hasta pulsa **Detener**), captura la transcripción, colapsa repeticiones y la coloca en el campo editable antes de guardarla. También permite añadir o quitar alias a mano.
  - Expansión automática de la gramática: si una palabra de una frase coincide con una entrada, se generan todas las combinaciones con sus alias (producto cartesiano si hay varias) apuntando al comando original. Sin topes de alias ni de frases para no perder ningún alias. Al guardar cambios se recarga la gramática en caliente.
- Autoactualizador integrado: consulta `https://api.github.com/repos/angelrosariobv-cpu/AsistVoz/releases/latest`, compara la versión, descarga el APK con barra de progreso y abre el instalador mediante `FileProvider`.
- Tema oscuro Material 3, botón central de escucha con estados **Escuchando / Detenido / Cargando modelo**, tarjeta de última frase detectada (con **Gramática activa: X frases | Y alias** y `[unk]` visible), aviso de optimización de batería y versión visible.

## Comandos precargados

En el primer inicio se crean dos comandos:

| Frase principal | Acción | Sinónimos incluidos |
| --- | --- | --- |
| `cell proyectate` | Encender linterna | `cel proyectate`, `cel proyecta`, `cell proyecta` |
| `apagate` | Apagar linterna | `apaga` |

> Nota: el vocabulario del modelo pequeño de español no contiene `proyectate` ni `apagate` como palabras sueltas, y Vosk ignora las palabras desconocidas de una gramática. Por eso los comandos de ejemplo incluyen variantes que sí existen en el vocabulario y que Vosk devuelve al pronunciar esas mismas frases (`cel proyecta`, `apaga`). Para tus propios comandos usa palabras claras del español; `TextNormalizer` pasa todo a minúsculas ASCII sin tildes, diéresis ni puntuación (`ñ` → `n`, `ü` → `u`), que es como Vosk guarda su vocabulario.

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

- `RECORD_AUDIO`: reconocimiento de voz y calibración de la huella de voz (20 s).
- `WAKE_LOCK`: encender la pantalla temporalmente con `ENCENDER_PANTALLA`.
- `POST_NOTIFICATIONS` (Android 13+): notificación del servicio.
- `FOREGROUND_SERVICE` y `FOREGROUND_SERVICE_MICROPHONE`: servicio en primer plano con micrófono (Android 14).
- `CALL_PHONE`: realizar llamadas normales; si se deniega, el comando abre el marcador.
- `com.android.alarm.permission.SET_ALARM`: crear temporizadores y alarmas rápidas con la app de reloj del sistema.
- `ACCESS_NOTIFICATION_POLICY`: declarar acceso a «No molestar» para poder activar el modo silencio (el usuario lo concede en los ajustes que abre la app).
- `SYSTEM_ALERT_WINDOW`: permiso declarado para mostrar avisos, abrir WhatsApp desde el servicio en segundo plano, mostrar el overlay transparente con la mira para elegir un punto de pantalla (`CLICK_PANTALLA`, `DOBLE_CLICK_PANTALLA`, `CLICK_MANTENIDO`) y la burbuja flotante verde neón (`FloatingButtonService`).
- Servicio `AsistVozAccessibilityService` con `BIND_ACCESSIBILITY_SERVICE`: ejecuta acciones globales (bloquear pantalla, menú de apagado, captura de pantalla), gestos de deslizar hacia abajo, clic sintético en coordenadas (`CLICK_PANTALLA`) y la búsqueda de grupos en WhatsApp (`BUSCAR_GRUPO_WHATSAPP`). Para esta última el servicio declara `canRetrieveWindowContent`, `flagReportViewIds` y `flagRetrieveInteractiveWindows`, y solo inspecciona la ventana de WhatsApp durante la búsqueda; no almacena contenido. Se activa manualmente en Accesibilidad; en Android 13+ los APK instalados fuera de Play Store pueden requerir permitir «Ajustes restringidos». Tras actualizar a v1.0.19 puede ser necesario desactivar y volver a activar el servicio para conceder la nueva capacidad de lectura de ventana.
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
