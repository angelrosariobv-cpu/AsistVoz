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
import com.asistvoz.app.audio.AudioImporter
import com.asistvoz.app.audio.CommandDispatcher
import com.asistvoz.app.audio.FreeRecognizerRecorder
import com.asistvoz.app.audio.KeywordTemplateCalibrator
import com.asistvoz.app.audio.ModelInstaller
import com.asistvoz.app.audio.SherpaVoiceKey
import com.asistvoz.app.audio.SherpaVoiceKeyCalibrator
import com.asistvoz.app.audio.VoiceKeyCalibrator
import com.asistvoz.app.audio.VoiceListenerService
import com.asistvoz.app.audio.VoiceState
import com.asistvoz.app.audio.VoiceStateStore
import com.asistvoz.app.overlay.FloatingButtonService
import com.asistvoz.app.data.ActionType
import com.asistvoz.app.data.BackupData
import com.asistvoz.app.data.BackupRepository
import com.asistvoz.app.data.CommandRepository
import com.asistvoz.app.data.CountryCodeRepository
import com.asistvoz.app.data.GrammarRevision
import com.asistvoz.app.data.ImportMode
import com.asistvoz.app.data.KeywordTemplateRepository
import com.asistvoz.app.data.OnboardingRepository
import com.asistvoz.app.data.RecognitionModeRepository
import com.asistvoz.app.data.SlangDictionaryRepository
import com.asistvoz.app.data.SlangEntry
import com.asistvoz.app.data.TextNormalizer
import com.asistvoz.app.data.VoiceCommand
import com.asistvoz.app.data.VoiceKeyRepository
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
import kotlin.math.roundToInt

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

/** Estado de la calibración de 20 s de la huella de voz (Llave de voz). */
sealed interface VoiceKeyCaptureState {
    data object Idle : VoiceKeyCaptureState
    data object Preparing : VoiceKeyCaptureState
    data class Recording(
        val textIndex: Int,
        val repetitionIndex: Int,
        val text: String,
        val progress: Float,
        val secondsLeft: Int,
        val samples: Int,
        val wordsRead: Int,
        val totalWords: Int
    ) : VoiceKeyCaptureState

    data class Success(
        val textsCalibrated: Int,
        val samples: Int
    ) : VoiceKeyCaptureState

    data class Error(val message: String) : VoiceKeyCaptureState
}

/** Estado de la grabación de las 3 plantillas acústicas de la palabra clave. */
sealed interface KeywordTemplateCaptureState {
    data object Idle : KeywordTemplateCaptureState
    data object Preparing : KeywordTemplateCaptureState
    data class Recording(
        val takeIndex: Int,
        val totalTakes: Int,
        val secondsLeft: Int,
        val captured: Int
    ) : KeywordTemplateCaptureState

    data class Success(val count: Int) : KeywordTemplateCaptureState
    data class Error(val message: String) : KeywordTemplateCaptureState
}

/** Estado de la grabación rápida de la Llave de voz Sherpa-ONNX. */
sealed interface SherpaVoiceCaptureState {
    data object Idle : SherpaVoiceCaptureState
    data object Preparing : SherpaVoiceCaptureState
    data class Recording(
        val takeIndex: Int,
        val totalTakes: Int,
        val secondsLeft: Int,
        val instruction: String,
        val phrase: String,
        val captured: Int
    ) : SherpaVoiceCaptureState

    data class Success(val count: Int) : SherpaVoiceCaptureState
    data class Error(val message: String) : SherpaVoiceCaptureState
}

/** Estado de la importación de audios para el perfil maestro Sherpa-ONNX. */
sealed interface SherpaAudioImportState {
    data object Idle : SherpaAudioImportState
    data class Processing(
        val fileIndex: Int,
        val totalFiles: Int,
        val fileName: String,
        val validSegments: Int
    ) : SherpaAudioImportState

    data class Success(
        val addedSegments: Int,
        val profileSegments: Int,
        val filesProcessed: Int,
        val failedFiles: List<String>,
        val replaced: Boolean,
        val thresholdPercent: Int
    ) : SherpaAudioImportState

    data class Error(val message: String) : SherpaAudioImportState
}

/** Resumen del respaldo leído a la espera de elegir Combinar o Reemplazar. */
data class PendingImportInfo(
    val commandCount: Int,
    val slangCount: Int,
    val aliasCount: Int
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app: Application
        get() = getApplication()

    // ---------- Estado de escucha (compartido con el servicio) ----------
    val voiceState: StateFlow<VoiceState> = VoiceStateStore.state
    val isScreenKeptOn: StateFlow<Boolean> = VoiceStateStore.isScreenKeptOn

    // ---------- Modelo de voz ----------
    private val _modelState = MutableStateFlow(ModelPrepState())
    val modelState: StateFlow<ModelPrepState> = _modelState.asStateFlow()
    private var modelJob: Job? = null

    // ---------- Comandos ----------
    private val _commands = MutableStateFlow<List<VoiceCommand>>(emptyList())
    val commands: StateFlow<List<VoiceCommand>> = _commands.asStateFlow()

    // ---------- Diccionario de jerga / alias fonéticos ----------
    private val _slangEntries = MutableStateFlow<List<SlangEntry>>(emptyList())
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

    private val _toasts = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val toasts: SharedFlow<String> = _toasts.asSharedFlow()

    // ---------- Respaldo exportar / importar ----------
    private val _pendingImport = MutableStateFlow<PendingImportInfo?>(null)
    val pendingImport: StateFlow<PendingImportInfo?> = _pendingImport.asStateFlow()
    private var pendingBackup: BackupData? = null
    private var grammarStatsJob: Job? = null

    private val _openInstallSettings = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val openInstallSettings: SharedFlow<Unit> = _openInstallSettings.asSharedFlow()

    // ---------- Battery optimization y accesibilidad ----------
    private val _ignoringBatteryOptimizations = MutableStateFlow(false)
    val ignoringBatteryOptimizations: StateFlow<Boolean> = _ignoringBatteryOptimizations.asStateFlow()

    private val _accessibilityEnabled = MutableStateFlow(false)
    val accessibilityEnabled: StateFlow<Boolean> = _accessibilityEnabled.asStateFlow()

    // ---------- Modo libre de diagnóstico ----------
    private val _freeMode = MutableStateFlow(true)
    val freeMode: StateFlow<Boolean> = _freeMode.asStateFlow()

    // ---------- Filtros anti-falsos positivos ----------
    private val _ignoreMultimedia = MutableStateFlow(true)
    val ignoreMultimedia: StateFlow<Boolean> = _ignoreMultimedia.asStateFlow()

    // ---------- Universal: onboarding y código de país ----------
    private val _onboardingVisible = MutableStateFlow(false)
    val onboardingVisible: StateFlow<Boolean> = _onboardingVisible.asStateFlow()

    private val _countryCode = MutableStateFlow(CountryCodeRepository.DEFAULT_COUNTRY_CODE)
    val countryCode: StateFlow<String> = _countryCode.asStateFlow()

    // ---------- Palabra de activación v1.0.31 (asistente / compu) ----------
    private val _activationEnabled = MutableStateFlow(true)
    val activationEnabled: StateFlow<Boolean> = _activationEnabled.asStateFlow()

    private val _activationWords = MutableStateFlow(
        RecognitionModeRepository.DEFAULT_ACTIVATION_WORDS.joinToString(", ")
    )
    val activationWords: StateFlow<String> = _activationWords.asStateFlow()

    private val _hasKeywordTemplates = MutableStateFlow(false)
    val hasKeywordTemplates: StateFlow<Boolean> = _hasKeywordTemplates.asStateFlow()

    private val _keywordTemplateCount = MutableStateFlow(0)
    val keywordTemplateCount: StateFlow<Int> = _keywordTemplateCount.asStateFlow()

    private val _keywordTemplateCaptureState =
        MutableStateFlow<KeywordTemplateCaptureState>(KeywordTemplateCaptureState.Idle)
    val keywordTemplateCaptureState: StateFlow<KeywordTemplateCaptureState> =
        _keywordTemplateCaptureState.asStateFlow()
    private var keywordTemplateCaptureJob: Job? = null

    private val _wakeDtwThreshold =
        MutableStateFlow(KeywordTemplateRepository.DEFAULT_WAKE_DTW_THRESHOLD)
    val wakeDtwThreshold: StateFlow<Float> = _wakeDtwThreshold.asStateFlow()

    private val _voiceKeyOnStage1 = MutableStateFlow(false)
    val voiceKeyOnStage1: StateFlow<Boolean> = _voiceKeyOnStage1.asStateFlow()

    private val _floatingBubbleEnabled = MutableStateFlow(false)
    val floatingBubbleEnabled: StateFlow<Boolean> = _floatingBubbleEnabled.asStateFlow()

    // ---------- Llave de voz (verificación de locutor) ----------
    private val _voiceKeyEnabled = MutableStateFlow(false)
    val voiceKeyEnabled: StateFlow<Boolean> = _voiceKeyEnabled.asStateFlow()

    private val _voiceKeyThreshold = MutableStateFlow(VoiceKeyRepository.DEFAULT_THRESHOLD)
    val voiceKeyThreshold: StateFlow<Float> = _voiceKeyThreshold.asStateFlow()

    private val _hasVoiceKeyVector = MutableStateFlow(false)
    val hasVoiceKeyVector: StateFlow<Boolean> = _hasVoiceKeyVector.asStateFlow()

    private val _voiceKeyCaptureState =
        MutableStateFlow<VoiceKeyCaptureState>(VoiceKeyCaptureState.Idle)
    val voiceKeyCaptureState: StateFlow<VoiceKeyCaptureState> = _voiceKeyCaptureState.asStateFlow()
    private var voiceKeyCaptureJob: Job? = null

    // ---------- Llave de voz Sherpa-ONNX ----------
    private val _sherpaVoiceEnabled = MutableStateFlow(false)
    val sherpaVoiceEnabled: StateFlow<Boolean> = _sherpaVoiceEnabled.asStateFlow()

    private val _sherpaVoiceThreshold = MutableStateFlow(SherpaVoiceKey.DEFAULT_THRESHOLD)
    val sherpaVoiceThreshold: StateFlow<Float> = _sherpaVoiceThreshold.asStateFlow()

    private val _hasSherpaEmbeddings = MutableStateFlow(false)
    val hasSherpaEmbeddings: StateFlow<Boolean> = _hasSherpaEmbeddings.asStateFlow()

    private val _sherpaEmbeddingCount = MutableStateFlow(0)
    val sherpaEmbeddingCount: StateFlow<Int> = _sherpaEmbeddingCount.asStateFlow()

    private val _sherpaVoiceCaptureState =
        MutableStateFlow<SherpaVoiceCaptureState>(SherpaVoiceCaptureState.Idle)
    val sherpaVoiceCaptureState: StateFlow<SherpaVoiceCaptureState> =
        _sherpaVoiceCaptureState.asStateFlow()
    private var sherpaVoiceCaptureJob: Job? = null

    private val _sherpaAudioImportState =
        MutableStateFlow<SherpaAudioImportState>(SherpaAudioImportState.Idle)
    val sherpaAudioImportState: StateFlow<SherpaAudioImportState> =
        _sherpaAudioImportState.asStateFlow()
    private var sherpaAudioImportJob: Job? = null

    private data class BootstrapState(
        val commands: List<VoiceCommand>,
        val slangEntries: List<SlangEntry>,
        val freeMode: Boolean,
        val ignoreMultimedia: Boolean,
        val countryCode: String,
        val activationEnabled: Boolean,
        val activationWords: String,
        val keywordTemplateCount: Int,
        val wakeDtwThreshold: Float,
        val voiceKeyOnStage1: Boolean,
        val floatingBubbleEnabled: Boolean,
        val voiceKeyEnabled: Boolean,
        val voiceKeyThreshold: Float,
        val hasVoiceKeyVector: Boolean,
        val sherpaVoiceEnabled: Boolean,
        val sherpaVoiceThreshold: Float,
        val sherpaEmbeddingCount: Int
    )

    private data class ImportApplyResult(
        val commands: List<VoiceCommand>,
        val slangEntries: List<SlangEntry>,
        val importedCommands: Int,
        val importedAliases: Int
    )

    init {
        _onboardingVisible.value = !OnboardingRepository.isCompleted(app)
        refreshBatteryOptimization()
        refreshAccessibilityStatus()
        prepareModel()
        // La versión universal no consulta los releases personales v1.0.x.
        checkForUpdates(manual = false)
        loadBootstrapState()
    }

    /** Lee SharedPreferences en Dispatchers.IO, nunca en el hilo principal. */
    private fun loadBootstrapState() {
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                val bubblePref = RecognitionModeRepository.isFloatingBubbleEnabled(app)
                val bubbleEnabled = bubblePref && Settings.canDrawOverlays(app)
                if (bubblePref && !bubbleEnabled) {
                    RecognitionModeRepository.setFloatingBubbleEnabled(app, false)
                }
                BootstrapState(
                    commands = CommandRepository.loadCommands(app),
                    slangEntries = SlangDictionaryRepository.loadEntries(app),
                    freeMode = false,
                    ignoreMultimedia = RecognitionModeRepository.isIgnoreMultimedia(app),
                    countryCode = CountryCodeRepository.get(app),
                    activationEnabled = RecognitionModeRepository.isActivationEnabled(app),
                    activationWords = RecognitionModeRepository.activationWords(app)
                        .joinToString(", "),
                    keywordTemplateCount = KeywordTemplateRepository.loadTemplates(app).size,
                    wakeDtwThreshold = KeywordTemplateRepository.wakeDtwThreshold(app),
                    voiceKeyOnStage1 = KeywordTemplateRepository.isVoiceKeyOnStage1(app),
                    floatingBubbleEnabled = bubbleEnabled,
                    voiceKeyEnabled = VoiceKeyRepository.isEnabled(app),
                    voiceKeyThreshold = VoiceKeyRepository.threshold(app),
                    hasVoiceKeyVector = VoiceKeyRepository.hasVector(app),
                    sherpaVoiceEnabled = SherpaVoiceKey.isEnabled(app),
                    sherpaVoiceThreshold = SherpaVoiceKey.threshold(app),
                    sherpaEmbeddingCount = SherpaVoiceKey.profileSegmentCount(app)
                )
            }
            _commands.value = loaded.commands
            _slangEntries.value = loaded.slangEntries
            _freeMode.value = false
            _ignoreMultimedia.value = loaded.ignoreMultimedia
            _countryCode.value = loaded.countryCode
            _activationEnabled.value = loaded.activationEnabled
            _activationWords.value = loaded.activationWords
            _keywordTemplateCount.value = loaded.keywordTemplateCount
            _hasKeywordTemplates.value = loaded.keywordTemplateCount > 0
            _wakeDtwThreshold.value = loaded.wakeDtwThreshold
            _voiceKeyOnStage1.value = loaded.voiceKeyOnStage1
            _floatingBubbleEnabled.value = loaded.floatingBubbleEnabled
            _voiceKeyEnabled.value = loaded.voiceKeyEnabled
            _voiceKeyThreshold.value = loaded.voiceKeyThreshold
            _hasVoiceKeyVector.value = loaded.hasVoiceKeyVector
            _sherpaVoiceEnabled.value = loaded.sherpaVoiceEnabled
            _sherpaVoiceThreshold.value = loaded.sherpaVoiceThreshold
            _hasSherpaEmbeddings.value = loaded.sherpaEmbeddingCount > 0
            _sherpaEmbeddingCount.value = loaded.sherpaEmbeddingCount
            if (loaded.floatingBubbleEnabled) {
                FloatingButtonService.start(app)
            }
            refreshGrammarStats()
        }
    }

    fun showMessage(text: String) {
        _messages.tryEmit(text)
    }

    // ======================= Onboarding / código de país =======================

    fun completeOnboarding() {
        OnboardingRepository.markCompleted(app)
        _onboardingVisible.value = false
    }

    fun openOnboarding() {
        _onboardingVisible.value = true
    }

    fun setCountryCode(raw: String) {
        val code = CountryCodeRepository.set(app, raw)
        _countryCode.value = code
        showMessage("Código de país guardado: +$code")
    }

    private fun showToast(text: String) {
        _toasts.tryEmit(text)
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
        val commands = _commands.value
        val slangEntries = _slangEntries.value
        val freeMode = false
        val activationEnabled = _activationEnabled.value
        val activationWords = if (activationEnabled) {
            _activationWords.value
                .split(',', ';')
                .map { TextNormalizer.normalizePhrase(it) }
                .filter { it.isNotEmpty() }
                .distinct()
        } else {
            emptyList()
        }
        // La expansión de jerga y la serialización JSON se ejecutan en IO.
        grammarStatsJob?.cancel()
        grammarStatsJob = viewModelScope.launch {
            val preview = withContext(Dispatchers.IO) {
                buildGrammarPreview(commands, slangEntries, activationWords)
            }
            VoiceStateStore.setActiveGrammar(preview.grammarJson, preview.stats, freeMode)
        }
    }

    fun setActivationEnabled(enabled: Boolean) {
        _activationEnabled.value = enabled
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                RecognitionModeRepository.setActivationEnabled(app, enabled)
            }
            refreshGrammarStats()
            showMessage(
                if (enabled) {
                    "Palabra de activación activada: di «${_activationWords.value}» antes de tu comando."
                } else {
                    "Palabra de activación desactivada: usa la burbuja verde o el Tile para dictar tu comando."
                }
            )
        }
    }

    fun setActivationWords(raw: String) {
        val words = RecognitionModeRepository.setActivationWords(app, raw)
        _activationWords.value = words.joinToString(", ")
        refreshGrammarStats()
        showMessage("Palabras de activación guardadas: ${words.joinToString(", ")}.")
    }

    fun setFreeMode(enabled: Boolean) {
        // Modo Libre permanente: la escucha continua nunca usa gramática restringida.
        _freeMode.value = true
        refreshGrammarStats()
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                RecognitionModeRepository.setFreeMode(app, true)
            }
            showMessage("El Modo Libre está siempre activo: Vosk nunca usa gramática restringida.")
        }
    }

    fun setIgnoreMultimedia(enabled: Boolean) {
        _ignoreMultimedia.value = enabled
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                RecognitionModeRepository.setIgnoreMultimedia(app, enabled)
            }
            showMessage(
                if (enabled) {
                    "Filtro activado: se ignorarán comandos mientras haya video o música sonando."
                } else {
                    "Filtro desactivado: los comandos se ejecutarán aunque haya audio multimedia."
                }
            )
        }
    }

    // ======================= Grabación de palabra clave acústica =======================

    fun captureKeywordTemplates() {
        if (keywordTemplateCaptureJob?.isActive == true) return
        keywordTemplateCaptureJob = viewModelScope.launch {
            _keywordTemplateCaptureState.value = KeywordTemplateCaptureState.Preparing
            var pausedService = false
            val wasListening = VoiceStateStore.state.value.isActive ||
                VoiceListenerService.isSessionRunning()
            try {
                if (ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    val message =
                        "Se necesita el permiso de micrófono para grabar la palabra clave."
                    _keywordTemplateCaptureState.value = KeywordTemplateCaptureState.Error(message)
                    showToast(message)
                    return@launch
                }
                if (!_modelState.value.isReady) {
                    val message =
                        "El modelo de voz o de locutor aún no está listo. Espera a que termine la carga."
                    _keywordTemplateCaptureState.value = KeywordTemplateCaptureState.Error(message)
                    showToast(message)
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
                        val message = "No se pudo pausar la escucha. Inténtalo de nuevo."
                        _keywordTemplateCaptureState.value =
                            KeywordTemplateCaptureState.Error(message)
                        showToast(message)
                        return@launch
                    }
                    delay(150)
                }

                _keywordTemplateCaptureState.value = KeywordTemplateCaptureState.Recording(
                    takeIndex = 1,
                    totalTakes = KeywordTemplateCalibrator.DEFAULT_TAKES,
                    secondsLeft = 2,
                    captured = 0
                )
                val templates = KeywordTemplateCalibrator.capture(
                    context = app,
                    takeCount = KeywordTemplateCalibrator.DEFAULT_TAKES,
                    takeDurationMs = KeywordTemplateCalibrator.DEFAULT_TAKE_DURATION_MS
                ) { progress ->
                    _keywordTemplateCaptureState.value = KeywordTemplateCaptureState.Recording(
                        takeIndex = progress.takeIndex,
                        totalTakes = progress.totalTakes,
                        secondsLeft = progress.secondsLeft,
                        captured = progress.captured
                    )
                }
                if (templates.isEmpty()) {
                    _keywordTemplateCaptureState.value = KeywordTemplateCaptureState.Idle
                    return@launch
                }
                val saved = withContext(Dispatchers.IO) {
                    KeywordTemplateRepository.saveTemplates(app, templates)
                }
                if (!saved) {
                    throw IllegalStateException("No se pudo guardar la plantilla acústica.")
                }
                _keywordTemplateCount.value = templates.size
                _hasKeywordTemplates.value = true
                _keywordTemplateCaptureState.value =
                    KeywordTemplateCaptureState.Success(templates.size)
                showToast(
                    "Palabra clave grabada: ${templates.size} plantillas acústicas guardadas."
                )
            } catch (e: CancellationException) {
                _keywordTemplateCaptureState.value = KeywordTemplateCaptureState.Idle
                throw e
            } catch (e: Exception) {
                val message = e.message?.takeIf { it.isNotBlank() }
                    ?: "No se pudo grabar la palabra clave."
                _keywordTemplateCaptureState.value = KeywordTemplateCaptureState.Error(message)
                showToast(message)
            } finally {
                if (pausedService) {
                    startListening()
                }
            }
        }
    }

    fun cancelKeywordTemplateCapture() {
        keywordTemplateCaptureJob?.cancel()
        keywordTemplateCaptureJob = null
        _keywordTemplateCaptureState.value = KeywordTemplateCaptureState.Idle
    }

    fun resetKeywordTemplateCaptureState() {
        if (_keywordTemplateCaptureState.value !is KeywordTemplateCaptureState.Recording &&
            _keywordTemplateCaptureState.value !is KeywordTemplateCaptureState.Preparing
        ) {
            _keywordTemplateCaptureState.value = KeywordTemplateCaptureState.Idle
        }
    }

    /** Sensibilidad DTW de «Jarvis» en vivo (0.25–0.75). */
    fun setWakeDtwThreshold(value: Float) {
        _wakeDtwThreshold.value = KeywordTemplateRepository.setWakeDtwThreshold(app, value)
    }

    /** Si true, la Llave de voz también filtra en Etapa 1 con umbral permisivo. */
    fun setVoiceKeyOnStage1(enabled: Boolean) {
        _voiceKeyOnStage1.value = KeywordTemplateRepository.setVoiceKeyOnStage1(app, enabled)
    }

    // ======================= Llave de voz (Sherpa-ONNX) =======================

    fun setSherpaVoiceEnabled(enabled: Boolean) {
        if (enabled && !_hasSherpaEmbeddings.value) {
            _sherpaVoiceEnabled.value = false
            showMessage(
                "Primero graba tu voz (6 tomas de 2.5 s) o importa audios para activar el portero Sherpa-ONNX."
            )
            return
        }
        _sherpaVoiceEnabled.value = SherpaVoiceKey.setEnabled(app, enabled)
        showMessage(
            if (enabled) {
                "Portero de voz Sherpa-ONNX activado: verificará «jarvis + comando»."
            } else {
                "Portero de voz Sherpa-ONNX desactivado."
            }
        )
    }

    fun setSherpaVoiceThreshold(value: Float) {
        _sherpaVoiceThreshold.value = SherpaVoiceKey.setThreshold(app, value)
    }

    fun clearSherpaVoiceKey() {
        SherpaVoiceKey.clear(app)
        _hasSherpaEmbeddings.value = false
        _sherpaEmbeddingCount.value = 0
        _sherpaVoiceEnabled.value = false
        showToast("Huella de voz Sherpa-ONNX borrada.")
    }

    fun captureSherpaVoice() {
        startSherpaVoiceCapture(extraTake = false)
    }

    /** Suma una toma extra sin borrar las huellas anteriores. */
    fun captureSherpaExtraTake() {
        startSherpaVoiceCapture(extraTake = true)
    }

    private fun startSherpaVoiceCapture(extraTake: Boolean) {
        if (sherpaVoiceCaptureJob?.isActive == true) return
        sherpaVoiceCaptureJob = viewModelScope.launch {
            _sherpaVoiceCaptureState.value = SherpaVoiceCaptureState.Preparing
            var pausedService = false
            val wasListening = VoiceStateStore.state.value.isActive ||
                VoiceListenerService.isSessionRunning()
            try {
                if (ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    val message =
                        "Se necesita el permiso de micrófono para grabar tu voz."
                    _sherpaVoiceCaptureState.value = SherpaVoiceCaptureState.Error(message)
                    showToast(message)
                    return@launch
                }
                if (!_modelState.value.isReady) {
                    val message =
                        "El modelo de voz aún no está listo. Espera a que termine la carga."
                    _sherpaVoiceCaptureState.value = SherpaVoiceCaptureState.Error(message)
                    showToast(message)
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
                        val message = "No se pudo pausar la escucha. Inténtalo de nuevo."
                        _sherpaVoiceCaptureState.value =
                            SherpaVoiceCaptureState.Error(message)
                        showToast(message)
                        return@launch
                    }
                    delay(150)
                }

                val prompts = if (extraTake) {
                    listOf(SherpaVoiceKeyCalibrator.EXTRA_PROMPT)
                } else {
                    SherpaVoiceKeyCalibrator.PROMPTS
                }
                val firstPrompt = prompts.first()
                _sherpaVoiceCaptureState.value = SherpaVoiceCaptureState.Recording(
                    takeIndex = 1,
                    totalTakes = prompts.size,
                    secondsLeft = 3,
                    instruction = firstPrompt.instruction,
                    phrase = firstPrompt.phrase,
                    captured = 0
                )
                val newEmbeddings = SherpaVoiceKeyCalibrator.capture(
                    context = app,
                    prompts = prompts
                ) { progress ->
                    _sherpaVoiceCaptureState.value = SherpaVoiceCaptureState.Recording(
                        takeIndex = progress.takeIndex,
                        totalTakes = progress.totalTakes,
                        secondsLeft = progress.secondsLeft,
                        instruction = progress.instruction,
                        phrase = progress.phrase,
                        captured = progress.captured
                    )
                }
                val totalCount = withContext(Dispatchers.IO) {
                    if (extraTake) {
                        SherpaVoiceKey.addRecordedEmbeddings(app, newEmbeddings)
                    } else if (SherpaVoiceKey.saveRecordedProfile(app, newEmbeddings)) {
                        newEmbeddings.size
                    } else {
                        -1
                    }
                }
                if (totalCount < 0) {
                    throw IllegalStateException("No se pudo guardar la huella de voz.")
                }
                if (!extraTake) {
                    SherpaVoiceKey.setEnabled(app, true)
                    _sherpaVoiceEnabled.value = true
                } else {
                    // Mantiene el estado del switch; solo suma la toma extra.
                    _sherpaVoiceEnabled.value = SherpaVoiceKey.isEnabled(app)
                }
                _hasSherpaEmbeddings.value = true
                _sherpaEmbeddingCount.value = totalCount
                _sherpaVoiceCaptureState.value =
                    SherpaVoiceCaptureState.Success(totalCount)
                showToast(
                    "Huella de voz guardada: $totalCount tomas normalizadas."
                )
            } catch (e: CancellationException) {
                _sherpaVoiceCaptureState.value = SherpaVoiceCaptureState.Idle
                throw e
            } catch (e: Exception) {
                val message = e.message?.takeIf { it.isNotBlank() }
                    ?: "No se pudo grabar tu voz."
                _sherpaVoiceCaptureState.value = SherpaVoiceCaptureState.Error(message)
                showToast(message)
            } finally {
                if (pausedService) {
                    startListening()
                }
            }
        }
    }

    fun cancelSherpaVoiceCapture() {
        sherpaVoiceCaptureJob?.cancel()
        sherpaVoiceCaptureJob = null
        _sherpaVoiceCaptureState.value = SherpaVoiceCaptureState.Idle
    }

    fun resetSherpaVoiceCaptureState() {
        if (_sherpaVoiceCaptureState.value !is SherpaVoiceCaptureState.Recording &&
            _sherpaVoiceCaptureState.value !is SherpaVoiceCaptureState.Preparing
        ) {
            _sherpaVoiceCaptureState.value = SherpaVoiceCaptureState.Idle
        }
    }

    // ======================= Importar audios (perfil maestro Sherpa) =======================

    fun importSherpaVoiceAudios(uris: List<Uri>, replace: Boolean) {
        if (sherpaAudioImportJob?.isActive == true) return
        if (uris.isEmpty()) return
        sherpaAudioImportJob = viewModelScope.launch {
            _sherpaAudioImportState.value = SherpaAudioImportState.Processing(
                fileIndex = 0,
                totalFiles = uris.size,
                fileName = "Preparando modelos…",
                validSegments = 0
            )
            try {
                val existingCount = withContext(Dispatchers.IO) {
                    SherpaVoiceKey.profileSegmentCount(app)
                }
                val maxNew = if (replace) {
                    SherpaVoiceKey.MAX_PROFILE_SEGMENTS
                } else {
                    (SherpaVoiceKey.MAX_PROFILE_SEGMENTS - existingCount).coerceAtLeast(0)
                }
                if (maxNew <= 0) {
                    val message = "El perfil ya tiene ${SherpaVoiceKey.MAX_PROFILE_SEGMENTS} segmentos. " +
                        "Elige «Reemplazar huella actual» para importar un paquete nuevo."
                    _sherpaAudioImportState.value = SherpaAudioImportState.Error(message)
                    showToast(message)
                    return@launch
                }
                withContext(Dispatchers.IO) {
                    if (!ModelInstaller.isSherpaSpeakerModelReady(app)) {
                        ModelInstaller.ensureSherpaSpeakerModelExtracted(app)
                    }
                }
                val result = AudioImporter.importAudios(
                    context = app,
                    uris = uris,
                    maxTotalSegments = maxNew
                ) { progress ->
                    _sherpaAudioImportState.value = SherpaAudioImportState.Processing(
                        fileIndex = progress.fileIndex,
                        totalFiles = progress.totalFiles,
                        fileName = progress.fileName,
                        validSegments = progress.validSegments
                    )
                }
                if (result.embeddings.isEmpty()) {
                    val detail = if (result.failedFiles.isNotEmpty()) {
                        " " + result.failedFiles.joinToString("; ")
                    } else {
                        ""
                    }
                    val message =
                        "No se encontraron segmentos de voz válidos en los audios seleccionados.$detail"
                    _sherpaAudioImportState.value = SherpaAudioImportState.Error(message)
                    showToast(
                        "No se importó ninguna huella: archivos sin voz válida o formato no soportado."
                    )
                    return@launch
                }
                val saved = withContext(Dispatchers.IO) {
                    SherpaVoiceKey.saveImportedProfile(app, result.embeddings, replace)
                }
                if (!saved) {
                    throw IllegalStateException("No se pudo guardar el perfil de voz importado.")
                }
                val profileCount = withContext(Dispatchers.IO) {
                    SherpaVoiceKey.profileSegmentCount(app)
                }
                SherpaVoiceKey.setEnabled(app, true)
                _sherpaVoiceEnabled.value = true
                _hasSherpaEmbeddings.value = true
                _sherpaEmbeddingCount.value = profileCount
                val thresholdPercent = (SherpaVoiceKey.threshold(app) * 100f).roundToInt()
                _sherpaAudioImportState.value = SherpaAudioImportState.Success(
                    addedSegments = result.validSegments,
                    profileSegments = profileCount,
                    filesProcessed = result.filesProcessed,
                    failedFiles = result.failedFiles,
                    replaced = replace,
                    thresholdPercent = thresholdPercent
                )
                if (result.failedFiles.isNotEmpty()) {
                    showToast(
                        "Perfil importado con ${result.failedFiles.size} archivo(s) omitido(s)."
                    )
                } else {
                    showToast(
                        "Perfil de voz importado: ${result.validSegments} segmentos válidos."
                    )
                }
            } catch (e: CancellationException) {
                _sherpaAudioImportState.value = SherpaAudioImportState.Idle
                throw e
            } catch (e: Exception) {
                val message = e.message?.takeIf { it.isNotBlank() }
                    ?: "No se pudo importar el perfil de voz."
                _sherpaAudioImportState.value = SherpaAudioImportState.Error(message)
                showToast(message)
            }
        }
    }

    fun cancelSherpaAudioImport() {
        sherpaAudioImportJob?.cancel()
        sherpaAudioImportJob = null
        _sherpaAudioImportState.value = SherpaAudioImportState.Idle
    }

    fun resetSherpaAudioImportState() {
        if (_sherpaAudioImportState.value !is SherpaAudioImportState.Processing) {
            _sherpaAudioImportState.value = SherpaAudioImportState.Idle
        }
    }

    // ======================= Burbuja flotante =======================

    /** Sincroniza el estado de la burbuja con el permiso de overlay al volver a la app. */
    fun refreshFloatingBubbleState() {
        val pref = RecognitionModeRepository.isFloatingBubbleEnabled(app)
        val canDraw = Settings.canDrawOverlays(app)
        val enabled = pref && canDraw
        if (pref && !canDraw) {
            RecognitionModeRepository.setFloatingBubbleEnabled(app, false)
        }
        if (_floatingBubbleEnabled.value != enabled) {
            _floatingBubbleEnabled.value = enabled
        }
        if (enabled) {
            FloatingButtonService.start(app)
        } else {
            FloatingButtonService.stop(app)
        }
    }

    fun setFloatingBubbleEnabled(enabled: Boolean) {
        if (enabled && !Settings.canDrawOverlays(app)) {
            _floatingBubbleEnabled.value = false
            showMessage(
                "Concede «Mostrar sobre otras aplicaciones» para activar la burbuja flotante."
            )
            return
        }
        _floatingBubbleEnabled.value = enabled
        RecognitionModeRepository.setFloatingBubbleEnabled(app, enabled)
        if (enabled) {
            FloatingButtonService.start(app)
        } else {
            FloatingButtonService.stop(app)
        }
        showMessage(
            if (enabled) {
                "Burbuja flotante activada. Tócala para escuchar 5 s o detener un bucle."
            } else {
                "Burbuja flotante desactivada."
            }
        )
    }

    // ======================= Panel / Probar / Bucle =======================

    /** Ejecuta un comando o macro al instante desde el Panel o el botón Probar. */
    fun runCommand(command: VoiceCommand) {
        viewModelScope.launch {
            val feedback = runCatching {
                CommandDispatcher.executor(app).execute(command)
            }.getOrElse { error ->
                val detail = error.message?.takeIf { it.isNotBlank() } ?: "error desconocido"
                "No se pudo ejecutar el comando: $detail."
            }
            VoiceStateStore.setActionFeedback(feedback)
            if (feedback.isNotBlank()) showToast(feedback)
        }
    }

    /** Ejecuta una acción rápida sin comando (botones de control de pantalla del Panel). */
    fun runQuickAction(action: ActionType) {
        viewModelScope.launch {
            val feedback = runCatching {
                CommandDispatcher.executor(app).executeSingleAction(action.name, "")
            }.getOrElse { error ->
                val detail = error.message?.takeIf { it.isNotBlank() } ?: "error desconocido"
                "No se pudo ejecutar la acción: $detail."
            }
            VoiceStateStore.setActionFeedback(feedback)
            if (feedback.isNotBlank()) showToast(feedback)
        }
    }

    /** Detiene inmediatamente el bucle activo (banner «Detener bucle»). */
    fun stopLoop() {
        val stopped = CommandDispatcher.stopLoop(app)
        if (!stopped) {
            VoiceStateStore.setRepeating(false)
            showToast("No hay ningún bucle activo.")
        }
    }

    // ======================= Llave de voz =======================

    fun setVoiceKeyEnabled(enabled: Boolean) {
        _voiceKeyEnabled.value = enabled
        VoiceKeyRepository.setEnabled(app, enabled)
        if (enabled && !_hasVoiceKeyVector.value) {
            showMessage(
                "Llave de voz activada. Graba tu huella de voz (20 s) para que pueda verificar tu voz."
            )
        }
    }

    fun setVoiceKeyThreshold(value: Float) {
        _voiceKeyThreshold.value = VoiceKeyRepository.setThreshold(app, value)
    }

    fun clearVoiceKeyVector() {
        VoiceKeyRepository.clearVector(app)
        _hasVoiceKeyVector.value = false
        showToast("Huella de voz borrada. Puedes recalibrarla cuando quieras.")
    }

    /**
     * Calibración guiada (teleprompter de hasta 30 s) con Recognizer +
     * SpeakerModel: ilumina palabras leídas, promedia/normaliza los vectores
     * spk capturados y guarda la huella en SharedPreferences.
     */
    fun captureVoiceKey() {
        if (voiceKeyCaptureJob?.isActive == true) return
        voiceKeyCaptureJob = viewModelScope.launch {
            _voiceKeyCaptureState.value = VoiceKeyCaptureState.Preparing
            var pausedService = false
            val wasListening = VoiceStateStore.state.value.isActive ||
                VoiceListenerService.isSessionRunning()
            try {
                if (ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    val message =
                        "Se necesita el permiso de micrófono para grabar tu huella de voz."
                    _voiceKeyCaptureState.value = VoiceKeyCaptureState.Error(message)
                    showToast(message)
                    return@launch
                }
                if (!_modelState.value.isReady) {
                    val message =
                        "El modelo de voz o de locutor aún no está listo. Espera a que termine la carga."
                    _voiceKeyCaptureState.value = VoiceKeyCaptureState.Error(message)
                    showToast(message)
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
                        val message = "No se pudo pausar la escucha. Inténtalo de nuevo."
                        _voiceKeyCaptureState.value = VoiceKeyCaptureState.Error(message)
                        showToast(message)
                        return@launch
                    }
                    // Margen para que el AudioRecord del servicio termine de liberarse.
                    delay(150)
                }

                val totalWords = VoiceKeyCalibrator.CALIBRATION_TEXTS.first()
                    .split(Regex("\\s+"))
                    .count { it.isNotBlank() }
                _voiceKeyCaptureState.value = VoiceKeyCaptureState.Recording(
                    textIndex = 1,
                    repetitionIndex = 1,
                    text = VoiceKeyCalibrator.TEXT_1,
                    progress = 0f,
                    secondsLeft = 30,
                    samples = 0,
                    wordsRead = 0,
                    totalWords = totalWords
                )
                val result = VoiceKeyCalibrator.capture(
                    context = app,
                    passMaxDurationMs = VOICE_KEY_CAPTURE_PASS_MAX_MS
                ) { progress ->
                    _voiceKeyCaptureState.value = VoiceKeyCaptureState.Recording(
                        textIndex = progress.textIndex,
                        repetitionIndex = progress.repetitionIndex,
                        text = progress.text,
                        progress = progress.progress.coerceIn(0f, 1f),
                        secondsLeft = progress.secondsLeft,
                        samples = progress.samples,
                        wordsRead = progress.wordsRead.coerceIn(0, progress.totalWords),
                        totalWords = progress.totalWords
                    )
                }
                if (result.centroids.isEmpty() || result.globalVector.isEmpty()) {
                    _voiceKeyCaptureState.value = VoiceKeyCaptureState.Idle
                    return@launch
                }
                val saved = withContext(Dispatchers.IO) {
                    VoiceKeyRepository.saveCalibration(
                        app,
                        result.centroids,
                        result.globalVector
                    )
                }
                if (!saved) {
                    throw IllegalStateException("No se pudo guardar la huella de voz.")
                }
                _hasVoiceKeyVector.value = true
                _voiceKeyCaptureState.value = VoiceKeyCaptureState.Success(
                    textsCalibrated = result.textsCalibrated,
                    samples = result.totalSamples
                )
                showToast(
                    "Huella de voz guardada (${result.textsCalibrated} textos, " +
                        "${result.totalSamples} muestras)."
                )
            } catch (e: CancellationException) {
                _voiceKeyCaptureState.value = VoiceKeyCaptureState.Idle
                throw e
            } catch (e: Exception) {
                val message = e.message?.takeIf { it.isNotBlank() }
                    ?: "No se pudo grabar tu huella de voz."
                _voiceKeyCaptureState.value = VoiceKeyCaptureState.Error(message)
                showToast(message)
            } finally {
                if (pausedService) {
                    startListening()
                }
            }
        }
    }

    fun cancelVoiceKeyCapture() {
        voiceKeyCaptureJob?.cancel()
        voiceKeyCaptureJob = null
        _voiceKeyCaptureState.value = VoiceKeyCaptureState.Idle
    }

    fun resetVoiceKeyCaptureState() {
        if (_voiceKeyCaptureState.value !is VoiceKeyCaptureState.Recording &&
            _voiceKeyCaptureState.value !is VoiceKeyCaptureState.Preparing
        ) {
            _voiceKeyCaptureState.value = VoiceKeyCaptureState.Idle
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
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                CommandRepository.saveCommands(app, updated)
            }
            refreshGrammarStats()
            showMessage(if (exists) "Comando actualizado." else "Comando guardado.")
        }
    }

    fun deleteCommand(id: String) {
        val updated = _commands.value.filterNot { it.id == id }
        _commands.value = updated
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                CommandRepository.saveCommands(app, updated)
            }
            refreshGrammarStats()
            showMessage("Comando eliminado.")
        }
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
        _slangEntries.value = updated
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                SlangDictionaryRepository.saveEntries(app, updated)
            }
            _slangEntries.value = saved
            refreshGrammarStats()
            showMessage(if (exists) "Entrada de jerga actualizada." else "Entrada de jerga guardada.")
        }
    }

    fun deleteSlangEntry(id: String) {
        val current = _slangEntries.value
        if (current.none { it.id == id }) return
        val updated = current.filterNot { it.id == id }
        _slangEntries.value = updated
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                SlangDictionaryRepository.saveEntries(app, updated)
            }
            _slangEntries.value = saved
            refreshGrammarStats()
            showMessage("Entrada de jerga eliminada.")
        }
    }

    // ======================= Respaldo (Exportar / Importar) =======================

    fun exportBackup(uri: Uri) {
        val commands = _commands.value
        val slangEntries = _slangEntries.value
        viewModelScope.launch {
            try {
                val summary = withContext(Dispatchers.IO) {
                    val json = BackupRepository.encode(commands, slangEntries)
                    val output = app.contentResolver.openOutputStream(uri, "wt")
                        ?: error("No se pudo abrir el archivo de destino.")
                    output.bufferedWriter(Charsets.UTF_8).use { writer ->
                        writer.write(json)
                    }
                    BackupRepository.summary(commands, slangEntries)
                }
                showToast(
                    "Respaldo exportado: ${summary.commandCount} comandos y " +
                        "${summary.aliasCount} alias."
                )
            } catch (e: Exception) {
                showToast(
                    "No se pudo exportar el respaldo: " +
                        (e.message?.takeIf { it.isNotBlank() } ?: "error desconocido")
                )
            }
        }
    }

    fun prepareImportBackup(uri: Uri) {
        viewModelScope.launch {
            try {
                val data = withContext(Dispatchers.IO) {
                    val raw = app.contentResolver.openInputStream(uri)
                        ?.bufferedReader(Charsets.UTF_8)
                        ?.use { it.readText() }
                        ?: error("No se pudo abrir el archivo seleccionado.")
                    BackupRepository.decode(raw)
                }
                pendingBackup = data
                _pendingImport.value = PendingImportInfo(
                    commandCount = data.commands.size,
                    slangCount = data.slangEntries.size,
                    aliasCount = data.slangEntries.sumOf { it.aliases.size }
                )
            } catch (e: Exception) {
                pendingBackup = null
                _pendingImport.value = null
                showToast(
                    "No se pudo leer el respaldo: " +
                        (e.message?.takeIf { it.isNotBlank() } ?: "archivo no válido")
                )
            }
        }
    }

    fun cancelImport() {
        pendingBackup = null
        _pendingImport.value = null
    }

    /**
     * Aplica el respaldo pendiente: MERGE agrega solo comandos/jerga que no
     * existan; REPLACE sustituye todo. Guarda en SharedPreferences en IO y
     * envía ACTION_RELOAD_GRAMMAR una sola vez al servicio.
     */
    fun applyImport(mode: ImportMode) {
        val backup = pendingBackup ?: return
        pendingBackup = null
        _pendingImport.value = null
        val currentCommands = _commands.value
        val currentSlang = _slangEntries.value
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val mergedCommands: List<VoiceCommand>
                    val addedCommands: List<VoiceCommand>
                    when (mode) {
                        ImportMode.MERGE -> {
                            val existingIds = currentCommands.map { it.id }.toSet()
                            val existingPhraseSets = currentCommands
                                .map { it.phrases.toSet() }
                                .toSet()
                            addedCommands = backup.commands.filter { command ->
                                command.id !in existingIds &&
                                    command.phrases.toSet() !in existingPhraseSets
                            }
                            mergedCommands = currentCommands + addedCommands
                        }

                        ImportMode.REPLACE -> {
                            addedCommands = backup.commands
                            mergedCommands = backup.commands
                        }
                    }

                    val mergedSlangInput: List<SlangEntry>
                    val addedSlang: List<SlangEntry>
                    when (mode) {
                        ImportMode.MERGE -> {
                            val existingIds = currentSlang.map { it.id }.toSet()
                            val existingWords = currentSlang.map { it.word }.toSet()
                            addedSlang = backup.slangEntries.filter { entry ->
                                entry.id !in existingIds && entry.word !in existingWords
                            }
                            mergedSlangInput = currentSlang + addedSlang
                        }

                        ImportMode.REPLACE -> {
                            addedSlang = backup.slangEntries
                            mergedSlangInput = backup.slangEntries
                        }
                    }

                    // Ambas escrituras sin notificar por separado: una sola
                    // recarga de gramática al final.
                    CommandRepository.saveCommands(app, mergedCommands, notifyService = false)
                    val normalizedSlang = SlangDictionaryRepository.saveEntries(
                        app,
                        mergedSlangInput,
                        notifyService = false
                    )
                    GrammarRevision.bump(app)
                    VoiceListenerService.notifyGrammarChanged(app)
                    ImportApplyResult(
                        commands = mergedCommands,
                        slangEntries = normalizedSlang,
                        importedCommands = addedCommands.size,
                        importedAliases = addedSlang.sumOf { it.aliases.size }
                    )
                }
                _commands.value = result.commands
                _slangEntries.value = result.slangEntries
                refreshGrammarStats()
                val modeLabel = if (mode == ImportMode.MERGE) "Combinar" else "Reemplazar"
                showToast(
                    "Respaldo importado ($modeLabel): ${result.importedCommands} comandos y " +
                        "${result.importedAliases} alias."
                )
            } catch (e: Exception) {
                showToast(
                    "No se pudo guardar el respaldo importado: " +
                        (e.message?.takeIf { it.isNotBlank() } ?: "error desconocido")
                )
            }
        }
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

    companion object {
        // 6 pasadas (3 textos × 2 repeticiones); cada pasada dura como máximo 30 s.
        private const val VOICE_KEY_CAPTURE_PASS_MAX_MS = 30_000L
    }
}
