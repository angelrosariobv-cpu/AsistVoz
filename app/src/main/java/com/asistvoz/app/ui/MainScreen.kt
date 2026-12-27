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
import com.asistvoz.app.data.GrammarStats
import com.asistvoz.app.data.ImportMode
import com.asistvoz.app.data.SlangEntry
import com.asistvoz.app.data.TextNormalizer
import com.asistvoz.app.data.VoiceCommand
import com.asistvoz.app.data.expandedAliasPhrases
import com.asistvoz.app.overlay.ScreenPointPickerState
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
    val context = LocalContext.current
    val voice by viewModel.voiceState.collectAsStateWithLifecycle()
    val model by viewModel.modelState.collectAsStateWithLifecycle()
    val commands by viewModel.commands.collectAsStateWithLifecycle()
    val slangEntries by viewModel.slangEntries.collectAsStateWithLifecycle()
    val aliasCaptureState by viewModel.aliasCaptureState.collectAsStateWithLifecycle()
    val ignoringBattery by viewModel.ignoringBatteryOptimizations.collectAsStateWithLifecycle()
    val accessibilityEnabled by viewModel.accessibilityEnabled.collectAsStateWithLifecycle()
    val ignoreMultimedia by viewModel.ignoreMultimedia.collectAsStateWithLifecycle()
    val wakeWordEnabled by viewModel.wakeWordEnabled.collectAsStateWithLifecycle()
    val wakeWords by viewModel.wakeWords.collectAsStateWithLifecycle()
    val trainedWakeWords by viewModel.trainedWakeWords.collectAsStateWithLifecycle()
    val keywordTrainingState by viewModel.keywordTrainingState.collectAsStateWithLifecycle()
    val floatingBubbleEnabled by viewModel.floatingBubbleEnabled.collectAsStateWithLifecycle()
    val voiceKeyEnabled by viewModel.voiceKeyEnabled.collectAsStateWithLifecycle()
    val voiceKeyThreshold by viewModel.voiceKeyThreshold.collectAsStateWithLifecycle()
    val hasVoiceKeyVector by viewModel.hasVoiceKeyVector.collectAsStateWithLifecycle()
    val voiceKeyCaptureState by viewModel.voiceKeyCaptureState.collectAsStateWithLifecycle()
    val pendingImport by viewModel.pendingImport.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()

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
    var showKeywordDialog by remember { mutableStateOf(false) }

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
            container = Color(0xFF0B120C),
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
                        }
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
                    }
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
                        enabled = wakeWordEnabled,
                        wakeWords = wakeWords,
                        trainedWakeWords = trainedWakeWords,
                        onToggle = { viewModel.setWakeWordEnabled(it) },
                        onWakeWordsChange = { viewModel.setWakeWords(it) },
                        onTrainKeyword = {
                            showKeywordDialog = true
                            viewModel.trainKeyword()
                        }
                    )
                }

                item {
                    VoiceKeyCard(
                        enabled = voiceKeyEnabled,
                        threshold = voiceKeyThreshold,
                        hasVector = hasVoiceKeyVector,
                        captureState = voiceKeyCaptureState,
                        onToggle = { viewModel.setVoiceKeyEnabled(it) },
                        onThresholdChange = { viewModel.setVoiceKeyThreshold(it) },
                        onCapture = {
                            showVoiceKeyDialog = true
                            viewModel.captureVoiceKey()
                        },
                        onClear = { viewModel.clearVoiceKeyVector() }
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
                    if (voice.freeMode) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Modo Libre permanente: Vosk escucha SIEMPRE sin gramática restringida. " +
                                "Esta lista es solo informativa y no se pasa al reconocedor.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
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

    if (showKeywordDialog) {
        KeywordTrainingDialog(
            state = keywordTrainingState,
            onCancel = {
                viewModel.cancelKeywordTraining()
                showKeywordDialog = false
            },
            onRetry = { viewModel.trainKeyword() },
            onRepeatTake = { viewModel.repeatKeywordTake() },
            onRemoveVariant = { viewModel.removeTrainedWakeWord(it) },
            onClose = {
                viewModel.resetKeywordTrainingState()
                showKeywordDialog = false
            }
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
    onImportBackup: () -> Unit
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
        Spacer(Modifier.width(2.dp))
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
    onShowGrammar: () -> Unit
) {
    val hasPhrase = lastPhrase.isNotBlank()
    val isUnknown = lastPhrase == "[unk]" || lastPhrase == "(no reconocido)"
    val helper = when {
        hasPhrase && !isUnknown && noMatchMessage.isNotBlank() -> noMatchMessage
        hasPhrase && !isUnknown -> "Así es como Vosk está entendiendo tu voz."
        hasPhrase && isUnknown -> "Vosk oyó voz pero no coincidió con tus comandos."
        status == ListenerStatus.LISTENING -> "Prueba a decir una de las frases de tus comandos."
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
            Spacer(Modifier.height(6.dp))
            Text(
                text = when {
                    !voiceKeyEnabled -> "Llave de voz desactivada"
                    voiceSimilarityPercent != null ->
                        "Similitud de voz (Llave de voz): $voiceSimilarityPercent%"
                    else -> "Similitud de voz (Llave de voz): sin datos"
                },
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = if (voiceKeyEnabled && voiceSimilarityPercent != null) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (freeMode) {
                    "Modo Libre permanente (sin gramática) | " +
                        "${grammarStats.phraseCount} frases configuradas | " +
                        "${grammarStats.aliasCount} alias"
                } else {
                    "Comandos configurados: ${grammarStats.phraseCount} frases | " +
                        "${grammarStats.aliasCount} alias"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (freeMode) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                }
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

private fun parseWakeWordsDraft(raw: String): List<String> =
    raw.split(',', ';', '\n')
        .map { TextNormalizer.normalizePhrase(it) }
        .filter { it.isNotEmpty() }
        .distinct()

@Composable
private fun WakeWordCard(
    enabled: Boolean,
    wakeWords: List<String>,
    trainedWakeWords: List<String>,
    onToggle: (Boolean) -> Unit,
    onWakeWordsChange: (String) -> Unit,
    onTrainKeyword: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(20.dp)
    var draft by remember { mutableStateOf(wakeWords.joinToString(", ")) }

    // Mantiene el campo sincronizado si la lista guardada cambia fuera.
    LaunchedEffect(wakeWords) {
        if (parseWakeWordsDraft(draft) != wakeWords) {
            draft = wakeWords.joinToString(", ")
        }
    }

    // Guardado con pequeña espera para no escribir en cada tecla.
    LaunchedEffect(draft) {
        val normalized = parseWakeWordsDraft(draft)
        if (normalized.isEmpty()) {
            delay(600)
            if (parseWakeWordsDraft(draft).isEmpty()) {
                draft = wakeWords.joinToString(", ")
            }
            return@LaunchedEffect
        }
        if (normalized != wakeWords) {
            delay(600)
            onWakeWordsChange(draft)
        }
    }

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
                        text = "Exigir palabra de activación",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Opcional y persistente. Si está activa, la frase debe contener " +
                            "uno de estos alias exactos como palabra completa antes del comando. " +
                            "La escucha continua usa Modo Libre sin gramática forzada.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(
                    checked = enabled,
                    onCheckedChange = { checked ->
                        if (checked) onWakeWordsChange(draft)
                        onToggle(checked)
                    }
                )
            }

            Spacer(Modifier.height(12.dp))

            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Palabras de activación (alias separados por coma)") },
                placeholder = { Text("jarvis, yarvis, yarbis") },
                supportingText = {
                    Text(
                        if (enabled && parseWakeWordsDraft(draft).isEmpty()) {
                            "Escribe al menos un alias válido (ej. jarvis, yarvis, yarbis)."
                        } else {
                            "Coincidencia exacta por palabra completa (regex \\b(alias1|alias2)\\b). " +
                                "Prohibidos prefijos, subcadenas o coincidencias difusas: " +
                                "«jabón», «jacinto» o «jamás» se descartan."
                        }
                    )
                },
                singleLine = false,
                maxLines = 2,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None
                )
            )

            Spacer(Modifier.height(8.dp))
            Text(
                text = if (trainedWakeWords.isNotEmpty()) {
                    "Variantes entrenadas activas (${trainedWakeWords.size}): " +
                        trainedWakeWords.joinToString(", ") +
                        ". Se usarán en lugar de los alias manuales."
                } else {
                    "Sin variantes entrenadas: se usarán los alias manuales de arriba."
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (trainedWakeWords.isNotEmpty()) {
                    colors.primary
                } else {
                    colors.onSurfaceVariant
                }
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = onTrainKeyword,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Text("🎯 Entrenar palabra clave (5 tomas)")
            }
        }
    }
}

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
                        text = "AsistVoz v$versionName · GitHub Releases",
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
                text = "La app solo usa internet para comprobar si hay una versión nueva en GitHub. El reconocimiento de voz es 100 % offline y sin anuncios.",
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KeywordTrainingDialog(
    state: KeywordTrainingState,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onRepeatTake: () -> Unit,
    onRemoveVariant: (String) -> Unit,
    onClose: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val busy = state is KeywordTrainingState.Preparing ||
        state is KeywordTrainingState.Recording
    val captured = when (state) {
        is KeywordTrainingState.Recording -> state.captured
        is KeywordTrainingState.Finished -> state.captured
        is KeywordTrainingState.Error -> state.captured
        else -> emptyList()
    }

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
                        text = "Entrenar palabra clave",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Di tu palabra clave (por ejemplo «Jarvis») 5 veces seguidas, una toma cada ~2,5 s. Vosk escuchará en Modo Libre y guardará la transcripción cruda real de cada toma como variante exacta.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))

                    when (state) {
                        is KeywordTrainingState.Preparing -> {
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

                        is KeywordTrainingState.Recording -> {
                            Text(
                                text = "Toma ${state.takeIndex} de ${state.totalTakes} · " +
                                    "${state.secondsLeft} s",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = colors.primary
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Di ahora tu palabra clave (ej. «Jarvis»). " +
                                    "Vosk oyó: ${state.partialText.ifBlank { "…" }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }

                        is KeywordTrainingState.Finished -> {
                            Text(
                                text = if (state.captured.isEmpty()) {
                                    "Entrenamiento completado, pero no se capturó ninguna variante. Prueba a repetir una toma."
                                } else {
                                    "Entrenamiento completado. Variantes capturadas:"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.primary
                            )
                        }

                        is KeywordTrainingState.Error -> {
                            Text(
                                text = state.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.error
                            )
                        }

                        KeywordTrainingState.Idle -> {
                            Text(
                                text = "Listo para entrenar la palabra clave.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "Variantes capturadas (${captured.size})",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    if (captured.isEmpty()) {
                        Text(
                            text = "Aún no hay variantes capturadas.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                    } else {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            captured.forEach { variant ->
                                CapturedVariantChip(
                                    variant = variant,
                                    onRemove = { onRemoveVariant(variant) }
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Estas variantes sustituyen a los alias manuales mientras exista al menos una. Pulsa la × de una toma rara para quitarla.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                    Spacer(Modifier.height(16.dp))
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

                            state is KeywordTrainingState.Error -> {
                                TextButton(onClick = onClose) {
                                    Text("Cerrar")
                                }
                                Spacer(Modifier.width(8.dp))
                                OutlinedButton(
                                    onClick = onRepeatTake,
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Text("Añadir una toma")
                                }
                                Spacer(Modifier.width(8.dp))
                                Button(
                                    onClick = onRetry,
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Text("Reintentar")
                                }
                            }

                            state is KeywordTrainingState.Finished -> {
                                OutlinedButton(
                                    onClick = onRepeatTake,
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Text("Añadir otra toma")
                                }
                                Spacer(Modifier.width(8.dp))
                                Button(
                                    onClick = onClose,
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Text("Cerrar")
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
private fun CapturedVariantChip(
    variant: String,
    onRemove: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(50),
        color = colors.primary,
        contentColor = colors.onPrimary
    ) {
        Row(
            modifier = Modifier.padding(start = 10.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = variant,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.width(2.dp))
            IconButton(
                onClick = onRemove,
                modifier = Modifier.size(24.dp)
            ) {
                Text(
                    text = "×",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = colors.onPrimary
                )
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
    val neonGreen = Color(0xFF00FF1A)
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
                    text = "Burbuja verde neón arrastrable a los bordes: al tocarla silencia el audio temporalmente, limpia el búfer de Vosk y escucha 5 s. Si hay un bucle activo, lo detiene al instante.",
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
