package com.buddhilive.aira

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.buddhilive.aira.model.AppDestination
import com.buddhilive.aira.model.ThemeMode
import com.buddhilive.aira.model.formatBytes
import com.buddhilive.aira.state.AmbientStateHolder
import com.buddhilive.aira.state.ChatStateHolder
import com.buddhilive.aira.state.PatientStateHolder
import com.buddhilive.aira.ui.components.AmbientScreen
import com.buddhilive.aira.ui.components.ChatComposer
import com.buddhilive.aira.ui.components.ChatMessageArea
import com.buddhilive.aira.ui.components.ChatTopBar
import com.buddhilive.aira.ui.components.ModelRequiredBanner
import com.buddhilive.aira.ui.components.PatientsScreen
import com.buddhilive.aira.ui.components.SettingsDialog
import com.buddhilive.aira.ui.components.Sidebar
import com.buddhilive.aira.ui.components.TemplatesScreen
import com.buddhilive.aira.ui.theme.AiraTheme

@Composable
fun App(
    stateHolder: ChatStateHolder? = null,
    showExitDownloadDialog: Boolean = false,
    onDismissExitDialog: () -> Unit = {},
    onConfirmExit: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val state = stateHolder ?: remember { ChatStateHolder(scope) }
    val ambient = remember(state) {
        AmbientStateHolder(
            scope = scope,
            isModelReadyProvider = { state.isModelReady },
            isEngineBusyInChatProvider = { state.isStreaming || state.isCompacting },
            retainAudioProvider = { state.settings.retainAmbientAudio },
            ensureEngineReadyAction = { state.ensureEngineReadyForExternalTask() },
        )
    }
    val patients = remember(state, ambient) {
        PatientStateHolder(
            scope = scope,
            isModelReadyProvider = { state.isModelReady },
            isEngineBusyProvider = { state.isStreaming || state.isCompacting || ambient.isUsingEngine },
            ensureEngineReadyAction = { state.ensureEngineReadyForExternalTask() },
            onPatientDeleted = state::onPatientDeleted,
        )
    }
    var activeDestination by remember { mutableStateOf(AppDestination.CHAT) }

    LaunchedEffect(ambient.isUsingEngine, patients.isUsingEngine) {
        state.externalEngineBusy = ambient.isUsingEngine || patients.isUsingEngine
    }
    DisposableEffect(ambient, patients) {
        onDispose {
            ambient.dispose()
            patients.dispose()
        }
    }

    val platform = remember { getPlatform() }
    val systemDark = isSystemInDarkTheme()

    val darkTheme = when (state.settings.themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    AiraTheme(darkTheme = darkTheme) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Row(modifier = Modifier.fillMaxSize()) {
                Sidebar(
                    conversations = state.sortedConversations,
                    activeConversationId = state.activeConversationId,
                    activeDestination = activeDestination,
                    collapsed = state.sidebarCollapsed,
                    onToggleCollapse = state::toggleSidebar,
                    onNewChat = {
                        activeDestination = AppDestination.CHAT
                        state.startNewChat()
                    },
                    onOpenAmbient = {
                        activeDestination = AppDestination.AMBIENT
                        ambient.refreshNotes()
                    },
                    onOpenPatients = {
                        activeDestination = AppDestination.PATIENTS
                        patients.refreshPatients()
                        patients.refreshActivePatientRecords()
                    },
                    onOpenTemplates = {
                        activeDestination = AppDestination.TEMPLATES
                        ambient.refreshTemplates()
                    },
                    onSelectConversation = { id ->
                        activeDestination = AppDestination.CHAT
                        state.selectConversation(id)
                    },
                    onRenameConversation = state::renameConversation,
                    onDeleteConversation = state::deleteConversation,
                    onOpenSettings = state::openSettings,
                )

                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.background),
                ) {
                    val active = state.activeConversation
                    val topBarTitle = when (activeDestination) {
                        AppDestination.CHAT -> active?.title ?: "New Chat"
                        AppDestination.AMBIENT -> "Ambient Scriber"
                        AppDestination.PATIENTS -> "Patients"
                        AppDestination.TEMPLATES -> "Templates"
                    }
                    ChatTopBar(
                        title = topBarTitle,
                        downloadStatus = state.modelDownloadStatus,
                        downloadProgress = state.modelDownloadProgress,
                        engineStatus = state.engineStatus,
                        activeBackend = state.activeEngineBackend,
                        usedCpuFallback = state.usedCpuFallback,
                        showDownloadPill = !state.showSettingsDialog,
                        onOpenSettings = state::openSettings,
                        ambientPillText = if (activeDestination != AppDestination.AMBIENT) ambient.statusPillLabel else null,
                        onClickAmbientPill = { activeDestination = AppDestination.AMBIENT },
                    )

                    if (!state.isModelReady && activeDestination == AppDestination.CHAT) {
                        ModelRequiredBanner(
                            downloadStatus = state.modelDownloadStatus,
                            downloadProgress = state.modelDownloadProgress,
                            partialBytesLabel = if (state.partialModelSizeBytes > 0L) {
                                formatBytes(state.partialModelSizeBytes)
                            } else {
                                null
                            },
                            onOpenSettings = state::openSettings,
                        )
                    }

                    when (activeDestination) {
                        AppDestination.CHAT -> {
                            ChatMessageArea(
                                conversationId = active?.id,
                                messages = active?.messages.orEmpty(),
                                streamingMessageId = state.streamingMessageId,
                                isSearchingPubMed = state.isSearchingPubMed,
                                isModelReady = state.isModelReady,
                                compactionCutoffMessageId = active?.compaction?.cutoffMessageId,
                                onSelectPrompt = state::sendPromptText,
                                onRegenerate = state::regenerateLastResponse,
                                onOpenSettings = state::openSettings,
                                modifier = Modifier.weight(1f),
                            )

                            ChatComposer(
                                inputText = state.inputText,
                                attachments = state.pendingAttachments,
                                attachmentErrors = state.attachmentErrors,
                                thinkingEnabled = state.settings.thinkingEnabled,
                                pubmedEnabled = state.activePubMedEnabled,
                                isStreaming = state.isStreaming,
                                enabled = state.isComposerInputEnabled,
                                isModelReady = state.isModelReady,
                                contextUsage = state.contextUsage,
                                isCompacting = state.isCompacting,
                                compactionProgressText = when {
                                    ambient.isUsingEngine -> "Ambient Scriber is using MedGemma 2…"
                                    patients.isUsingEngine -> "Patient Record extraction is using MedGemma 2…"
                                    else -> state.compactionProgressText
                                },
                                compactionError = state.compactionError,
                                canCompactNow = state.canCompactNow,
                                onInputChange = state::updateInput,
                                onToggleThinking = { state.updateThinkingEnabled(!state.settings.thinkingEnabled) },
                                onTogglePubMed = state::togglePubMedEnabled,
                                onPickAttachments = state::attachFilesFromPicker,
                                onRemoveAttachment = state::removePendingAttachment,
                                onDismissAttachmentErrors = state::dismissAttachmentErrors,
                                onCompactNow = state::compactActiveConversationNow,
                                onRetryCompaction = state::retryCompaction,
                                onDismissCompactionError = state::dismissCompactionError,
                                onOpenSettings = state::openSettings,
                                onSend = state::sendCurrentMessage,
                                onStop = state::stopStreaming,
                                activePatientName = state.activePatientName,
                                isPatientDeleted = state.isActivePatientDeleted,
                                isPatientLocked = state.isActivePatientLocked,
                                onSelectPatient = state::selectPatientForChat,
                                onClearPatient = state::clearPendingChatPatient,
                            )
                        }
                        AppDestination.AMBIENT -> {
                            AmbientScreen(
                                ambient = ambient,
                                isModelReady = state.isModelReady,
                                onOpenSettings = state::openSettings,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        AppDestination.PATIENTS -> {
                            PatientsScreen(
                                patients = patients,
                                isModelReady = state.isModelReady,
                                onOpenSettings = state::openSettings,
                                onOpenAmbientNote = { note ->
                                    ambient.openSavedNote(note)
                                    activeDestination = AppDestination.AMBIENT
                                },
                                onStartChatWithPatient = { patient ->
                                    state.startNewChatWithPatient(patient)
                                    activeDestination = AppDestination.CHAT
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        AppDestination.TEMPLATES -> {
                            TemplatesScreen(
                                ambient = ambient,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            if (state.showSettingsDialog) {
                SettingsDialog(
                    settings = state.settings,
                    downloadStatus = state.modelDownloadStatus,
                    downloadProgress = state.modelDownloadProgress,
                    bytesDownloaded = state.bytesDownloaded,
                    totalDownloadBytes = state.totalDownloadBytes,
                    downloadSpeedBps = state.downloadSpeedBps,
                    downloadEtaSeconds = state.downloadEtaSeconds,
                    downloadError = state.modelDownloadError,
                    tokenValidationStatus = state.tokenValidationStatus,
                    tokenValidationMessage = state.tokenValidationMessage,
                    installedModelFilename = state.installedModelFilename,
                    installedModelSizeBytes = state.installedModelSizeBytes,
                    partialModelSizeBytes = state.partialModelSizeBytes,
                    modelsDirPath = state.modelsDirPath,
                    engineStatus = state.engineStatus,
                    activeEngineBackend = state.activeEngineBackend,
                    usedCpuFallback = state.usedCpuFallback,
                    engineErrorMessage = state.engineErrorMessage,
                    systemFeasibility = state.systemFeasibility,
                    isAnalyzingSystem = state.isAnalyzingSystem,
                    platform = platform,
                    chatCount = state.conversations.size,
                    onDismiss = state::closeSettings,
                    onThemeModeChange = state::updateThemeMode,
                    onThinkingEnabledChange = state::updateThinkingEnabled,
                    onMtpEnabledChange = state::updateMtpEnabled,
                    onBackendChange = state::updateBackend,
                    onContextLengthChange = state::updateContextLength,
                    onReanalyzeSystem = state::reanalyzeSystemHardware,
                    onSystemPromptChange = state::updateSystemPrompt,
                    onReloadEngine = state::reloadEngine,
                    onHfTokenChange = state::updateHfToken,
                    onVerifyHfToken = state::verifyHfToken,
                    pubmedKeyValidationStatus = state.pubmedKeyValidationStatus,
                    pubmedKeyValidationMessage = state.pubmedKeyValidationMessage,
                    onPubMedApiKeyChange = state::updatePubMedApiKey,
                    onVerifyPubMedApiKey = state::verifyPubMedApiKey,
                    onStartModelDownload = state::startModelDownload,
                    onCancelModelDownload = state::cancelModelDownload,
                    onRemoveModel = state::removeModel,
                    onClearAllChats = state::clearAllChats,
                    onRetainAmbientAudioChange = state::updateRetainAmbientAudio,
                )
            }

            val switchTarget = state.pendingSwitchPatient
            if (switchTarget != null) {
                AlertDialog(
                    onDismissRequest = state::dismissPatientSwitchPrompt,
                    title = { Text("Start a new chat for ${switchTarget.fullName}?") },
                    text = {
                        Text(
                            "This chat is locked to ${state.activePatientName ?: "another patient"} once messages have been sent. " +
                                "Start a new chat to ask questions about ${switchTarget.fullName}?",
                        )
                    },
                    confirmButton = {
                        Button(onClick = state::confirmPatientSwitchToNewChat) {
                            Text("Start New Chat")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = state::dismissPatientSwitchPrompt) {
                            Text("Keep Current Chat")
                        }
                    },
                )
            }

            if (showExitDownloadDialog) {
                AlertDialog(
                    onDismissRequest = onDismissExitDialog,
                    title = { Text("Model download in progress") },
                    text = {
                        val percent = (state.modelDownloadProgress * 100).toInt().coerceIn(0, 100)
                        Text(
                            "The MedGemma download is currently at $percent%. " +
                                "If you exit now, the download will pause and you can resume it the next time you open AIRA.",
                        )
                    },
                    confirmButton = {
                        Button(onClick = onDismissExitDialog) {
                            Text("Keep Downloading")
                        }
                    },
                    dismissButton = {
                        TextButton(
                            onClick = onConfirmExit,
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = MaterialTheme.colorScheme.error,
                            ),
                        ) {
                            Text("Exit Anyway")
                        }
                    },
                )
            }
        }
    }
}
