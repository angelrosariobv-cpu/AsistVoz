package com.asistvoz.app.ui

import android.Manifest
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.asistvoz.app.BuildConfig
import com.asistvoz.app.accessibility.AsistVozAccessibilityService
import com.asistvoz.app.audio.FreeRecognizerRecorder
import com.asistvoz.app.audio.ModelInstaller
import com.asistvoz.app.audio.VoiceListenerService
import com.asistvoz.app.audio.VoiceState
import com.asistvoz.app.audio.VoiceStateStore
import com.asistvoz.app.data.CommandRepository
import com.asistvoz.app.data.RecognitionModeRepository
import com.asistvoz.app.data.SlangDictionaryRepository
import com.asistvoz.app.data.SlangEntry
import com.asistvoz.app.data.TextNormalizer
import com.asistvoz.app.data.VoiceCommand
import com.asistvoz.app.data.buildGrammarPreview
import com.asistvoz.app.update.AppUpdater
import com.asistvoz.app.update.UpdateCheckResult
import com.asistvoz.app.update.UpdateInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharedFlow as FlowSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

data class ModelPrepState(
    val isPreparing: Boolean = true,
    val isReady: Boolean = false,
    val error: String? = null
)

data class UpdateUiState(
    val info: UpdateInfo? = null,
    val isChecking: Boolean = false,
    val isDownloading: Boolean = false,
    val progress: Float? = null,
    val downloadedApk: File? = null,
    val awaitingPermission: Boolean = false,
    val error: String? = null
)

/** Estado de la grabación libre de un alias fonético con Vosk. */
sealed interface AliasCaptureState {
    data object Idle : AliasCaptureState
    data object Preparing : AliasCaptureState
    data class Recording(val progress: Float) : AliasCaptureState
    data class Success(val alias: String) : AliasCaptureState
    data class Error(val message: String) : AliasCaptureState
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app: Application
        get() = getApplication()

    // ---------- Estado de escucha (compartido con el servicio) ----------
    val voiceState: StateFlow<VoiceState> = VoiceStateStore.state

    // ---------- Modelo de voz ----------
    private val _modelState = MutableStateFlow(ModelPrepState())
    val modelState: StateFlow<ModelPrepState> = _modelState.asStateFlow()
    private var modelJob: Job? = null

    // ---------- Comandos ----------
    private val _commands = MutableStateFlow<List<VoiceCommand>>(emptyList())
    val commands: StateFlow<List<VoiceCommand>> = _commands.asStateFlow()

    // ---------- Diccionario de jerga / alias fonéticos ----------
    private val _slangEntries = MutableStateFlow(SlangDictionaryRepository.loadEntries(app))
    val slangEntries: StateFlow<List<SlangEntry>> = _slangEntries.asStateFlow()

    private val _aliasCaptureState = MutableStateFlow<AliasCaptureState>(AliasCaptureState.Idle)
    val aliasCaptureState: StateFlow<AliasCaptureState> = _aliasCaptureState.asStateFlow()
    private var aliasCaptureJob: Job? = null
    private val aliasCaptureStop = AtomicBoolean(false)

    // ---------- Autoactualización ----------
    private val _updateState = MutableStateFlow(UpdateUiState())
    val updateState: StateFlow<UpdateUiState> = _updateState.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val _openInstallSettings = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val openInstallSettings: SharedFlow<Unit> = _openInstallSettings.asSharedFlow()

    // ---------- Battery optimization y accesibilidad ----------
    private val _ignoringBatteryOptimizations = MutableStateFlow(false)
    val ignoringBatteryOptimizations: StateFlow<Boolean> = _ignoringBatteryOptimizations.asStateFlow()

    private val _accessibilityEnabled = MutableStateFlow(false)
    val accessibilityEnabled: StateFlow<Boolean> = _accessibilityEnabled.asStateFlow()

    // ---------- Modo libre de diagnóstico ----------
    private val _freeMode = MutableStateFlow(RecognitionModeRepository.isFreeMode(app))
    val freeMode: StateFlow<Boolean> = _freeMode.asStateFlow()

    // ---------- Filtros anti-falsos positivos ----------
    private val _ignoreMultimedia =
        MutableStateFlow(RecognitionModeRepository.isIgnoreMultimedia(app))
    val ignoreMultimedia: StateFlow<Boolean> = _ignoreMultimedia.asStateFlow()

    private val _wakeWordEnabled =
        MutableStateFlow(RecognitionModeRepository.isWakeWordEnabled(app))
    val wakeWordEnabled: StateFlow<Boolean> = _wakeWordEnabled.asStateFlow()

    private val _wakeWord = MutableStateFlow(RecognitionModeRepository.wakeWord(app))
    val wakeWord: StateFlow<String> = _wakeWord.asStateFlow()

    init {
        _commands.value = CommandRepository.loadCommands(app)
        refreshGrammarStats()
        refreshBatteryOptimization()
        refreshAccessibilityStatus()
        prepareModel()
        // Comprobación silenciosa al abrir la app.
        checkForUpdates(manual = false)
    }

    fun showMessage(text: String) {
        _messages.tryEmit(text)
    }

    // ======================= Modelo de voz =======================

    fun prepareModel() {
        if (modelJob?.isActive == true) return
        _modelState.value = ModelPrepState(isPreparing = true, isReady = false, error = null)
        modelJob = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { ModelInstaller.extractIfNeeded(app) }
            }
            result.onSuccess {
                _modelState.value = ModelPrepState(isPreparing = false, isReady = true, error = null)
            }.onFailure { error ->
                _modelState.value = ModelPrepState(
                    isPreparing = false,
                    isReady = false,
                    error = error.message?.takeIf { it.isNotBlank() }
                        ?: "No se pudo preparar el modelo de voz."
                )
            }
        }
    }

    fun retryPrepareModel() {
        if (!VoiceStateStore.state.value.isPreparingModel) {
            prepareModel()
        }
    }

    // ======================= Escucha =======================

    /** Llamar solo cuando el modelo y el permiso de micrófono estén listos. */
    fun startListening() {
        if (!_modelState.value.isReady) {
            showMessage("El modelo de voz aún no está listo.")
            return
        }
        try {
            VoiceStateStore.setLoading()
            val intent = Intent(app, VoiceListenerService::class.java)
                .setAction(VoiceListenerService.ACTION_START)
            ContextCompat.startForegroundService(app, intent)
        } catch (e: Exception) {
            VoiceStateStore.setError(
                "No se pudo iniciar el servicio de escucha: ${e.message ?: "error desconocido"}"
            )
        }
    }

    fun stopListening() {
        val wasActive = VoiceStateStore.state.value.isActive ||
            VoiceListenerService.isSessionRunning()
        VoiceStateStore.setStopped()
        if (wasActive) {
            val stopIntent = Intent(app, VoiceListenerService::class.java)
                .setAction(VoiceListenerService.ACTION_STOP)
            runCatching { app.startService(stopIntent) }
                .onFailure {
                    // Si el arranque del intent está restringido, detener el
                    // servicio directamente también libera el micrófono.
                    runCatching {
                        app.stopService(Intent(app, VoiceListenerService::class.java))
                    }
                }
        }
    }

    private fun refreshGrammarStats() {
        val wakeWord = if (_wakeWordEnabled.value) _wakeWord.value else ""
        val preview = buildGrammarPreview(_commands.value, _slangEntries.value, wakeWord)
        VoiceStateStore.setActiveGrammar(preview.grammarJson, preview.stats, _freeMode.value)
    }

    fun setFreeMode(enabled: Boolean) {
        _freeMode.value = RecognitionModeRepository.setFreeMode(app, enabled)
        refreshGrammarStats()
        showMessage(
            if (enabled) {
                "Modo libre activado: Vosk escuchará sin gramática restringida."
            } else {
                "Modo libre desactivado: se usará la gramática de tus comandos."
            }
        )
    }

    fun setIgnoreMultimedia(enabled: Boolean) {
        _ignoreMultimedia.value = RecognitionModeRepository.setIgnoreMultimedia(app, enabled)
        showMessage(
            if (enabled) {
                "Filtro activado: se ignorarán comandos mientras haya video o música sonando."
            } else {
                "Filtro desactivado: los comandos se ejecutarán aunque haya audio multimedia."
            }
        )
    }

    fun setWakeWordEnabled(enabled: Boolean) {
        _wakeWordEnabled.value = RecognitionModeRepository.setWakeWordEnabled(app, enabled)
        refreshGrammarStats()
        showMessage(
            if (enabled) {
                "Palabra de activación activada: «${_wakeWord.value}»."
            } else {
                "Palabra de activación desactivada."
            }
        )
    }

    /** Guarda la palabra normalizada y recarga la gramática con el prefijo. */
    fun setWakeWord(raw: String) {
        val preview = TextNormalizer.normalizePhrase(raw)
            .ifEmpty { RecognitionModeRepository.DEFAULT_WAKE_WORD }
        if (preview == _wakeWord.value) return
        _wakeWord.value = RecognitionModeRepository.setWakeWord(app, raw)
        refreshGrammarStats()
        if (_wakeWordEnabled.value) {
            showMessage("Palabra de activación guardada: «${_wakeWord.value}».")
        }
    }

    // ======================= Comandos =======================

    fun saveCommand(command: VoiceCommand) {
        val current = _commands.value
        val exists = current.any { it.id == command.id }
        val updated = if (exists) {
            current.map { if (it.id == command.id) command else it }
        } else {
            current + command
        }
        _commands.value = updated
        CommandRepository.saveCommands(app, updated)
        refreshGrammarStats()
        showMessage(if (exists) "Comando actualizado." else "Comando guardado.")
    }

    fun deleteCommand(id: String) {
        val updated = _commands.value.filterNot { it.id == id }
        _commands.value = updated
        CommandRepository.saveCommands(app, updated)
        refreshGrammarStats()
        showMessage("Comando eliminado.")
    }

    // ======================= Diccionario de jerga =======================

    fun saveSlangEntry(entry: SlangEntry) {
        val current = _slangEntries.value
        val exists = current.any { it.id == entry.id }
        val updated = if (exists) {
            current.map { if (it.id == entry.id) entry else it }
        } else {
            current + entry
        }
        _slangEntries.value = SlangDictionaryRepository.saveEntries(app, updated)
        refreshGrammarStats()
        showMessage(if (exists) "Entrada de jerga actualizada." else "Entrada de jerga guardada.")
    }

    fun deleteSlangEntry(id: String) {
        val current = _slangEntries.value
        if (current.none { it.id == id }) return
        _slangEntries.value = SlangDictionaryRepository.saveEntries(
            app,
            current.filterNot { it.id == id }
        )
        refreshGrammarStats()
        showMessage("Entrada de jerga eliminada.")
    }

    /**
     * Pausa temporalmente la escucha (si estaba activa), abre un Recognizer
     * de Vosk en modo libre durante 2 s (o hasta pulsar Detener), captura la
     * transcripción y la devuelve como AliasCaptureState.Success. Después
     * reanuda la escucha si estaba activa.
     */
    fun captureSlangAlias() {
        if (aliasCaptureJob?.isActive == true) return
        aliasCaptureJob = viewModelScope.launch {
            _aliasCaptureState.value = AliasCaptureState.Preparing
            aliasCaptureStop.set(false)
            var pausedService = false
            val wasListening = VoiceStateStore.state.value.isActive ||
                VoiceListenerService.isSessionRunning()

            try {
                if (ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    _aliasCaptureState.value = AliasCaptureState.Error(
                        "Se necesita el permiso de micrófono para grabar la pronunciación."
                    )
                    return@launch
                }
                if (!_modelState.value.isReady) {
                    _aliasCaptureState.value = AliasCaptureState.Error(
                        "El modelo de voz aún no está listo. Espera a que termine de cargarse."
                    )
                    return@launch
                }

                if (wasListening) {
                    pausedService = true
                    stopListening()
                    val deadline = SystemClock.elapsedRealtime() + 5000L
                    while (VoiceListenerService.isSessionRunning() &&
                        SystemClock.elapsedRealtime() < deadline
                    ) {
                        delay(50)
                    }
                    if (VoiceListenerService.isSessionRunning()) {
                        _aliasCaptureState.value = AliasCaptureState.Error(
                            "No se pudo pausar la escucha. Inténtalo de nuevo."
                        )
                        return@launch
                    }
                    // Margen para que el AudioRecord del servicio termine de liberarse.
                    delay(150)
                }

                _aliasCaptureState.value = AliasCaptureState.Recording(0f)
                val alias = FreeRecognizerRecorder.capture(
                    context = app,
                    durationMs = 2000L,
                    stopRequested = { aliasCaptureStop.get() }
                ) { progress ->
                    _aliasCaptureState.value = AliasCaptureState.Recording(
                        progress.coerceIn(0f, 1f)
                    )
                }
                _aliasCaptureState.value = if (alias.isBlank()) {
                    AliasCaptureState.Error(
                        "Vosk no reconoció ninguna palabra. Inténtalo de nuevo hablando claro."
                    )
                } else {
                    AliasCaptureState.Success(alias)
                }
            } catch (e: CancellationException) {
                _aliasCaptureState.value = AliasCaptureState.Idle
                throw e
            } catch (e: Exception) {
                _aliasCaptureState.value = AliasCaptureState.Error(
                    e.message?.takeIf { it.isNotBlank() }
                        ?: "No se pudo grabar la pronunciación con Vosk."
                )
            } finally {
                if (pausedService) {
                    // Reanuda la escucha; al arrancar de nuevo lee siempre los
                    // comandos y la jerga frescos desde SharedPreferences.
                    startListening()
                }
            }
        }
    }

    /** Detiene la grabación libre actual y conserva lo capturado hasta ese momento. */
    fun stopAliasCapture() {
        aliasCaptureStop.set(true)
    }

    /** Cancela una captura en curso o descarta su resultado. */
    fun resetAliasCapture() {
        aliasCaptureStop.set(false)
        aliasCaptureJob?.cancel()
        _aliasCaptureState.value = AliasCaptureState.Idle
    }

    // ======================= Batería =======================

    private fun isIgnoringBatteryOptimizations(): Boolean {
        val powerManager = app.getSystemService(Context.POWER_SERVICE) as? PowerManager
            ?: return false
        return powerManager.isIgnoringBatteryOptimizations(app.packageName)
    }

    fun refreshBatteryOptimization() {
        _ignoringBatteryOptimizations.value = isIgnoringBatteryOptimizations()
    }

    fun refreshAccessibilityStatus() {
        _accessibilityEnabled.value = AsistVozAccessibilityService.isServiceEnabled(app)
    }

    fun openAccessibilitySettings() {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { app.startActivity(intent) }
            .onFailure { showMessage("No se pudieron abrir los ajustes de accesibilidad.") }
    }

    fun requestIgnoreBatteryOptimizations() {
        if (isIgnoringBatteryOptimizations()) {
            refreshBatteryOptimization()
            showMessage("AsistVoz ya está exento de la optimización de batería.")
            return
        }
        val requestIntent = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${app.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        val launched = try {
            app.startActivity(requestIntent)
            true
        } catch (e: ActivityNotFoundException) {
            false
        } catch (e: SecurityException) {
            false
        }

        if (!launched) {
            val fallback = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val fallbackLaunched = runCatching { app.startActivity(fallback) }.isSuccess
            if (!fallbackLaunched) {
                showMessage("No se pudo abrir los ajustes de batería en este dispositivo.")
            }
        }
    }

    // ======================= Autoactualización =======================

    fun checkForUpdates(manual: Boolean) {
        if (_updateState.value.isChecking) return
        _updateState.update { it.copy(isChecking = true) }
        viewModelScope.launch {
            when (val result = AppUpdater.checkForUpdate(BuildConfig.VERSION_NAME)) {
                is UpdateCheckResult.Available -> {
                    _updateState.update {
                        it.copy(
                            isChecking = false,
                            info = result.info,
                            error = null,
                            progress = null,
                            downloadedApk = null,
                            awaitingPermission = false
                        )
                    }
                }

                UpdateCheckResult.UpToDate -> {
                    _updateState.update { it.copy(isChecking = false) }
                    if (manual) {
                        showMessage("Estás en la última versión (v${BuildConfig.VERSION_NAME}).")
                    }
                }

                is UpdateCheckResult.Failure -> {
                    _updateState.update { it.copy(isChecking = false) }
                    if (manual) showMessage(result.message)
                }
            }
        }
    }

    fun dismissUpdateDialog() {
        if (_updateState.value.isDownloading) return
        _updateState.update {
            it.copy(
                info = null,
                error = null,
                progress = null,
                downloadedApk = null,
                awaitingPermission = false
            )
        }
    }

    fun downloadUpdate() {
        val info = _updateState.value.info ?: return
        if (_updateState.value.isDownloading) return
        _updateState.update {
            it.copy(
                isDownloading = true,
                progress = null,
                error = null,
                downloadedApk = null,
                awaitingPermission = false
            )
        }
        viewModelScope.launch {
            try {
                val file = AppUpdater.downloadApk(app, info) { progress ->
                    _updateState.update { it.copy(progress = progress) }
                }
                _updateState.update {
                    it.copy(isDownloading = false, progress = 1f, downloadedApk = file)
                }
                installDownloadedUpdate()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _updateState.update {
                    it.copy(
                        isDownloading = false,
                        progress = null,
                        awaitingPermission = false,
                        error = "No se pudo descargar la actualización: " +
                            (e.message?.takeIf { msg -> msg.isNotBlank() } ?: "error de red")
                    )
                }
            }
        }
    }

    /** Abre el instalador, pidiendo antes el permiso de apps desconocidas si falta. */
    fun installDownloadedUpdate() {
        val state = _updateState.value
        val apk = state.downloadedApk ?: return
        if (state.isDownloading) return

        if (!AppUpdater.canInstallPackages(app)) {
            _updateState.update {
                it.copy(
                    awaitingPermission = true,
                    error = "Android necesita tu permiso para instalar apps desconocidas. " +
                        "Actívalo para AsistVoz y vuelve atrás."
                )
            }
            _openInstallSettings.tryEmit(Unit)
            return
        }

        try {
            AppUpdater.installApk(app, apk)
            _updateState.update {
                it.copy(
                    info = null,
                    downloadedApk = null,
                    progress = null,
                    awaitingPermission = false,
                    error = null
                )
            }
        } catch (e: Exception) {
            _updateState.update {
                it.copy(
                    awaitingPermission = false,
                    error = "No se pudo abrir el instalador: " +
                        (e.message?.takeIf { msg -> msg.isNotBlank() } ?: "error desconocido")
                )
            }
        }
    }

    /** Se llama al volver de la pantalla de permisos de apps desconocidas. */
    fun onInstallPermissionResult() {
        if (_updateState.value.downloadedApk == null) {
            _updateState.update { it.copy(awaitingPermission = false) }
            return
        }
        if (AppUpdater.canInstallPackages(app)) {
            installDownloadedUpdate()
        } else {
            _updateState.update {
                it.copy(
                    awaitingPermission = false,
                    error = "No se concedió el permiso para instalar apps desconocidas. " +
                        "Pulsa «Instalar actualización» para reintentarlo."
                )
            }
        }
    }

    fun onInstallSettingsLaunchFailed(detail: String?) {
        _updateState.update {
            it.copy(
                awaitingPermission = false,
                error = "No se pudo abrir el ajuste de instalación de apps desconocidas" +
                    (detail?.let { d -> ": $d" } ?: ".")
            )
        }
    }
}
