package com.asistvoz.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.asistvoz.app.BuildConfig
import com.asistvoz.app.audio.ListenerStatus
import com.asistvoz.app.audio.VoiceKeyCalibrator
import com.asistvoz.app.data.ActionType
import com.asistvoz.app.data.BackupRepository
import com.asistvoz.app.data.CountryCodeRepository
import com.asistvoz.app.data.GrammarStats
import com.asistvoz.app.data.ImportMode
import com.asistvoz.app.data.SlangEntry
import com.asistvoz.app.data.TextNormalizer
import com.asistvoz.app.data.VoiceCommand
import com.asistvoz.app.data.expandedAliasPhrases
import com.asistvoz.app.overlay.ScreenPointPickerState
import com.asistvoz.app.ui.theme.NeonPreset
import com.asistvoz.app.ui.theme.ThemeColorRepository
import com.asistvoz.app.ui.theme.neonGlow
import com.asistvoz.app.update.AppUpdater
import kotlinx.coroutines.delay
import org.json.JSONArray
import java.util.Locale
import kotlin.math.roundToInt

private enum class MainSection {
    COMMANDS,
    DICTIONARY,
    PANEL
}

private data class ListeningVisual(
    val title: String,
    val subtitle: String,
    val container: Color,
    val content: Color,
    val icon: ImageVector?,
    val iconTint: Color,
    val iconBackground: Color,
    val showSpinner: Boolean,
    val enabled: Boolean,
    val badge: String? = null,
    val borderColor: Color? = null,
    val neon: Boolean = false
)

@Composable
fun MainScreen(viewModel: MainViewModel) {
    val onboardingVisible by viewModel.onboardingVisible.collectAsStateWithLifecycle()
    if (onboardingVisible) {
        OnboardingScreen(viewModel = viewModel)
        return
    }
    val context = LocalContext.current
    val voice by viewModel.voiceState.collectAsStateWithLifecycle()
    val model by viewModel.modelState.collectAsStateWithLifecycle()
    val commands by viewModel.commands.collectAsStateWithLifecycle()
    val slangEntries by viewModel.slangEntries.collectAsStateWithLifecycle()
    val aliasCaptureState by viewModel.aliasCaptureState.collectAsStateWithLifecycle()
    val ignoringBattery by viewModel.ignoringBatteryOptimizations.collectAsStateWithLifecycle()
    val accessibilityEnabled by viewModel.accessibilityEnabled.collectAsStateWithLifecycle()
    val ignoreMultimedia by viewModel.ignoreMultimedia.collectAsStateWithLifecycle()
    val activationEnabled by viewModel.activationEnabled.collectAsStateWithLifecycle()
    val activationWords by viewModel.activationWords.collectAsStateWithLifecycle()
    val hasKeywordTemplates by viewModel.hasKeywordTemplates.collectAsStateWithLifecycle()
    val keywordTemplateCount by viewModel.keywordTemplateCount.collectAsStateWithLifecycle()
    val keywordTemplateCaptureState by viewModel.keywordTemplateCaptureState
        .collectAsStateWithLifecycle()
    val wakeDtwThreshold by viewModel.wakeDtwThreshold.collectAsStateWithLifecycle()
    val voiceKeyOnStage1 by viewModel.voiceKeyOnStage1.collectAsStateWithLifecycle()
    val floatingBubbleEnabled by viewModel.floatingBubbleEnabled.collectAsStateWithLifecycle()
    val voiceKeyEnabled by viewModel.voiceKeyEnabled.collectAsStateWithLifecycle()
    val voiceKeyThreshold by viewModel.voiceKeyThreshold.collectAsStateWithLifecycle()
    val hasVoiceKeyVector by viewModel.hasVoiceKeyVector.collectAsStateWithLifecycle()
    val voiceKeyCaptureState by viewModel.voiceKeyCaptureState.collectAsStateWithLifecycle()
    val sherpaVoiceEnabled by viewModel.sherpaVoiceEnabled.collectAsStateWithLifecycle()
    val sherpaVoiceThreshold by viewModel.sherpaVoiceThreshold.collectAsStateWithLifecycle()
    val hasSherpaEmbeddings by viewModel.hasSherpaEmbeddings.collectAsStateWithLifecycle()
    val sherpaEmbeddingCount by viewModel.sherpaEmbeddingCount.collectAsStateWithLifecycle()
    val sherpaVoiceCaptureState by viewModel.sherpaVoiceCaptureState
        .collectAsStateWithLifecycle()
    val sherpaAudioImportState by viewModel.sherpaAudioImportState
        .collectAsStateWithLifecycle()
    val pendingImport by viewModel.pendingImport.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val isScreenKeptOn by viewModel.isScreenKeptOn.collectAsStateWithLifecycle()
    val accentHex by ThemeColorRepository.accentHex.collectAsStateWithLifecycle()
    val countryCode by viewModel.countryCode.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var section by remember { mutableStateOf(MainSection.COMMANDS) }
    var showEditor by remember { mutableStateOf(false) }
    var editingCommand by remember { mutableStateOf<VoiceCommand?>(null) }
    var commandToDelete by remember { mutableStateOf<VoiceCommand?>(null) }
    var showSlangEditor by remember { mutableStateOf(false) }
    var editingSlang by remember { mutableStateOf<SlangEntry?>(null) }
    var slangToDelete by remember { mutableStateOf<SlangEntry?>(null) }
    var showGrammarDialog by remember { mutableStateOf(false) }
    var showVoiceKeyDialog by remember { mutableStateOf(false) }
    var showKeywordTemplateDialog by remember { mutableStateOf(false) }
    var showSherpaVoiceDialog by remember { mutableStateOf(false) }
    var showColorDialog by remember { mutableStateOf(false) }
    var pendingAudioImportUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var showAudioImportModeDialog by remember { mutableStateOf(false) }
    var showAudioImportDialog by remember { mutableStateOf(false) }

    // --- Lanzadores de permisos y ajustes ---

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val micGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED || result[Manifest.permission.RECORD_AUDIO] == true
        if (micGranted) {
            viewModel.startListening()
        } else {
            viewModel.showMessage("Se necesita el permiso de micrófono para activar la escucha.")
        }
    }

    val callPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            viewModel.showMessage("Sin permiso de llamadas: los comandos de llamada abrirán el marcador.")
        }
    }

    val installSettingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.onInstallPermissionResult()
    }

    // Storage Access Framework: sin permisos invasivos de almacenamiento.
    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) viewModel.exportBackup(uri)
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.prepareImportBackup(uri)
    }

    val audioImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            pendingAudioImportUris = uris
            showAudioImportModeDialog = true
        }
    }

    // Permiso «Mostrar sobre otras aplicaciones» para la burbuja flotante.
    val floatingBubblePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        if (Settings.canDrawOverlays(context)) {
            viewModel.setFloatingBubbleEnabled(true)
        } else {
            viewModel.showMessage(
                "Sin permiso «Mostrar sobre otras aplicaciones» no se puede mostrar la burbuja."
            )
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message, withDismissAction = true)
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.toasts.collect { message ->
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.openInstallSettings.collect {
            val intent = AppUpdater.unknownSourcesSettingsIntent(context.packageName)
            try {
                installSettingsLauncher.launch(intent)
            } catch (e: Exception) {
                viewModel.onInstallSettingsLaunchFailed(e.message)
            }
        }
    }

    val closeEditor: () -> Unit = {
        showEditor = false
        editingCommand = null
        ScreenPointPickerState.consume()
    }

    val openNewSlang: () -> Unit = {
        viewModel.resetAliasCapture()
        editingSlang = null
        showSlangEditor = true
    }

    val openEditSlang: (SlangEntry) -> Unit = { entry ->
        viewModel.resetAliasCapture()
        editingSlang = entry
        showSlangEditor = true
    }

    val closeSlangEditor: () -> Unit = {
        viewModel.resetAliasCapture()
        showSlangEditor = false
        editingSlang = null
    }

    val onToggleListening: () -> Unit = {
        val active = voice.status == ListenerStatus.LISTENING || voice.status == ListenerStatus.LOADING
        if (active) {
            viewModel.stopListening()
        } else if (!model.isReady) {
            viewModel.showMessage(
                model.error ?: "El modelo de voz aún se está preparando. Espera un momento."
            )
        } else {
            val missing = buildList {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    add(Manifest.permission.RECORD_AUDIO)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    add(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            if (missing.isEmpty()) {
                viewModel.startListening()
            } else {
                permissionLauncher.launch(missing.toTypedArray())
            }
        }
    }

    // --- Estado visual del botón central ---

    val colors = MaterialTheme.colorScheme
    val modelBusy = model.isPreparing || (!model.isReady && model.error == null)
    val visual = when {
        model.error != null -> ListeningVisual(
            title = "Modelo no disponible",
            subtitle = "Revisa el aviso de abajo para reintentar la carga",
            container = colors.errorContainer,
            content = colors.onErrorContainer,
            icon = Icons.Default.Warning,
            iconTint = colors.onErrorContainer,
            iconBackground = colors.onErrorContainer.copy(alpha = 0.14f),
            showSpinner = false,
            enabled = false
        )

        modelBusy -> ListeningVisual(
            title = "Cargando modelo…",
            subtitle = "Preparando el reconocimiento de voz offline (solo la primera vez)",
            container = colors.surfaceVariant,
            content = colors.onSurface,
            icon = null,
            iconTint = colors.primary,
            iconBackground = colors.primary.copy(alpha = 0.14f),
            showSpinner = true,
            enabled = false
        )

        voice.status == ListenerStatus.LISTENING -> ListeningVisual(
            title = "Escuchando",
            subtitle = "Toca para detener la escucha",
            container = colors.surfaceContainer,
            content = colors.primary,
            icon = Icons.Default.Stop,
            iconTint = colors.primary,
            iconBackground = colors.primary.copy(alpha = 0.10f),
            showSpinner = false,
            enabled = true,
            badge = "Servicio en primer plano activo",
            borderColor = colors.primary,
            neon = true
        )

        voice.status == ListenerStatus.LOADING -> ListeningVisual(
            title = "Cargando modelo…",
            subtitle = "Iniciando el reconocedor de voz offline…",
            container = colors.surfaceVariant,
            content = colors.onSurface,
            icon = null,
            iconTint = colors.primary,
            iconBackground = colors.primary.copy(alpha = 0.14f),
            showSpinner = true,
            enabled = true
        )

        voice.status == ListenerStatus.ERROR -> ListeningVisual(
            title = "Escucha detenida",
            subtitle = "Toca para reintentar",
            container = colors.errorContainer,
            content = colors.onErrorContainer,
            icon = Icons.Default.ErrorOutline,
            iconTint = colors.onErrorContainer,
            iconBackground = colors.onErrorContainer.copy(alpha = 0.14f),
            showSpinner = false,
            enabled = true
        )

        else -> ListeningVisual(
            title = "Detenido",
            subtitle = "Toca para activar la escucha",
            container = colors.surface,
            content = colors.onSurface,
            icon = Icons.Default.Mic,
            iconTint = colors.primary,
            iconBackground = colors.primary.copy(alpha = 0.14f),
            showSpinner = false,
            enabled = true,
            borderColor = colors.primary.copy(alpha = 0.55f)
        )
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = colors.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        floatingActionButton = {
            if (section != MainSection.PANEL) {
                FloatingActionButton(
                    onClick = {
                        if (section == MainSection.COMMANDS) {
                            ScreenPointPickerState.consume()
                            editingCommand = null
                            showEditor = true
                        } else {
                            openNewSlang()
                        }
                    },
                    modifier = Modifier.neonGlow(
                        cornerRadius = 16.dp,
                        glowRadius = 22.dp,
                        color = colors.primary,
                        alpha = 0.65f
                    ),
                    containerColor = colors.primary,
                    contentColor = colors.onPrimary
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = if (section == MainSection.COMMANDS) {
                            "Añadir comando"
                        } else {
                            "Añadir entrada de jerga"
                        }
                    )
                }
            }
        }
    ) { innerPadding ->
        if (section == MainSection.PANEL) {
            val panelCommands = commands.filter { it.mostrarEnPanel }
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 112.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Header(
                        versionName = BuildConfig.VERSION_NAME,
                        onExportBackup = {
                            exportBackupLauncher.launch(BackupRepository.DEFAULT_FILE_NAME)
                        },
                        onImportBackup = {
                            importBackupLauncher.launch(arrayOf("application/json"))
                        },
                        onOpenColor = { showColorDialog = true },
                        onOpenOnboarding = { viewModel.openOnboarding() }
                    )
                }

                item(span = { GridItemSpan(maxLineSpan) }) {
                    SectionSwitcher(
                        selected = section,
                        onSelect = { section = it }
                    )
                }

                if (voice.isRepeating) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        LoopStopBanner(onStop = { viewModel.stopLoop() })
                    }
                }

                item(span = { GridItemSpan(maxLineSpan) }) {
                    PanelHeader(count = panelCommands.size)
                }

                item(span = { GridItemSpan(maxLineSpan) }) {
                    PanelScreenQuickControls(
                        screenKeptOn = isScreenKeptOn,
                        onKeepScreenOn = { viewModel.runQuickAction(ActionType.KEEP_SCREEN_ON) },
                        onAllowScreenOff = { viewModel.runQuickAction(ActionType.ALLOW_SCREEN_OFF) }
                    )
                }

                if (panelCommands.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        EmptyPanelCard()
                    }
                } else {
                    gridItems(items = panelCommands, key = { it.id }) { command ->
                        PanelCommandButton(
                            command = command,
                            onClick = { viewModel.runCommand(command) }
                        )
                    }
                }

                item(span = { GridItemSpan(maxLineSpan) }) {
                    FooterCard(
                        versionName = BuildConfig.VERSION_NAME,
                        isChecking = updateState.isChecking,
                        onCheckUpdate = { viewModel.checkForUpdates(manual = true) }
                    )
                }
            }
        } else {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Header(
                    versionName = BuildConfig.VERSION_NAME,
                    onExportBackup = {
                        exportBackupLauncher.launch(BackupRepository.DEFAULT_FILE_NAME)
                    },
                    onImportBackup = {
                        importBackupLauncher.launch(arrayOf("application/json"))
                    },
                    onOpenColor = { showColorDialog = true },
                    onOpenOnboarding = { viewModel.openOnboarding() }
                )
            }

            item {
                SectionSwitcher(
                    selected = section,
                    onSelect = { section = it }
                )
            }

            if (voice.isRepeating) {
                item {
                    LoopStopBanner(onStop = { viewModel.stopLoop() })
                }
            }

            if (section == MainSection.COMMANDS) {
                item {
                    ListeningControlCard(visual = visual, onClick = onToggleListening)
                }

                if (model.error != null) {
                    item {
                        ModelErrorCard(
                            message = model.error.orEmpty(),
                            onRetry = { viewModel.retryPrepareModel() }
                        )
                    }
                } else if (model.isPreparing) {
                    item {
                        Text(
                            text = "La primera vez se extrae el modelo de español (~40 MB) en el almacenamiento interno. No se necesita internet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp)
                        )
                    }
                }

                if (voice.status == ListenerStatus.ERROR && !voice.errorMessage.isNullOrBlank()) {
                    item {
                        ServiceErrorCard(message = voice.errorMessage.orEmpty())
                    }
                }

                if (voice.feedback.isNotBlank()) {
                    item {
                        FeedbackCard(
                            feedback = voice.feedback,
                            aliasMatch = voice.aliasMatch
                        )
                    }
                }

                item {
                    LastPhraseCard(
                        lastPhrase = voice.lastPhrase,
                        aliasMatch = voice.aliasMatch,
                        noMatchMessage = voice.noMatchMessage,
                        status = voice.status,
                        grammarStats = voice.grammarStats,
                        freeMode = voice.freeMode,
                        voiceKeyEnabled = voiceKeyEnabled,
                        voiceSimilarityPercent = voice.lastVoiceSimilarityPercent,
                        wakeDiagnostic = voice.wakeDiagnostic,
                        onShowGrammar = { showGrammarDialog = true }
                    )
                }

                item {
                    IgnoreMultimediaCard(
                        enabled = ignoreMultimedia,
                        onToggle = { viewModel.setIgnoreMultimedia(it) }
                    )
                }

                item {
                    WakeWordCard(
                        activationEnabled = activationEnabled,
                        activationWords = activationWords,
                        onToggleActivation = { viewModel.setActivationEnabled(it) },
                        onSaveActivationWords = { viewModel.setActivationWords(it) }
                    )
                }

                item {
                    CountryCodeCard(
                        countryCode = countryCode,
                        onSave = { viewModel.setCountryCode(it) }
                    )
                }

                item {
                    SherpaVoiceKeyCard(
                        enabled = sherpaVoiceEnabled,
                        threshold = sherpaVoiceThreshold,
                        hasEmbeddings = hasSherpaEmbeddings,
                        embeddingCount = sherpaEmbeddingCount,
                        captureState = sherpaVoiceCaptureState,
                        onToggle = { viewModel.setSherpaVoiceEnabled(it) },
                        onThresholdChange = { viewModel.setSherpaVoiceThreshold(it) },
                        onCapture = {
                            showSherpaVoiceDialog = true
                            viewModel.captureSherpaVoice()
                        },
                        onCaptureExtra = {
                            showSherpaVoiceDialog = true
                            viewModel.captureSherpaExtraTake()
                        },
                        onImportAudio = {
                            audioImportLauncher.launch(arrayOf("audio/*", "application/ogg"))
                        },
                        onClear = { viewModel.clearSherpaVoiceKey() }
                    )
                }

                item {
                    FloatingBubbleCard(
                        enabled = floatingBubbleEnabled,
                        onToggle = { enabled ->
                            if (!enabled) {
                                viewModel.setFloatingBubbleEnabled(false)
                            } else if (Settings.canDrawOverlays(context)) {
                                viewModel.setFloatingBubbleEnabled(true)
                            } else {
                                val intent = Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:${context.packageName}")
                                )
                                runCatching { floatingBubblePermissionLauncher.launch(intent) }
                                    .onFailure {
                                        viewModel.showMessage(
                                            "No se pudieron abrir los ajustes de «Mostrar sobre otras aplicaciones»."
                                        )
                                    }
                            }
                        }
                    )
                }

                if (!ignoringBattery) {
                    item {
                        BatteryOptimizationCard(onOptimize = { viewModel.requestIgnoreBatteryOptimizations() })
                    }
                }

                if (!accessibilityEnabled) {
                    item {
                        AccessibilityCard(onEnable = { viewModel.openAccessibilitySettings() })
                    }
                }

                item {
                    CommandsHeader(count = commands.size)
                }

                if (commands.isEmpty()) {
                    item {
                        EmptyCommandsCard()
                    }
                } else {
                    items(items = commands, key = { it.id }) { command ->
                        CommandCard(
                            command = command,
                            slangEntries = slangEntries,
                            onTest = { viewModel.runCommand(command) },
                            onEdit = {
                                ScreenPointPickerState.consume()
                                editingCommand = command
                                showEditor = true
                            },
                            onDelete = { commandToDelete = command }
                        )
                    }
                }
            } else {
                item {
                    DictionaryHeader(count = slangEntries.size)
                }

                if (slangEntries.isEmpty()) {
                    item {
                        EmptyDictionaryCard()
                    }
                } else {
                    items(items = slangEntries, key = { it.id }) { entry ->
                        SlangCard(
                            entry = entry,
                            onEdit = { openEditSlang(entry) },
                            onDelete = { slangToDelete = entry }
                        )
                    }
                }

                item {
                    DictionaryInfoCard()
                }
            }

            item {
                FooterCard(
                    versionName = BuildConfig.VERSION_NAME,
                    isChecking = updateState.isChecking,
                    onCheckUpdate = { viewModel.checkForUpdates(manual = true) }
                )
            }
        }
        }
    }

    if (showEditor) {
        CommandEditorDialog(
            command = editingCommand,
            onDismiss = closeEditor,
            onSave = { command ->
                viewModel.saveCommand(command)
                closeEditor()
            },
            onRequestCallPermission = {
                callPermissionLauncher.launch(Manifest.permission.CALL_PHONE)
            }
        )
    }

    commandToDelete?.let { command ->
        AlertDialog(
            onDismissRequest = { commandToDelete = null },
            title = { Text("¿Eliminar comando?") },
            text = {
                Text(
                    "Se eliminará el comando con las frases " +
                        command.phrases.joinToString(", ") { "«$it»" } +
                        ". Esta acción no se puede deshacer."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteCommand(command.id)
                        commandToDelete = null
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text("Eliminar")
                }
            },
            dismissButton = {
                TextButton(onClick = { commandToDelete = null }) {
                    Text("Cancelar")
                }
            }
        )
    }

    if (showSlangEditor) {
        SlangEditorDialog(
            entry = editingSlang,
            captureState = aliasCaptureState,
            onDismiss = closeSlangEditor,
            onSave = { entry ->
                viewModel.saveSlangEntry(entry)
                closeSlangEditor()
            },
            onRecordAlias = { viewModel.captureSlangAlias() },
            onStopCapture = { viewModel.stopAliasCapture() },
            onConsumeCapture = { viewModel.resetAliasCapture() }
        )
    }

    slangToDelete?.let { entry ->
        val aliasesText = if (entry.aliases.isEmpty()) {
            "sin alias"
        } else {
            "con los alias " + entry.aliases.joinToString(", ") { "«$it»" }
        }
        AlertDialog(
            onDismissRequest = { slangToDelete = null },
            title = { Text("¿Eliminar entrada de jerga?") },
            text = {
                Text(
                    "Se eliminará «${entry.word}» ($aliasesText). " +
                        "La gramática de Vosk se recargará sin estas variantes."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteSlangEntry(entry.id)
                        slangToDelete = null
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text("Eliminar")
                }
            },
            dismissButton = {
                TextButton(onClick = { slangToDelete = null }) {
                    Text("Cancelar")
                }
            }
        )
    }

    if (showGrammarDialog) {
        val grammarPhrases = remember(voice.activeGrammarJson) {
            parseGrammarPhrases(voice.activeGrammarJson)
        }
        AlertDialog(
            onDismissRequest = { showGrammarDialog = false },
            title = { Text("Gramática activa") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = "${voice.grammarStats.phraseCount} frases | " +
                            "${voice.grammarStats.aliasCount} alias",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "El motor en 2 etapas detecta la palabra clave por audio en reposo " +
                            "y solo entonces aplica esta gramática restringida durante 5 s. " +
                            "Esta lista es informativa.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(8.dp))
                    if (grammarPhrases.isEmpty()) {
                        Text(
                            text = "No hay frases en la gramática todavía.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        grammarPhrases.forEachIndexed { index, phrase ->
                            Text(
                                text = "${index + 1}. $phrase",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showGrammarDialog = false }) {
                    Text("Cerrar")
                }
            }
        )
    }

    if (showVoiceKeyDialog) {
        VoiceKeyCalibrationDialog(
            state = voiceKeyCaptureState,
            onRetry = { viewModel.captureVoiceKey() },
            onCancel = {
                viewModel.cancelVoiceKeyCapture()
                showVoiceKeyDialog = false
            },
            onClose = {
                viewModel.resetVoiceKeyCaptureState()
                showVoiceKeyDialog = false
            }
        )
    }

    if (showKeywordTemplateDialog) {
        KeywordTemplateDialog(
            state = keywordTemplateCaptureState,
            onRetry = { viewModel.captureKeywordTemplates() },
            onCancel = {
                viewModel.cancelKeywordTemplateCapture()
                showKeywordTemplateDialog = false
            },
            onClose = {
                viewModel.resetKeywordTemplateCaptureState()
                showKeywordTemplateDialog = false
            }
        )
    }

    if (showSherpaVoiceDialog) {
        SherpaVoiceCalibrationDialog(
            state = sherpaVoiceCaptureState,
            onRetry = { viewModel.captureSherpaVoice() },
            onCancel = {
                viewModel.cancelSherpaVoiceCapture()
                showSherpaVoiceDialog = false
            },
            onClose = {
                viewModel.resetSherpaVoiceCaptureState()
                showSherpaVoiceDialog = false
            }
        )
    }

    if (showAudioImportModeDialog && pendingAudioImportUris.isNotEmpty()) {
        SherpaAudioImportModeDialog(
            fileCount = pendingAudioImportUris.size,
            onDismiss = {
                showAudioImportModeDialog = false
                pendingAudioImportUris = emptyList()
            },
            onConfirm = { replace ->
                val uris = pendingAudioImportUris
                showAudioImportModeDialog = false
                pendingAudioImportUris = emptyList()
                if (uris.isNotEmpty()) {
                    showAudioImportDialog = true
                    viewModel.importSherpaVoiceAudios(uris, replace)
                }
            }
        )
    }

    if (showAudioImportDialog) {
        SherpaAudioImportDialog(
            state = sherpaAudioImportState,
            onCancel = {
                viewModel.cancelSherpaAudioImport()
                showAudioImportDialog = false
            },
            onClose = {
                viewModel.resetSherpaAudioImportState()
                showAudioImportDialog = false
            }
        )
    }

    if (showColorDialog) {
        NeonColorDialog(
            currentHex = accentHex,
            onSelectPreset = { preset ->
                ThemeColorRepository.setAccent(context, preset.hex, preset.alias)
            },
            onApplyCustom = { hex ->
                ThemeColorRepository.setAccent(context, hex, null)
            },
            onDismiss = { showColorDialog = false }
        )
    }

    pendingImport?.let { info ->
        AlertDialog(
            onDismissRequest = { viewModel.cancelImport() },
            title = { Text("Importar respaldo") },
            text = {
                Text(
                    "El archivo contiene ${info.commandCount} comando(s) y " +
                        "${info.slangCount} entrada(s) de jerga (${info.aliasCount} alias).\n\n" +
                        "¿Quieres combinar (agregar solo lo que no exista) o reemplazar todo lo actual?"
                )
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        onClick = { viewModel.applyImport(ImportMode.MERGE) }
                    ) {
                        Text("Combinar")
                    }
                    TextButton(
                        onClick = { viewModel.applyImport(ImportMode.REPLACE) },
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Text("Reemplazar todo")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.cancelImport() }) {
                    Text("Cancelar")
                }
            }
        )
    }

    if (updateState.info != null) {
        UpdateDialog(
            state = updateState,
            currentVersion = BuildConfig.VERSION_NAME,
            onDismiss = { viewModel.dismissUpdateDialog() },
            onUpdateClick = {
                if (updateState.downloadedApk != null) {
                    viewModel.installDownloadedUpdate()
                } else {
                    viewModel.downloadUpdate()
                }
            }
        )
    }
}

@Composable
private fun Header(
    versionName: String,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onOpenColor: () -> Unit,
    onOpenOnboarding: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "AsistVoz",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Comandos de voz offline, sin anuncios ni suscripciones",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(10.dp))
        Surface(
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
        ) {
            Text(
                text = "v$versionName",
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
        IconButton(onClick = onOpenColor) {
            Icon(
                imageVector = Icons.Default.Palette,
                contentDescription = "Color de neón",
                tint = MaterialTheme.colorScheme.primary
            )
        }
        Box {
            IconButton(onClick = { menuExpanded = true }) {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = "Respaldo de comandos y jerga",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false }
            ) {
                DropdownMenuItem(
                    text = { Text("Exportar respaldo") },
                    onClick = {
                        menuExpanded = false
                        onExportBackup()
                    }
                )
                DropdownMenuItem(
                    text = { Text("Importar respaldo") },
                    onClick = {
                        menuExpanded = false
                        onImportBackup()
                    }
                )
                DropdownMenuItem(
                    text = { Text("Ver tutorial de bienvenida") },
                    onClick = {
                        menuExpanded = false
                        onOpenOnboarding()
                    }
                )
            }
        }
    }
}

@Composable
private fun ListeningControlCard(
    visual: ListeningVisual,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(28.dp)
    var cardModifier = Modifier
        .fillMaxWidth()
    if (visual.neon) {
        cardModifier = cardModifier
            .neonGlow(
                cornerRadius = 28.dp,
                glowRadius = 24.dp,
                color = MaterialTheme.colorScheme.primary,
                alpha = 0.6f
            )
    }
    cardModifier = cardModifier
        .clip(shape)
        .clickable(
            enabled = visual.enabled,
            role = Role.Button,
            onClick = onClick
        )
    Surface(
        modifier = cardModifier,
        shape = shape,
        color = visual.container,
        contentColor = visual.content,
        border = visual.borderColor?.let {
            BorderStroke(if (visual.neon) 1.5.dp else 1.dp, it)
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            var circleModifier = Modifier.size(78.dp)
            if (visual.neon) {
                circleModifier = circleModifier.neonGlow(
                    cornerRadius = 39.dp,
                    glowRadius = 20.dp,
                    color = MaterialTheme.colorScheme.primary,
                    alpha = 0.7f
                )
            }
            circleModifier = circleModifier
                .clip(CircleShape)
                .background(visual.iconBackground)
                .then(
                    if (visual.neon) {
                        Modifier.border(1.5.dp, visual.iconTint, CircleShape)
                    } else {
                        Modifier
                    }
                )
            Box(
                modifier = circleModifier,
                contentAlignment = Alignment.Center
            ) {
                if (visual.showSpinner) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(38.dp),
                        color = visual.iconTint,
                        strokeWidth = 3.dp
                    )
                } else if (visual.icon != null) {
                    Icon(
                        imageVector = visual.icon,
                        contentDescription = null,
                        modifier = Modifier.size(38.dp),
                        tint = visual.iconTint
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            Text(
                text = visual.title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = visual.content,
                textAlign = TextAlign.Center
            )

            Spacer(Modifier.height(4.dp))

            Text(
                text = visual.subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = visual.content.copy(alpha = 0.8f),
                textAlign = TextAlign.Center
            )

            if (visual.badge != null) {
                Spacer(Modifier.height(12.dp))
                Surface(
                    shape = RoundedCornerShape(50),
                    color = visual.content.copy(alpha = 0.16f),
                    contentColor = visual.content
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(visual.content)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = visual.badge,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ModelErrorCard(
    message: String,
    onRetry: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "No se pudo cargar el modelo de voz",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.9f)
            )
            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = onRetry,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.55f)),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                )
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text("Reintentar carga")
            }
        }
    }
}

@Composable
private fun ServiceErrorCard(message: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Default.ErrorOutline,
                contentDescription = null,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(10.dp))
            Column {
                Text(
                    text = "La escucha se detuvo",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.9f)
                )
            }
        }
    }
}

@Composable
private fun FeedbackCard(feedback: String, aliasMatch: String = "") {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.CheckCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = feedback,
                    style = MaterialTheme.typography.bodyMedium
                )
                if (aliasMatch.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = aliasMatch,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
private fun LastPhraseCard(
    lastPhrase: String,
    aliasMatch: String,
    noMatchMessage: String,
    status: ListenerStatus,
    grammarStats: GrammarStats,
    freeMode: Boolean,
    voiceKeyEnabled: Boolean,
    voiceSimilarityPercent: Int?,
    wakeDiagnostic: String,
    onShowGrammar: () -> Unit
) {
    val hasPhrase = lastPhrase.isNotBlank()
    val isUnknown = lastPhrase == "[unk]" || lastPhrase == "(no reconocido)"
    val helper = when {
        hasPhrase && !isUnknown && noMatchMessage.isNotBlank() -> noMatchMessage
        hasPhrase && !isUnknown -> "Así es como Vosk está entendiendo tu voz."
        hasPhrase && isUnknown -> "Vosk oyó voz pero no coincidió con tus comandos."
        status == ListenerStatus.LISTENING -> "Di la palabra de activación y después tu comando."
        status == ListenerStatus.LOADING -> "La tarjeta se actualizará en cuanto Vosk reconozca algo."
        else -> "Activa la escucha para empezar a probar tus comandos."
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Mic,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "ÚLTIMA FRASE DETECTADA",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = if (hasPhrase) lastPhrase else "Aún no se ha detectado ninguna frase.",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = if (hasPhrase && !isUnknown) FontWeight.SemiBold else FontWeight.Normal,
                color = when {
                    !hasPhrase -> MaterialTheme.colorScheme.onSurfaceVariant
                    isUnknown -> MaterialTheme.colorScheme.onSurfaceVariant
                    else -> MaterialTheme.colorScheme.onSurface
                }
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = helper,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (aliasMatch.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = aliasMatch,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            if (wakeDiagnostic.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = wakeDiagnostic,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f)
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Motor en 1 paso: gramática restringida + palabra de activación | " +
                    "${grammarStats.phraseCount} frases configuradas | " +
                    "${grammarStats.aliasCount} alias",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
            )
            TextButton(
                onClick = onShowGrammar,
                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp),
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.primary
                )
            ) {
                Text(
                    text = "Ver gramática activa",
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
    }
}

@Composable
private fun FreeModeCard(
    enabled: Boolean,
    onToggle: (Boolean) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Modo libre (sin gramática)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (enabled) {
                        "Activo por defecto y guardado: Vosk usa Recognizer(model, 16000f) sin gramática " +
                            "para escuchar libremente sin forzar las palabras hacia tus comandos."
                    } else {
                        "Desactivado: Vosk usa la gramática restringida de tus comandos. " +
                            "Actívalo para escuchar sin gramática; la preferencia se guarda en el teléfono."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(12.dp))
            Switch(
                checked = enabled,
                onCheckedChange = onToggle
            )
        }
    }
}

@Composable
private fun IgnoreMultimediaCard(
    enabled: Boolean,
    onToggle: (Boolean) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(20.dp)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        color = colors.surface,
        contentColor = colors.onSurface,
        border = BorderStroke(
            1.dp,
            if (enabled) colors.primary.copy(alpha = 0.65f) else colors.outlineVariant
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Ignorar si hay video/música sonando",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (enabled) {
                        "Activo y guardado: si AudioManager.isMusicActive() detecta audio " +
                            "(Reels, TikTok, YouTube, música), no se ejecutan comandos salvo los de " +
                            "control de música, volumen y modo silencio. Verás «Ignorado: multimedia activa»."
                    } else {
                        "Desactivado: los comandos se ejecutan aunque el altavoz esté reproduciendo " +
                            "video o música. Actívalo para evitar que Reels o TikTok disparen acciones."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(12.dp))
            Switch(
                checked = enabled,
                onCheckedChange = onToggle
            )
        }
    }
}

@Composable
private fun WakeWordCard(
    activationEnabled: Boolean,
    activationWords: String,
    onToggleActivation: (Boolean) -> Unit,
    onSaveActivationWords: (String) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(20.dp)
    var wordsDraft by remember(activationWords) { mutableStateOf(activationWords) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        color = colors.surface,
        contentColor = colors.onSurface,
        border = BorderStroke(
            1.dp,
            if (activationEnabled) colors.primary.copy(alpha = 0.65f) else colors.outlineVariant
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Text(
                text = "Palabra de activación",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Escucha continua en un solo paso: Vosk usa gramática restringida con tus " +
                    "comandos reales + alias del diccionario. Di la palabra de activación antes " +
                    "del comando (ej. «asistente apaga» o «compu enciende»).",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Exigir palabra de activación",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "Si la desactivas, la escucha continua no ejecuta comandos sola: " +
                            "usa la burbuja verde o el Tile de Ajustes Rápidos (5 s).",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(
                    checked = activationEnabled,
                    onCheckedChange = onToggleActivation
                )
            }
            if (activationEnabled) {
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = wordsDraft,
                    onValueChange = { wordsDraft = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Palabras de activación (separadas por coma)") },
                    supportingText = {
                        Text(
                            "Por defecto: asistente, compu. Si escribes jarvis se añaden sus " +
                                "variantes (yarvis, yarbis, jarbis, yaris, jaris, ya vis, ya bis, " +
                                "arvis, arbis); puedes editarlas o añadir más."
                        )
                    },
                    singleLine = true
                )
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = { onSaveActivationWords(wordsDraft) },
                    enabled = wordsDraft.isNotBlank() && wordsDraft != activationWords,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Text("Guardar palabras de activación")
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Sin MFCC + DTW ni Llave de voz (SpkModel): solo gramática restringida, " +
                    "coincidencia exacta y filtro de multimedia activa.",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = colors.primary.copy(alpha = 0.9f)
            )
        }
    }
}

@Composable
private fun SherpaVoiceKeyCard(
    enabled: Boolean,
    threshold: Float,
    hasEmbeddings: Boolean,
    embeddingCount: Int,
    captureState: SherpaVoiceCaptureState,
    onToggle: (Boolean) -> Unit,
    onThresholdChange: (Float) -> Unit,
    onCapture: () -> Unit,
    onCaptureExtra: () -> Unit,
    onImportAudio: () -> Unit,
    onClear: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(20.dp)
    var thresholdDraft by remember { mutableStateOf(threshold) }
    LaunchedEffect(threshold) {
        if (thresholdDraft != threshold) thresholdDraft = threshold
    }
    val isRecording = captureState is SherpaVoiceCaptureState.Recording ||
        captureState is SherpaVoiceCaptureState.Preparing

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        color = colors.surface,
        contentColor = colors.onSurface,
        border = BorderStroke(
            1.dp,
            if (enabled && hasEmbeddings) colors.primary.copy(alpha = 0.65f)
            else colors.outlineVariant
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Text(
                text = "Llave de voz (Sherpa-ONNX)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Portero biométrico offline sobre la frase completa «jarvis + comando». " +
                    "Se evalúa después de que Vosk reconoce un comando exacto y antes de ejecutarlo; " +
                    "la burbuja flotante y el Tile siempre lo saltan.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Activar portero de voz (Sherpa-ONNX)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = if (hasEmbeddings) {
                            "Huella lista: $embeddingCount segmentos/tomas normalizadas guardadas " +
                                "(hasta 20 embeddings + centroide maestro)."
                        } else {
                            "Sin huella: graba tu voz o importa audios para poder activarlo."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (hasEmbeddings) colors.primary else colors.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(
                    checked = enabled,
                    onCheckedChange = onToggle,
                    enabled = !isRecording
                )
            }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = onCapture,
                enabled = !isRecording,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Text("Grabar mi voz (6 tomas de 2.5 s)")
            }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(
                onClick = onCaptureExtra,
                enabled = !isRecording,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Text("+ Añadir toma extra")
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "La calibración de 6 tomas cubre voz normal cerca/lejos, tono suave, " +
                    "tono firme rápido, voz casual y pausa. «+ Añadir toma extra» suma una toma " +
                    "sin borrar las anteriores para reforzar un tono.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = onImportAudio,
                enabled = !isRecording,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.primary)
            ) {
                Text("Importar audios de voz (MP3 / WhatsApp)")
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Usa 5–8 audios MP3/OGG de 20 s a 2 min (solo tu voz clara). " +
                    "Máx. 10 segmentos por archivo / 60 en total. Con perfil importado se sugiere " +
                    "umbral 55–70% (tu valor actual no se sobrescribe).",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            OutlinedButton(
                onClick = onClear,
                enabled = hasEmbeddings && !isRecording,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.error)
            ) {
                Text("Borrar huella")
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Umbral de similitud: " +
                    "${(thresholdDraft.coerceIn(0.30f, 0.80f) * 100f).roundToInt()}%",
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant
            )
            Slider(
                value = thresholdDraft.coerceIn(0.30f, 0.80f),
                onValueChange = { thresholdDraft = it.coerceIn(0.30f, 0.80f) },
                onValueChangeFinished = { onThresholdChange(thresholdDraft) },
                valueRange = 0.30f..0.80f
            )
            Text(
                text = "Por defecto 55% (rango 30% a 80%). Baja el umbral si te rechaza tu propia voz; " +
                    "súbelo si acepta voces ajenas.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SherpaAudioImportModeDialog(
    fileCount: Int,
    onDismiss: () -> Unit,
    onConfirm: (Boolean) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    var replace by remember { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Importar audios de voz") },
        text = {
            Column {
                Text(
                    text = "Archivos seleccionados: $fileCount. Se decodificarán de forma nativa a PCM " +
                        "16 kHz mono y se extraerán hasta 10 segmentos válidos por archivo (máx. 60 en total).",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Usa 5–8 audios MP3/OGG de 20 s a 2 min (solo tu voz clara). " +
                        "Máx. 10 segmentos por archivo / 60 en total.",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primary
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "¿Cómo quieres aplicar el perfil importado?",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                ImportModeOption(
                    title = "Reemplazar huella actual",
                    detail = "Sustituye la huella actual por el perfil maestro importado " +
                        "(opción por defecto para un paquete nuevo).",
                    selected = replace,
                    onClick = { replace = true }
                )
                ImportModeOption(
                    title = "Sumar a la huella actual",
                    detail = "Conserva la huella actual y añade los nuevos segmentos " +
                        "(hasta 60 en total).",
                    selected = !replace,
                    onClick = { replace = false }
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Umbral recomendado con perfil importado: 55–70%. " +
                        "No se sobrescribe si ya lo ajustaste manualmente.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(replace) },
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(if (replace) "Reemplazar e importar" else "Sumar e importar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}

@Composable
private fun ImportModeOption(
    title: String,
    detail: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = colors.surfaceVariant,
        border = BorderStroke(
            if (selected) 2.dp else 1.dp,
            if (selected) colors.primary else colors.outlineVariant
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.CheckCircle,
                contentDescription = null,
                tint = if (selected) colors.primary else colors.outlineVariant
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SherpaAudioImportDialog(
    state: SherpaAudioImportState,
    onCancel: () -> Unit,
    onClose: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val processing = state is SherpaAudioImportState.Processing
    Dialog(
        onDismissRequest = { if (!processing) onClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 20.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                color = colors.surface
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp)
                ) {
                    Text(
                        text = when (state) {
                            is SherpaAudioImportState.Success -> "Perfil de voz actualizado"
                            is SherpaAudioImportState.Error -> "No se pudo importar"
                            else -> "Importar audios de voz"
                        },
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(10.dp))
                    when (state) {
                        is SherpaAudioImportState.Processing -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(28.dp),
                                    color = colors.primary,
                                    strokeWidth = 3.dp
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    val progressText = if (state.fileIndex <= 0) {
                                        "Preparando…"
                                    } else {
                                        "Procesando archivo ${state.fileIndex}/${state.totalFiles} — " +
                                            "${state.validSegments} segmentos válidos..."
                                    }
                                    Text(
                                        text = progressText,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    if (state.fileName.isNotBlank()) {
                                        Text(
                                            text = state.fileName,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            val ratio = if (state.totalFiles > 0) {
                                state.fileIndex.toFloat() / state.totalFiles.toFloat()
                            } else {
                                0f
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(colors.surfaceVariant)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(ratio.coerceIn(0f, 1f))
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(colors.primary)
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = "Decodificando con MediaExtractor/MediaCodec en segundo plano " +
                                    "(Dispatchers.Default).",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                            Spacer(Modifier.height(12.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                OutlinedButton(
                                    onClick = onCancel,
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Text("Cancelar")
                                }
                            }
                        }

                        is SherpaAudioImportState.Success -> {
                            Text(
                                text = "${state.addedSegments} segmentos nuevos procesados de " +
                                    "${state.filesProcessed} archivo(s). Total del perfil: " +
                                    "${state.profileSegments} segmentos.",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "Modo: " + if (state.replaced) {
                                    "Reemplazar huella actual"
                                } else {
                                    "Sumado a la huella actual"
                                } + ".",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                            if (state.failedFiles.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = "Archivos omitidos (${state.failedFiles.size}):",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.error
                                )
                                state.failedFiles.forEach { failed ->
                                    Text(
                                        text = "• $failed",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.error
                                    )
                                }
                            } else {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = "Todos los archivos seleccionados se procesaron correctamente.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.primary
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "Umbral sugerido para perfil importado: 55–70% " +
                                    "(actual: ${state.thresholdPercent}%, no se modificó).",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                            Spacer(Modifier.height(16.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                Button(
                                    onClick = onClose,
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Text("Cerrar")
                                }
                            }
                        }

                        is SherpaAudioImportState.Error -> {
                            Text(
                                text = state.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.error
                            )
                            Spacer(Modifier.height(16.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                Button(
                                    onClick = onClose,
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Text("Cerrar")
                                }
                            }
                        }

                        SherpaAudioImportState.Idle -> {
                            Text(
                                text = "Listo.",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Spacer(Modifier.height(16.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                Button(
                                    onClick = onClose,
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Text("Cerrar")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SherpaVoiceCalibrationDialog(
    state: SherpaVoiceCaptureState,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    onClose: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val neonGreen = colors.primary
    val busy = state is SherpaVoiceCaptureState.Preparing ||
        state is SherpaVoiceCaptureState.Recording

    Dialog(
        onDismissRequest = { if (!busy) onClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 20.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                color = colors.surface
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp)
                ) {
                    Text(
                        text = "Grabar mi voz (Sherpa-ONNX)",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Se graban tomas de 2.5 s con tonos variados y se guardan " +
                            "las huellas normalizadas (individuales + centroide) en el dispositivo.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                    Spacer(Modifier.height(16.dp))
                    when (state) {
                        SherpaVoiceCaptureState.Preparing -> {
                            Text(
                                text = "Preparando micrófono y pausando la escucha…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant
                            )
                        }

                        is SherpaVoiceCaptureState.Recording -> {
                            Text(
                                text = "Toma ${state.takeIndex} de ${state.totalTakes} · " +
                                    "${state.secondsLeft} s restantes",
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.primary
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = state.instruction,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onSurface
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Di ahora: «${state.phrase}»",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = neonGreen
                            )
                            Spacer(Modifier.height(10.dp))
                            val total = state.totalTakes.coerceAtLeast(1)
                            val ratio = ((state.takeIndex - 1).coerceAtLeast(0) +
                                if (state.secondsLeft == 0) 1 else 0).toFloat() / total.toFloat()
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(colors.surfaceVariant)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(ratio.coerceIn(0.0f, 1f))
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(colors.primary)
                                )
                            }
                        }

                        is SherpaVoiceCaptureState.Success -> {
                            Text(
                                text = "¡Huella guardada! ${state.count} tomas normalizadas " +
                                    "(individuales + centroide).",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.primary
                            )
                        }

                        is SherpaVoiceCaptureState.Error -> {
                            Text(
                                text = state.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.error
                            )
                        }

                        SherpaVoiceCaptureState.Idle -> {
                            Text(
                                text = "Listo para grabar tu voz.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        when {
                            busy -> {
                                OutlinedButton(
                                    onClick = onCancel,
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Text("Cancelar")
                                }
                            }

                            state is SherpaVoiceCaptureState.Error -> {
                                TextButton(onClick = onClose) {
                                    Text("Cerrar")
                                }
                                Spacer(Modifier.width(8.dp))
                                Button(
                                    onClick = onRetry,
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Text("Reintentar grabación")
                                }
                            }

                            else -> {
                                Button(
                                    onClick = onClose,
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Text("Cerrar")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CountryCodeCard(
    countryCode: String,
    onSave: (String) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    var draft by remember(countryCode) { mutableStateOf(countryCode) }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = colors.surface,
        contentColor = colors.onSurface,
        border = BorderStroke(1.dp, colors.outlineVariant)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                text = "Código de país (WhatsApp)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Se antepone a los números locales en Abrir contacto y Mensaje rápido " +
                    "de WhatsApp. Actual: +$countryCode.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Código de país (ej. +507, +52, +34, +1, +57)") },
                singleLine = true
            )
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for (option in CountryCodeRepository.COMMON_COUNTRIES) {
                    val selected = option.code == countryCode
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable {
                                draft = option.code
                                onSave(option.code)
                            },
                        shape = RoundedCornerShape(50),
                        color = if (selected) colors.primary else colors.surfaceVariant,
                        contentColor = if (selected) colors.onPrimary else colors.onSurface,
                        border = BorderStroke(
                            1.dp,
                            if (selected) colors.primary else colors.outlineVariant
                        )
                    ) {
                        Text(
                            text = "${option.name} +${option.code}",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { onSave(draft) },
                enabled = draft.filter { it.isDigit() }.isNotEmpty() &&
                    draft.filter { it.isDigit() } != countryCode,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("Guardar código de país")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OnboardingScreen(viewModel: MainViewModel) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var page by remember { mutableStateOf(0) }
    var permissionRefresh by remember { mutableStateOf(0) }
    var showVoiceDialog by remember { mutableStateOf(false) }

    val countryCode by viewModel.countryCode.collectAsStateWithLifecycle()
    val activationWords by viewModel.activationWords.collectAsStateWithLifecycle()
    val ignoringBattery by viewModel.ignoringBatteryOptimizations.collectAsStateWithLifecycle()
    val accessibilityEnabled by viewModel.accessibilityEnabled.collectAsStateWithLifecycle()
    val hasSherpaEmbeddings by viewModel.hasSherpaEmbeddings.collectAsStateWithLifecycle()
    val sherpaEmbeddingCount by viewModel.sherpaEmbeddingCount.collectAsStateWithLifecycle()
    val sherpaVoiceCaptureState by viewModel.sherpaVoiceCaptureState
        .collectAsStateWithLifecycle()

    var countryDraft by remember(countryCode) { mutableStateOf(countryCode) }
    var activationDraft by remember(activationWords) { mutableStateOf(activationWords) }

    val micLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { permissionRefresh++ }
    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { permissionRefresh++ }
    val overlayLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { permissionRefresh++ }

    val activity = context as? androidx.activity.ComponentActivity
    DisposableEffect(activity) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                permissionRefresh++
            }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }

    // Se lee permissionRefresh para recalcular permisos al volver de Ajustes.
    val micGranted = (permissionRefresh >= 0) && ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.RECORD_AUDIO
    ) == PackageManager.PERMISSION_GRANTED
    val notifGranted = (permissionRefresh >= 0) && (
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        )
    val overlayGranted = (permissionRefresh >= 0) && Settings.canDrawOverlays(context)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .padding(20.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "AsistVoz Universal",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = colors.primary
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "${page + 1} / 4",
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            for (i in 0 until 4) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (i <= page) colors.primary else colors.surfaceVariant)
                )
            }
        }
        Spacer(Modifier.height(16.dp))

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
        ) {
            when (page) {
                0 -> {
                    Text(
                        text = "Bienvenido a AsistVoz Universal",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Controla tu teléfono con tu voz, 100 % offline y sin anuncios. " +
                            "Esta edición universal es independiente de AsistVoz personal: se instala " +
                            "al lado con el paquete com.asistvoz.universal y no modifica tu app personal.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurface
                    )
                    Spacer(Modifier.height(14.dp))
                    OnboardingBullet(
                        title = "Dos túneles: Sherpa-ONNX + Vosk",
                        detail = "Sherpa verifica tu voz sobre la frase completa antes de que el audio " +
                            "llegue a Vosk; el ruido y las voces ajenas se descartan."
                    )
                    OnboardingBullet(
                        title = "Temas neón",
                        detail = "Elige verde, cian, morado, rosa, rojo, ámbar o un color personalizado. " +
                            "El icono de la app cambia contigo."
                    )
                    OnboardingBullet(
                        title = "Palabra de activación en español",
                        detail = "Di «asistente» o «compu» antes del comando (configurable, por ejemplo «jarvis»). " +
                            "También puedes usar la burbuja flotante o el Tile sin decir la palabra."
                    )
                    Spacer(Modifier.height(12.dp))
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = colors.surfaceVariant,
                        border = BorderStroke(1.dp, colors.outlineVariant)
                    ) {
                        Text(
                            text = "AsistVoz Universal es una app personal de código abierto, firmada " +
                                "para actualizaciones directas mediante APK; no está publicada en Google Play. " +
                                "Las actualizaciones automáticas están desactivadas en esta variante universal.",
                            modifier = Modifier.padding(12.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                }

                1 -> {
                    Text(
                        text = "Permisos esenciales",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Puedes concederlos ahora en este orden o más tarde desde la pantalla principal.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    OnboardingPermissionRow(
                        title = "1. Micrófono",
                        detail = "Escucha «Jarvis + comando» sin internet.",
                        granted = micGranted,
                        actionLabel = "Permitir micrófono",
                        onAction = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) }
                    )
                    OnboardingPermissionRow(
                        title = "2. Notificaciones",
                        detail = "Servicio en segundo plano y botón «Escuchar ahora».",
                        granted = notifGranted,
                        actionLabel = "Permitir notificaciones",
                        onAction = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                    )
                    OnboardingPermissionRow(
                        title = "3. Superposición",
                        detail = "Burbuja flotante verde neón y mira para clic en pantalla (cero falsos positivos).",
                        granted = overlayGranted,
                        actionLabel = "Permitir superposición",
                        onAction = {
                            val intent = Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:${context.packageName}")
                            )
                            runCatching { overlayLauncher.launch(intent) }
                        }
                    )
                    OnboardingPermissionRow(
                        title = "4. Optimización de batería",
                        detail = "Evita que Android cierre la escucha en segundo plano.",
                        granted = ignoringBattery,
                        actionLabel = "Desactivar optimización",
                        onAction = { viewModel.requestIgnoreBatteryOptimizations() }
                    )
                    OnboardingPermissionRow(
                        title = "5. Accesibilidad",
                        detail = "Bloquear pantalla, capturas, gestos, clic y buscar grupos de WhatsApp.",
                        granted = accessibilityEnabled,
                        actionLabel = "Abrir Accesibilidad",
                        onAction = { viewModel.openAccessibilitySettings() }
                    )
                    Spacer(Modifier.height(6.dp))
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = colors.surfaceVariant,
                        border = BorderStroke(1.dp, colors.outlineVariant)
                    ) {
                        Text(
                            text = "Fabricantes restrictivos (HyperOS / MIUI, Samsung, OPPO, Realme): " +
                                "si instalas un APK fuera de Play Store, activa «Ajustes restringidos» " +
                                "para AsistVoz Universal y desactiva la optimización de batería. " +
                                "Así el micrófono y el servicio en segundo plano siguen activos.",
                            modifier = Modifier.padding(12.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                }

                2 -> {
                    Text(
                        text = "País y palabra de activación",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Elige el código de país para los enlaces de WhatsApp y confirma la palabra " +
                            "que dirás antes de cada comando.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = countryDraft,
                        onValueChange = { countryDraft = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Código de país (ej. +507, +52, +34, +1, +57)") },
                        singleLine = true
                    )
                    Spacer(Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val normalizedCountry = CountryCodeRepository.normalize(countryDraft).orEmpty()
                        for (option in CountryCodeRepository.COMMON_COUNTRIES) {
                            val selected = option.code == normalizedCountry
                            Surface(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .clickable {
                                        countryDraft = option.code
                                        viewModel.setCountryCode(option.code)
                                    },
                                shape = RoundedCornerShape(50),
                                color = if (selected) colors.primary else colors.surfaceVariant,
                                contentColor = if (selected) colors.onPrimary else colors.onSurface,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) colors.primary else colors.outlineVariant
                                )
                            ) {
                                Text(
                                    text = "${option.name} +${option.code}",
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = "Palabra de activación",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Vosk usa gramática restringida y exige esta palabra antes del comando " +
                            "(ej. «asistente apaga» o «jarvis enciende»). Puedes escribir varias separadas " +
                            "por coma; si usas jarvis se añaden automáticamente sus variantes fonéticas.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = activationDraft,
                        onValueChange = { activationDraft = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Palabras de activación (separadas por coma)") },
                        supportingText = { Text("Ej.: jarvis, asistente, compu") },
                        singleLine = true
                    )
                }

                else -> {
                    Text(
                        text = "Llave de voz (opcional)",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Con Sherpa-ONNX puedes hacer que la app solo responda a tu voz. " +
                            "Se graban 6 tomas de 2.5 s con tonos variados para crear tu huella. " +
                            "Si prefieres, omítelo por ahora y usa la burbuja flotante o el Tile " +
                            "de Ajustes Rápidos, que no dependen de la voz.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurface
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = if (hasSherpaEmbeddings) {
                            "Huella de voz lista en este dispositivo ($sherpaEmbeddingCount tomas)."
                        } else {
                            "Aún no has grabado tu voz. La Llave de voz está apagada por defecto."
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = if (hasSherpaEmbeddings) colors.primary else colors.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = {
                            showVoiceDialog = true
                            viewModel.captureSherpaVoice()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Grabar mi voz (6 tomas de 2.5 s)")
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { viewModel.completeOnboarding() },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Omitir por ahora")
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Puedes grabarla más tarde desde la tarjeta «Llave de voz (Sherpa-ONNX)».",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (page > 0) {
                TextButton(onClick = { page-- }) {
                    Text("Atrás")
                }
            }
            Spacer(Modifier.weight(1f))
            Button(
                onClick = {
                    if (page == 2) {
                        viewModel.setCountryCode(countryDraft)
                        viewModel.setActivationWords(activationDraft)
                        page = 3
                    } else if (page == 3) {
                        viewModel.completeOnboarding()
                    } else {
                        page++
                    }
                },
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(if (page == 3) "Finalizar" else "Siguiente")
            }
        }
    }

    if (showVoiceDialog) {
        SherpaVoiceCalibrationDialog(
            state = sherpaVoiceCaptureState,
            onRetry = { viewModel.captureSherpaVoice() },
            onCancel = {
                viewModel.cancelSherpaVoiceCapture()
                showVoiceDialog = false
            },
            onClose = {
                viewModel.resetSherpaVoiceCaptureState()
                showVoiceDialog = false
            }
        )
    }
}

@Composable
private fun OnboardingBullet(title: String, detail: String) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .padding(top = 6.dp)
                .size(8.dp)
                .clip(CircleShape)
                .background(colors.primary)
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurface
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun OnboardingPermissionRow(
    title: String,
    detail: String,
    granted: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        shape = RoundedCornerShape(16.dp),
        color = colors.surface,
        border = BorderStroke(
            1.dp,
            if (granted) colors.primary.copy(alpha = 0.6f) else colors.outlineVariant
        )
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (granted) "Concedido" else "Pendiente",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (granted) colors.primary else colors.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(3.dp))
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
            if (!granted) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onAction,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(actionLabel)
                }
            }
        }
    }
}

@Composable
private fun NeonColorDialog(
    currentHex: String,
    onSelectPreset: (NeonPreset) -> Unit,
    onApplyCustom: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val initial = remember { parseHexChannels(currentHex) ?: intArrayOf(0, 255, 26) }
    var hexField by remember { mutableStateOf(currentHex) }
    var red by remember { mutableStateOf(initial[0]) }
    var green by remember { mutableStateOf(initial[1]) }
    var blue by remember { mutableStateOf(initial[2]) }

    LaunchedEffect(currentHex) {
        val ch = parseHexChannels(currentHex) ?: return@LaunchedEffect
        hexField = currentHex
        red = ch[0]
        green = ch[1]
        blue = ch[2]
    }

    val validHex = ThemeColorRepository.normalizeHex(hexField) != null
    val previewColor = Color(red / 255f, green / 255f, blue / 255f)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 20.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 740.dp),
                shape = RoundedCornerShape(28.dp),
                color = colors.surface
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(20.dp)
                ) {
                    Text(
                        text = "Color de neón",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Toca un color predefinido o crea uno personalizado. " +
                            "El icono de la app cambia al más cercano sin cerrar la aplicación.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))

                    ThemeColorRepository.PRESETS.forEach { preset ->
                        val selected = preset.hex.equals(currentHex, ignoreCase = true)
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { onSelectPreset(preset) },
                            shape = RoundedCornerShape(14.dp),
                            color = colors.surfaceVariant,
                            border = BorderStroke(
                                if (selected) 2.dp else 1.dp,
                                if (selected) colors.primary else colors.outlineVariant
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(
                                            Color(
                                                ThemeColorRepository.argbFromHex(preset.hex)
                                                    .toLong() and 0xFFFFFFFFL
                                            )
                                        )
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = preset.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = preset.hex,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant
                                    )
                                }
                                if (selected) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = "Color seleccionado",
                                        tint = colors.primary
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "Personalizado",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = hexField,
                        onValueChange = { input ->
                            hexField = input
                            parseHexChannels(input)?.let { ch ->
                                red = ch[0]
                                green = ch[1]
                                blue = ch[2]
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Color #RRGGBB") },
                        isError = !validHex,
                        singleLine = true
                    )
                    Spacer(Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(previewColor)
                            .border(1.dp, colors.outlineVariant, RoundedCornerShape(14.dp))
                    )
                    Spacer(Modifier.height(8.dp))
                    ColorChannelSlider(
                        label = "R",
                        value = red,
                        onValueChange = {
                            red = it
                            hexField = channelsToHex(red, green, blue)
                        }
                    )
                    ColorChannelSlider(
                        label = "G",
                        value = green,
                        onValueChange = {
                            green = it
                            hexField = channelsToHex(red, green, blue)
                        }
                    )
                    ColorChannelSlider(
                        label = "B",
                        value = blue,
                        onValueChange = {
                            blue = it
                            hexField = channelsToHex(red, green, blue)
                        }
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = onDismiss) {
                            Text("Cerrar")
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = {
                                ThemeColorRepository.normalizeHex(hexField)?.let(onApplyCustom)
                            },
                            enabled = validHex,
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text("Aplicar personalizado")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ColorChannelSlider(
    label: String,
    value: Int,
    onValueChange: (Int) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "$label: $value",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Slider(
            value = value.toFloat(),
            onValueChange = { onValueChange(it.roundToInt().coerceIn(0, 255)) },
            valueRange = 0f..255f
        )
    }
}

private fun parseHexChannels(raw: String): IntArray? {
    val normalized = ThemeColorRepository.normalizeHex(raw) ?: return null
    return intArrayOf(
        normalized.substring(1, 3).toInt(16),
        normalized.substring(3, 5).toInt(16),
        normalized.substring(5, 7).toInt(16)
    )
}

private fun channelsToHex(r: Int, g: Int, b: Int): String =
    String.format(
        Locale.US,
        "#%02X%02X%02X",
        r.coerceIn(0, 255),
        g.coerceIn(0, 255),
        b.coerceIn(0, 255)
    )

private fun parseGrammarPhrases(grammarJson: String): List<String> {
    if (grammarJson.isBlank()) return emptyList()
    return runCatching {
        val array = JSONArray(grammarJson)
        buildList {
            for (i in 0 until array.length()) {
                val phrase = array.optString(i)
                if (phrase.isNotBlank()) add(phrase)
            }
        }
    }.getOrDefault(emptyList())
}

@Composable
private fun BatteryOptimizationCard(onOptimize: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.BatteryAlert,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "Evita que Android cierre la escucha",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Desactiva la optimización de batería para AsistVoz. Así el servicio sigue activo aunque apagues la pantalla.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.9f)
            )
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = onOptimize,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.tertiary,
                    contentColor = MaterialTheme.colorScheme.onTertiary
                )
            ) {
                Text("Optimizar batería")
            }
        }
    }
}

@Composable
private fun AccessibilityCard(onEnable: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Controles de sistema",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Activa Accesibilidad para bloquear la pantalla, abrir el menú de apagado, tomar capturas y deslizar la pantalla con la voz.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = onEnable,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text("Activar accesibilidad")
            }
        }
    }
}

@Composable
private fun CommandsHeader(count: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Tus comandos",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "Se ejecutan al reconocer una de sus frases, con 2 s de enfriamiento por acción.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(10.dp))
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
        ) {
            Text(
                text = count.toString(),
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun EmptyCommandsCard() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Default.Mic,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp)
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Aún no tienes comandos",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Pulsa el botón + para añadir tu primer comando de voz.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun CommandCard(
    command: VoiceCommand,
    slangEntries: List<SlangEntry>,
    onTest: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    val aliasPhrases = remember(command, slangEntries) {
        expandedAliasPhrases(command, slangEntries)
    }
    val valueSummary = remember(command, context) {
        actionValueSummary(command) { packageName ->
            resolveAppLabel(context, packageName)
        }
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Surface(
                    modifier = Modifier.size(46.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = actionIcon(command.action),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = actionTitle(command.action),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = valueSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (command.action == ActionType.MACRO) 4 else 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            Text(
                text = "FRASES",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = command.phrases.joinToString("   ") { "«$it»" },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )

            if (aliasPhrases.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Alias activos: " +
                        aliasPhrases.joinToString(", ") { "\"$it\"" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                )
            }

            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onTest) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Probar")
                }
                TextButton(onClick = onEdit) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Editar")
                }
                TextButton(
                    onClick = onDelete,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Eliminar")
                }
            }
        }
    }
}

@Composable
private fun FooterCard(
    versionName: String,
    isChecking: Boolean,
    onCheckUpdate: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.SystemUpdate,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Actualizaciones",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "AsistVoz Universal v$versionName · release independiente",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = onCheckUpdate,
                enabled = !isChecking,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                if (isChecking) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Buscando actualización…")
                } else {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Buscar actualización")
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Versión universal: las actualizaciones automáticas están desactivadas para no instalar encima la app personal. El reconocimiento de voz es 100 % offline y sin anuncios.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SectionSwitcher(
    selected: MainSection,
    onSelect: (MainSection) -> Unit
) {
    val containerShape = RoundedCornerShape(18.dp)
    // Box con fondo/borde dibujados (sin clip) para que el glow de la pestaña
    // activa pueda iluminar también los bordes del contenedor.
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant, containerShape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, containerShape)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            SectionTab(
                label = "Comandos",
                icon = Icons.Default.Mic,
                selected = selected == MainSection.COMMANDS,
                modifier = Modifier.weight(1f),
                onClick = { onSelect(MainSection.COMMANDS) }
            )
            SectionTab(
                label = "Diccionario",
                icon = Icons.Default.List,
                selected = selected == MainSection.DICTIONARY,
                modifier = Modifier.weight(1f),
                onClick = { onSelect(MainSection.DICTIONARY) }
            )
            SectionTab(
                label = "Panel",
                icon = Icons.Default.Apps,
                selected = selected == MainSection.PANEL,
                modifier = Modifier.weight(1f),
                onClick = { onSelect(MainSection.PANEL) }
            )
        }
    }
}

@Composable
private fun SectionTab(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    val background = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
    val foreground = if (selected) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val tabModifier = modifier
    Surface(
        modifier = tabModifier
            .clip(shape)
            .clickable(role = Role.Tab, onClick = onClick),
        shape = shape,
        color = background,
        contentColor = foreground
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(17.dp)
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun DictionaryHeader(count: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Diccionario / Jerga",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "Sustituye palabras de tus frases por alias fonéticos. Ejemplo: xuxa → chucha, sucha, cucha.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(10.dp))
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
        ) {
            Text(
                text = count.toString(),
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun EmptyDictionaryCard() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Default.List,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp)
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Tu diccionario está vacío",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Pulsa el botón + para añadir una palabra de jerga y grabar o escribir sus alias.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun SlangCard(
    entry: SlangEntry,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp)
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Surface(
                    modifier = Modifier.size(46.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.List,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "«${entry.word}»",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = if (entry.aliases.isEmpty()) {
                            "Sin alias fonéticos"
                        } else {
                            "${entry.aliases.size} alias fonético(s)"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            Text(
                text = "ALIAS FONÉTICOS",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (entry.aliases.isEmpty()) {
                    "Aún no hay alias para esta palabra."
                } else {
                    entry.aliases.joinToString("   ") { "«$it»" }
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (entry.aliases.isEmpty()) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
            )

            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onEdit) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Editar")
                }
                TextButton(
                    onClick = onDelete,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Eliminar")
                }
            }
        }
    }
}

@Composable
private fun DictionaryInfoCard() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.List,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "¿Cómo funciona el diccionario?",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "La misma función (buildExpandedCommandMap) crea el mapa frase → comando para generar la gramática de Vosk y para buscar la acción exacta en onResult, tanto en modo gramática como en modo libre. Si una palabra de tus frases coincide con una entrada, se generan todas las variantes con TODOS sus alias apuntando al mismo comando. Al guardar cambios, la gramática se recarga en caliente.\n\nSin topes de alias ni de frases. Solo se ejecuta una coincidencia exacta de toda la frase; las oraciones largas que solo contienen una palabra de comando se ignoran.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun LoopStopBanner(onStop: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = colors.primary.copy(alpha = 0.12f),
        contentColor = colors.onSurface,
        border = BorderStroke(1.5.dp, colors.primary)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Bucle en ejecución",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primary
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "Toca «Detener bucle» o la burbuja flotante para cancelarlo al instante.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(10.dp))
            Button(
                onClick = onStop,
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Stop,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text("Detener bucle")
            }
        }
    }
}

@Composable
private fun KeywordTemplateDialog(
    state: KeywordTemplateCaptureState,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    onClose: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val neonGreen = colors.primary
    val busy = state is KeywordTemplateCaptureState.Preparing ||
        state is KeywordTemplateCaptureState.Recording

    Dialog(
        onDismissRequest = { if (!busy) onClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 20.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 720.dp),
                shape = RoundedCornerShape(28.dp),
                color = colors.surface
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(20.dp)
                ) {
                    Text(
                        text = "Grabar palabra clave",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Di «Jarvis» 3 veces en voz normal, una toma de ~1,5 s cada una. " +
                            "Se guardará una plantilla acústica normalizada (MFCC + DTW) y el vector spk de cada toma para detectar la palabra clave por audio.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                    Spacer(Modifier.height(16.dp))
                    when (state) {
                        is KeywordTemplateCaptureState.Preparing -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = colors.primary
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "Preparando micrófono y pausando la escucha…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant
                                )
                            }
                        }

                        is KeywordTemplateCaptureState.Recording -> {
                            Text(
                                text = "Toma ${state.takeIndex} de ${state.totalTakes}",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = neonGreen
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Di ahora: «Jarvis»",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onSurface
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "${state.secondsLeft} s restantes · " +
                                    "capturadas ${state.captured} de ${state.totalTakes}",
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.primary
                            )
                            Spacer(Modifier.height(8.dp))
                            val total = state.totalTakes.coerceAtLeast(1)
                            val ratio = state.captured.toFloat() / total.toFloat()
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(colors.surfaceVariant)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(ratio.coerceIn(0.01f, 1f))
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(colors.primary)
                                )
                            }
                        }

                        is KeywordTemplateCaptureState.Success -> {
                            Text(
                                text = "¡Plantilla acústica guardada! ${state.count} tomas listas " +
                                    "para la Etapa 1 (reposo).",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.primary
                            )
                        }

                        is KeywordTemplateCaptureState.Error -> {
                            Text(
                                text = state.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.error
                            )
                        }

                        KeywordTemplateCaptureState.Idle -> {
                            Text(
                                text = "Listo para grabar «Jarvis» 3 veces.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        when {
                            busy -> {
                                OutlinedButton(
                                    onClick = onCancel,
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Text("Cancelar")
                                }
                            }

                            state is KeywordTemplateCaptureState.Error -> {
                                TextButton(onClick = onClose) {
                                    Text("Cerrar")
                                }
                                Spacer(Modifier.width(8.dp))
                                Button(
                                    onClick = onRetry,
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Text("Reintentar grabación")
                                }
                            }

                            else -> {
                                Button(
                                    onClick = onClose,
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Text("Cerrar")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceKeyCard(
    enabled: Boolean,
    threshold: Float,
    hasVector: Boolean,
    captureState: VoiceKeyCaptureState,
    onToggle: (Boolean) -> Unit,
    onThresholdChange: (Float) -> Unit,
    onCapture: () -> Unit,
    onClear: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(20.dp)
    var thresholdDraft by remember { mutableStateOf(threshold) }
    LaunchedEffect(threshold) {
        if (thresholdDraft != threshold) thresholdDraft = threshold
    }
    val isRecording = captureState is VoiceKeyCaptureState.Recording ||
        captureState is VoiceKeyCaptureState.Preparing

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        color = colors.surface,
        contentColor = colors.onSurface,
        border = BorderStroke(
            1.dp,
            if (enabled) colors.primary.copy(alpha = 0.65f) else colors.outlineVariant
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Solo responder a mi voz (Llave de voz)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Verificación de locutor 100 % offline con vosk-model-spk-0.4. Compara la similitud de tu voz antes de ejecutar comandos.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(
                    checked = enabled,
                    onCheckedChange = onToggle
                )
            }

            Spacer(Modifier.height(10.dp))
            Text(
                text = when {
                    hasVector && enabled -> "Huella de voz guardada · Llave de voz activa"
                    hasVector -> "Huella de voz guardada · Llave de voz desactivada"
                    enabled -> "Sin huella de voz: graba con la lectura guiada para activar la verificación"
                    else -> "Sin huella de voz guardada"
                },
                style = MaterialTheme.typography.labelMedium,
                color = if (enabled && !hasVector) colors.error else colors.primary
            )

            Spacer(Modifier.height(8.dp))
            when (captureState) {
                is VoiceKeyCaptureState.Preparing -> {
                    Text(
                        text = "Preparando micrófono y pausando la escucha…",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }

                is VoiceKeyCaptureState.Recording -> {
                    Text(
                        text = "Calibración guiada en curso: Texto ${captureState.textIndex} de 3 · " +
                            "Repetición ${captureState.repetitionIndex} de 2",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.primary
                    )
                }

                is VoiceKeyCaptureState.Success -> {
                    Text(
                        text = "Huella actualizada: ${captureState.textsCalibrated} centros de texto · " +
                            "${captureState.samples} muestras.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.primary
                    )
                }

                is VoiceKeyCaptureState.Error -> {
                    Text(
                        text = captureState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.error
                    )
                }

                VoiceKeyCaptureState.Idle -> Unit
            }

            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = onCapture,
                enabled = !isRecording,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Mic,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text("Grabar mi huella de voz (lectura guiada)")
            }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(
                onClick = onClear,
                enabled = hasVector && !isRecording,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.error)
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text("Borrar huella de voz")
            }

            Spacer(Modifier.height(10.dp))
            Text(
                text = "Sensibilidad / Umbral de similitud: " +
                    String.format(Locale.US, "%.2f", thresholdDraft) +
                    " (${(thresholdDraft * 100f).roundToInt()} %)",
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant
            )
            Slider(
                value = thresholdDraft,
                onValueChange = { thresholdDraft = it.coerceIn(0.25f, 0.80f) },
                onValueChangeFinished = { onThresholdChange(thresholdDraft) },
                valueRange = 0.25f..0.80f,
                steps = 10
            )
            Text(
                text = "Más bajo = más permisivo; más alto = más estricto. Por defecto 0.45 (rango 0.25 a 0.80). En comandos cortos la similitud real suele moverse entre 0.35 y 0.65.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VoiceKeyCalibrationDialog(
    state: VoiceKeyCaptureState,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    onClose: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val neonGreen = colors.primary
    val dimGray = Color(0xFF667068)
    val currentText = when (state) {
        is VoiceKeyCaptureState.Recording -> state.text
        is VoiceKeyCaptureState.Success -> VoiceKeyCalibrator.CALIBRATION_TEXTS.last()
        is VoiceKeyCaptureState.Error -> VoiceKeyCalibrator.CALIBRATION_TEXTS.first()
        else -> VoiceKeyCalibrator.CALIBRATION_TEXTS.first()
    }
    val guideWords = remember(currentText) {
        currentText.split(Regex("\\s+")).filter { it.isNotBlank() }
    }
    var lastWordsRead by remember { mutableStateOf(0) }
    LaunchedEffect(state, currentText) {
        when (state) {
            is VoiceKeyCaptureState.Recording -> lastWordsRead = state.wordsRead
            is VoiceKeyCaptureState.Success -> lastWordsRead = guideWords.size
            is VoiceKeyCaptureState.Preparing -> lastWordsRead = 0
            is VoiceKeyCaptureState.Error -> Unit
            VoiceKeyCaptureState.Idle -> lastWordsRead = 0
        }
    }
    val busy = state is VoiceKeyCaptureState.Preparing ||
        state is VoiceKeyCaptureState.Recording
    val wordsRead = when (state) {
        is VoiceKeyCaptureState.Recording -> state.wordsRead
        is VoiceKeyCaptureState.Success -> guideWords.size
        else -> lastWordsRead
    }.coerceIn(0, guideWords.size)

    Dialog(
        onDismissRequest = { if (!busy) onClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 20.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 720.dp),
                shape = RoundedCornerShape(28.dp),
                color = colors.surface
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(20.dp)
                ) {
                    Text(
                        text = "Grabar mi huella de voz",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Lee cada uno de los 3 textos 2 veces (6 pasadas en total), con voz clara y natural. Las palabras se iluminan en verde neón conforme Vosk las reconoce; cada pasada dura como máximo 30 s.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    when (state) {
                        is VoiceKeyCaptureState.Recording -> {
                            Text(
                                text = "Texto ${state.textIndex} de 3 • Repetición ${state.repetitionIndex} de 2",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = neonGreen
                            )
                        }
                        is VoiceKeyCaptureState.Success -> {
                            Text(
                                text = "Calibración completada",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = neonGreen
                            )
                        }
                        is VoiceKeyCaptureState.Preparing -> {
                            Text(
                                text = "Preparando micrófono…",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.primary
                            )
                        }
                        else -> Unit
                    }
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        color = colors.surfaceVariant,
                        border = BorderStroke(1.dp, colors.outlineVariant)
                    ) {
                        FlowRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            guideWords.forEachIndexed { index, word ->
                                val lit = index < wordsRead
                                Text(
                                    text = word,
                                    style = TextStyle(
                                        color = if (lit) neonGreen else dimGray,
                                        fontSize = 18.sp,
                                        lineHeight = 24.sp,
                                        fontWeight = if (lit) {
                                            FontWeight.SemiBold
                                        } else {
                                            FontWeight.Normal
                                        },
                                        shadow = if (lit) {
                                            Shadow(
                                                color = neonGreen.copy(alpha = 0.75f),
                                                offset = Offset.Zero,
                                                blurRadius = 8f
                                            )
                                        } else {
                                            null
                                        }
                                    )
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    when (state) {
                        is VoiceKeyCaptureState.Preparing -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = colors.primary
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "Preparando micrófono y pausando la escucha…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant
                                )
                            }
                        }

                        is VoiceKeyCaptureState.Recording -> {
                            val total = state.totalWords.coerceAtLeast(1)
                            val ratio = state.wordsRead.toFloat() / total.toFloat()
                            Text(
                                text = "${state.wordsRead} / ${state.totalWords} palabras · " +
                                    "${state.secondsLeft} s restantes · ${state.samples} muestra(s)",
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(Modifier.height(6.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(colors.surfaceVariant)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(ratio.coerceIn(0.01f, 1f))
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(colors.primary)
                                )
                            }
                        }

                        is VoiceKeyCaptureState.Success -> {
                            Text(
                                text = "¡Huella de voz guardada! ${state.textsCalibrated} centros de texto " +
                                    "(3 textos × 2 repeticiones) y ${state.samples} muestras válidas.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        is VoiceKeyCaptureState.Error -> {
                            Text(
                                text = state.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.error
                            )
                        }

                        VoiceKeyCaptureState.Idle -> {
                            Text(
                                text = "Listo para comenzar la lectura guiada.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        when {
                            busy -> {
                                OutlinedButton(
                                    onClick = onCancel,
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Text("Cancelar")
                                }
                            }

                            state is VoiceKeyCaptureState.Error -> {
                                TextButton(onClick = onClose) {
                                    Text("Cerrar")
                                }
                                Spacer(Modifier.width(8.dp))
                                Button(
                                    onClick = onRetry,
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Text("Reintentar lectura")
                                }
                            }

                            else -> {
                                Button(
                                    onClick = onClose,
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Text("Cerrar")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FloatingBubbleCard(
    enabled: Boolean,
    onToggle: (Boolean) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(20.dp)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        color = colors.surface,
        contentColor = colors.onSurface,
        border = BorderStroke(
            1.dp,
            if (enabled) colors.primary.copy(alpha = 0.65f) else colors.outlineVariant
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Mostrar burbuja flotante",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Opción recomendada de cero falsos positivos: burbuja verde neón arrastrable a los bordes. Al tocarla silencia el audio temporalmente, limpia el búfer de Vosk y dicta tu comando limpio en 5 s sin palabra de activación ni verificación de voz. Si hay un bucle activo, lo detiene al instante.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
                if (enabled) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Activa · requiere «Mostrar sobre otras aplicaciones»",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.primary
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Switch(
                checked = enabled,
                onCheckedChange = onToggle
            )
        }
    }
}

@Composable
private fun PanelScreenQuickControls(
    screenKeptOn: Boolean,
    onKeepScreenOn: () -> Unit,
    onAllowScreenOff: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = colors.surface,
        contentColor = colors.onSurface,
        border = BorderStroke(
            1.dp,
            if (screenKeptOn) colors.primary.copy(alpha = 0.65f) else colors.outlineVariant
        )
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Control de pantalla",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (screenKeptOn) {
                            "Pantalla fija activa: no se apagará sola (máx. 30 min)."
                        } else {
                            "Botones rápidos opcionales de pantalla fija."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (screenKeptOn) colors.primary else colors.onSurfaceVariant
                    )
                }
                if (screenKeptOn) {
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = colors.primary.copy(alpha = 0.16f),
                        contentColor = colors.primary
                    ) {
                        Text(
                            text = "Pantalla fija",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onKeepScreenOn,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.primary)
                ) {
                    Text(
                        text = "Mantener pantalla",
                        style = MaterialTheme.typography.labelMedium,
                        textAlign = TextAlign.Center
                    )
                }
                OutlinedButton(
                    onClick = onAllowScreenOff,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = "Permitir apagar",
                        style = MaterialTheme.typography.labelMedium,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
private fun PanelHeader(count: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Panel de botones",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "Toca un botón para ejecutar el comando o macro al instante, sin hablar. Activa o desactiva «Mostrar en el panel» al editar cada comando.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(10.dp))
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
        ) {
            Text(
                text = count.toString(),
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun EmptyPanelCard() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Default.Apps,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp)
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "No hay botones en el panel",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Edita cualquier comando y activa «Mostrar en el panel» para añadirlo como botón táctil.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun PanelCommandButton(
    command: VoiceCommand,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(22.dp)
    val summary = remember(command, context) {
        actionValueSummary(command) { packageName ->
            resolveAppLabel(context, packageName)
        }
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 150.dp)
            .neonGlow(
                cornerRadius = 22.dp,
                glowRadius = 12.dp,
                color = colors.primary,
                alpha = 0.28f
            )
            .clip(shape)
            .clickable(role = Role.Button, onClick = onClick),
        shape = shape,
        color = colors.surfaceVariant,
        contentColor = colors.onSurface,
        border = BorderStroke(1.5.dp, colors.primary.copy(alpha = 0.85f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = colors.primary.copy(alpha = 0.14f)
            ) {
                Box(
                    modifier = Modifier.size(42.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = actionIcon(command.action),
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
            Text(
                text = actionTitle(command.action),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
