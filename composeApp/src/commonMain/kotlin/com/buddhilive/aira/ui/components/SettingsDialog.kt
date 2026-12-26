package com.buddhilive.aira.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.buddhilive.aira.Platform
import com.buddhilive.aira.model.AppSettings
import com.buddhilive.aira.model.ContextLengthOption
import com.buddhilive.aira.model.DEFAULT_AIRA_SYSTEM_PROMPT
import com.buddhilive.aira.model.EngineStatus
import com.buddhilive.aira.model.HfTokenValidationStatus
import com.buddhilive.aira.model.InferenceBackend
import com.buddhilive.aira.model.MEDGEMMA_MODEL_REPO
import com.buddhilive.aira.model.MEDGEMMA_MODEL_SIZE_LABEL
import com.buddhilive.aira.model.MEDGEMMA_MODEL_URL
import com.buddhilive.aira.model.ModelDownloadError
import com.buddhilive.aira.model.ModelDownloadErrorKind
import com.buddhilive.aira.model.ModelDownloadStatus
import com.buddhilive.aira.model.NCBI_ACCOUNT_SETTINGS_URL
import com.buddhilive.aira.model.PubMedKeyValidationStatus
import com.buddhilive.aira.model.SystemFeasibility
import com.buddhilive.aira.model.ThemeMode
import com.buddhilive.aira.model.formatBytes
import com.buddhilive.aira.model.formatEta
import com.buddhilive.aira.model.formatSpeed
import com.buddhilive.aira.openExternalUrl

@Composable
fun SettingsDialog(
    settings: AppSettings,
    downloadStatus: ModelDownloadStatus,
    downloadProgress: Float,
    bytesDownloaded: Long,
    totalDownloadBytes: Long,
    downloadSpeedBps: Double,
    downloadEtaSeconds: Long?,
    downloadError: ModelDownloadError?,
    tokenValidationStatus: HfTokenValidationStatus,
    tokenValidationMessage: String?,
    installedModelFilename: String?,
    installedModelSizeBytes: Long,
    partialModelSizeBytes: Long,
    modelsDirPath: String,
    engineStatus: EngineStatus,
    activeEngineBackend: InferenceBackend?,
    usedCpuFallback: Boolean,
    engineErrorMessage: String?,
    systemFeasibility: SystemFeasibility? = null,
    isAnalyzingSystem: Boolean = false,
    platform: Platform,
    chatCount: Int,
    onDismiss: () -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit,
    onThinkingEnabledChange: (Boolean) -> Unit,
    onMtpEnabledChange: (Boolean) -> Unit,
    onBackendChange: (InferenceBackend) -> Unit,
    onContextLengthChange: (Int) -> Unit,
    onReanalyzeSystem: () -> Unit = {},
    onSystemPromptChange: (String) -> Unit,
    onReloadEngine: () -> Unit,
    onHfTokenChange: (String) -> Unit,
    onVerifyHfToken: () -> Unit,
    pubmedKeyValidationStatus: PubMedKeyValidationStatus = PubMedKeyValidationStatus.IDLE,
    pubmedKeyValidationMessage: String? = null,
    onPubMedApiKeyChange: (String) -> Unit = {},
    onVerifyPubMedApiKey: () -> Unit = {},
    onStartModelDownload: () -> Unit,
    onCancelModelDownload: () -> Unit,
    onRemoveModel: () -> Unit,
    onClearAllChats: () -> Unit,
    onRetainAmbientAudioChange: (Boolean) -> Unit = {},
) {
    var showToken by remember { mutableStateOf(false) }
    var showPubMedKey by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var confirmRemoveModel by remember { mutableStateOf(false) }

    val isDownloadingOrChecking = downloadStatus == ModelDownloadStatus.DOWNLOADING ||
        downloadStatus == ModelDownloadStatus.CHECKING
    val hasToken = settings.hfToken.isNotBlank()
    val hasPubMedKey = settings.pubmedApiKey.isNotBlank()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 640.dp)
                .heightIn(max = 780.dp)
                .border(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant,
                    RoundedCornerShape(18.dp),
                ),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 4.dp,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 24.dp, end = 12.dp, top = 16.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Settings",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Close settings",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // Scrollable body
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(22.dp),
                ) {
                    // 1. Theme selector
                    SettingsSection(
                        icon = Icons.Outlined.Palette,
                        title = "Appearance",
                    ) {
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            ThemeMode.entries.forEachIndexed { index, mode ->
                                SegmentedButton(
                                    selected = settings.themeMode == mode,
                                    onClick = { onThemeModeChange(mode) },
                                    shape = SegmentedButtonDefaults.itemShape(
                                        index = index,
                                        count = ThemeMode.entries.size,
                                    ),
                                ) {
                                    Text(mode.label)
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    // 2. Model & Inference Settings
                    SettingsSection(
                        icon = Icons.Outlined.Psychology,
                        title = "Model & Inference",
                    ) {
                        val isModelInstalled = downloadStatus == ModelDownloadStatus.READY

                        // Engine status bar
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant,
                                    RoundedCornerShape(10.dp),
                                ),
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = when {
                                            !isModelInstalled -> "Engine idle (model not installed)"
                                            engineStatus == EngineStatus.LOADING -> "Initializing LiteRT-LM engine…"
                                            engineStatus == EngineStatus.READY -> {
                                                val b = activeEngineBackend?.label ?: settings.backend.label
                                                "Engine ready · Backend: $b${if (usedCpuFallback) " (fallback)" else ""}"
                                            }
                                            engineStatus == EngineStatus.ERROR -> "Engine failed to initialize"
                                            else -> "Engine unloaded"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                        color = if (engineStatus == EngineStatus.ERROR) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                    )
                                    if (!engineErrorMessage.isNullOrBlank()) {
                                        Text(
                                            text = engineErrorMessage,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (engineStatus == EngineStatus.READY) {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            } else {
                                                MaterialTheme.colorScheme.error
                                            },
                                        )
                                    }
                                }
                                if (isModelInstalled) {
                                    TextButton(
                                        onClick = onReloadEngine,
                                        enabled = engineStatus != EngineStatus.LOADING,
                                    ) {
                                        Text("Reload")
                                    }
                                }
                            }
                        }

                        // Thinking & Reasoning toggle
                        SettingToggleRow(
                            title = "Thinking and Reasoning",
                            subtitle = "Stream step-by-step reasoning in a collapsible panel above the response (applies to next message).",
                            checked = settings.thinkingEnabled,
                            onCheckedChange = onThinkingEnabledChange,
                        )

                        // Backend selector
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Inference Backend",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                InferenceBackend.entries.forEachIndexed { index, backend ->
                                    val enabled = systemFeasibility?.isBackendFeasible(backend) ?: (backend != InferenceBackend.GPU || !isAnalyzingSystem)
                                    SegmentedButton(
                                        selected = settings.backend == backend,
                                        enabled = enabled,
                                        onClick = { onBackendChange(backend) },
                                        shape = SegmentedButtonDefaults.itemShape(
                                            index = index,
                                            count = InferenceBackend.entries.size,
                                        ),
                                    ) {
                                        Text(backend.label)
                                    }
                                }
                            }
                            Text(
                                text = when {
                                    isAnalyzingSystem && systemFeasibility == null -> "Analyzing system hardware (GPU, VRAM, RAM)…"
                                    systemFeasibility != null -> systemFeasibility.backendMessage()
                                    else -> "Auto tries GPU first and falls back to CPU if unavailable. Changing reloads the engine."
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (systemFeasibility != null && !systemFeasibility.gpuBackendFeasible) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }

                        // Context Length selector
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Context Length",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            val selectedCtx = ContextLengthOption.fromTokens(settings.contextLengthTokens)
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                ContextLengthOption.entries.forEachIndexed { index, option ->
                                    val enabled = systemFeasibility?.isContextOptionFeasible(option, settings.backend)
                                        ?: (option == ContextLengthOption.CTX_4K || !isAnalyzingSystem)
                                    SegmentedButton(
                                        selected = selectedCtx == option,
                                        enabled = enabled,
                                        onClick = { onContextLengthChange(option.tokens) },
                                        shape = SegmentedButtonDefaults.itemShape(
                                            index = index,
                                            count = ContextLengthOption.entries.size,
                                        ),
                                    ) {
                                        Text(option.label)
                                    }
                                }
                            }
                            Text(
                                text = when {
                                    isAnalyzingSystem && systemFeasibility == null -> "Analyzing memory capacity to determine feasible context lengths…"
                                    systemFeasibility != null -> systemFeasibility.contextMessage(settings.backend)
                                    else -> "8K is recommended for local RAM usage. Changing reloads the engine."
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            val lowRamWarning = systemFeasibility?.lowFreeRamWarning(settings.backend)
                            if (lowRamWarning != null) {
                                Text(
                                    text = lowRamWarning,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }

                        // System Prompt
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "System Prompt",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                TextButton(
                                    onClick = { onSystemPromptChange(DEFAULT_AIRA_SYSTEM_PROMPT) },
                                    enabled = settings.systemPrompt != DEFAULT_AIRA_SYSTEM_PROMPT,
                                ) {
                                    Text("Reset")
                                }
                            }
                            OutlinedTextField(
                                value = settings.systemPrompt,
                                onValueChange = onSystemPromptChange,
                                minLines = 3,
                                maxLines = 5,
                                modifier = Modifier.fillMaxWidth(),
                                textStyle = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    // 3. HF_TOKEN & MedGemma Model Download
                    SettingsSection(
                        icon = Icons.Outlined.Key,
                        title = "Hugging Face & Local Model",
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            OutlinedTextField(
                                value = settings.hfToken,
                                onValueChange = onHfTokenChange,
                                enabled = !isDownloadingOrChecking,
                                label = { Text("HF_TOKEN") },
                                placeholder = { Text("hf_xxxxxxxxxxxxxxxxxxxxxxxx") },
                                singleLine = true,
                                isError = tokenValidationStatus == HfTokenValidationStatus.INVALID ||
                                    tokenValidationStatus == HfTokenValidationStatus.GATED_ACCESS_DENIED,
                                visualTransformation = if (showToken) {
                                    VisualTransformation.None
                                } else {
                                    PasswordVisualTransformation()
                                },
                                trailingIcon = {
                                    IconButton(onClick = { showToken = !showToken }) {
                                        Icon(
                                            imageVector = if (showToken) {
                                                Icons.Outlined.VisibilityOff
                                            } else {
                                                Icons.Outlined.Visibility
                                            },
                                            contentDescription = if (showToken) "Hide token" else "Show token",
                                        )
                                    }
                                },
                                supportingText = {
                                    val msg = tokenValidationMessage
                                    if (msg != null) {
                                        Text(
                                            text = msg,
                                            color = when (tokenValidationStatus) {
                                                HfTokenValidationStatus.VALID -> MaterialTheme.colorScheme.primary
                                                HfTokenValidationStatus.INVALID,
                                                HfTokenValidationStatus.GATED_ACCESS_DENIED,
                                                HfTokenValidationStatus.ERROR,
                                                -> MaterialTheme.colorScheme.error
                                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                        )
                                    } else {
                                        Text(
                                            if (isDownloadingOrChecking) {
                                                "Token is locked while a download is in progress."
                                            } else {
                                                "Required to download gated MedGemma weights. Stored locally in ~/.aira/state.json."
                                            },
                                        )
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )

                            OutlinedButton(
                                onClick = onVerifyHfToken,
                                enabled = hasToken &&
                                    !isDownloadingOrChecking &&
                                    tokenValidationStatus != HfTokenValidationStatus.VALIDATING,
                                modifier = Modifier.padding(top = 8.dp).height(52.dp),
                            ) {
                                if (tokenValidationStatus == HfTokenValidationStatus.VALIDATING) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Outlined.VerifiedUser,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Verify")
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        MedGemmaDownloadCard(
                            hasToken = hasToken,
                            status = downloadStatus,
                            progress = downloadProgress,
                            bytesDownloaded = bytesDownloaded,
                            totalDownloadBytes = totalDownloadBytes,
                            downloadSpeedBps = downloadSpeedBps,
                            downloadEtaSeconds = downloadEtaSeconds,
                            downloadError = downloadError,
                            installedModelFilename = installedModelFilename,
                            installedModelSizeBytes = installedModelSizeBytes,
                            partialModelSizeBytes = partialModelSizeBytes,
                            modelsDirPath = modelsDirPath,
                            onDownload = onStartModelDownload,
                            onCancel = onCancelModelDownload,
                            onRemove = { confirmRemoveModel = true },
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    // 4. PubMed API (Optional Grounding Quota)
                    SettingsSection(
                        icon = Icons.AutoMirrored.Outlined.MenuBook,
                        title = "PubMed API (Optional)",
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            OutlinedTextField(
                                value = settings.pubmedApiKey,
                                onValueChange = onPubMedApiKeyChange,
                                label = { Text("NCBI / PubMed API Key") },
                                placeholder = { Text("Optional — increases quota to 10 req/s") },
                                singleLine = true,
                                isError = pubmedKeyValidationStatus == PubMedKeyValidationStatus.INVALID,
                                visualTransformation = if (showPubMedKey) {
                                    VisualTransformation.None
                                } else {
                                    PasswordVisualTransformation()
                                },
                                trailingIcon = {
                                    IconButton(onClick = { showPubMedKey = !showPubMedKey }) {
                                        Icon(
                                            imageVector = if (showPubMedKey) {
                                                Icons.Outlined.VisibilityOff
                                            } else {
                                                Icons.Outlined.Visibility
                                            },
                                            contentDescription = if (showPubMedKey) "Hide API key" else "Show API key",
                                        )
                                    }
                                },
                                supportingText = {
                                    val msg = pubmedKeyValidationMessage
                                    if (msg != null) {
                                        Text(
                                            text = msg,
                                            color = when (pubmedKeyValidationStatus) {
                                                PubMedKeyValidationStatus.VALID -> MaterialTheme.colorScheme.primary
                                                PubMedKeyValidationStatus.INVALID,
                                                PubMedKeyValidationStatus.ERROR,
                                                -> MaterialTheme.colorScheme.error
                                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                        )
                                    } else {
                                        Text("Stored locally in ~/.aira/aira.db. Without a key, PubMed allows 3 requests/sec.")
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )

                            OutlinedButton(
                                onClick = onVerifyPubMedApiKey,
                                enabled = hasPubMedKey &&
                                    pubmedKeyValidationStatus != PubMedKeyValidationStatus.VALIDATING,
                                modifier = Modifier.padding(top = 8.dp).height(52.dp),
                            ) {
                                if (pubmedKeyValidationStatus == PubMedKeyValidationStatus.VALIDATING) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Outlined.VerifiedUser,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Verify")
                            }
                        }

                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant,
                                    RoundedCornerShape(10.dp),
                                ),
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = "How to get a free PubMed API key (3 → 10 req/s):",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "1. Sign in to your NCBI / PubMed account.\n" +
                                        "2. Open Account Settings and scroll to API Key Management.\n" +
                                        "3. Click Create an API Key and paste it above.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                ) {
                                    TextButton(onClick = { openExternalUrl(NCBI_ACCOUNT_SETTINGS_URL) }) {
                                        Text(
                                            text = "Open NCBI Account Settings",
                                            style = MaterialTheme.typography.labelSmall,
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    // 3. Chat History Management
                    SettingsSection(
                        icon = Icons.Outlined.DeleteOutline,
                        title = "Chat History",
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Clear all conversations",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "$chatCount saved conversation${if (chatCount == 1) "" else "s"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            OutlinedButton(
                                onClick = { confirmClear = true },
                                enabled = chatCount > 0,
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error,
                                ),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Clear All")
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    // 4. Ambient Scriber
                    SettingsSection(
                        icon = Icons.Outlined.Memory,
                        title = "Ambient Scriber",
                    ) {
                        SettingToggleRow(
                            title = "Retain audio recordings after saving",
                            subtitle = "Off by default to save space and minimize stored audio. When enabled, WAV recordings are kept in ~/.aira/ambient_audio/ and deleted with the note.",
                            checked = settings.retainAmbientAudio,
                            onCheckedChange = onRetainAmbientAudioChange,
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    // 5. About / Runtime Environment
                    SettingsSection(
                        icon = Icons.Outlined.Info,
                        title = "About & Runtime Environment",
                    ) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant,
                                    RoundedCornerShape(10.dp),
                                ),
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                InfoRow("Application", "AIRA")
                                InfoRow("Operating System", platform.name)
                                InfoRow("OS Version", platform.osVersion)
                                InfoRow("Architecture", platform.architecture)
                                InfoRow("JVM Runtime", platform.runtimeVersion)

                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                                val hw = systemFeasibility?.hardware
                                val ramLabel = when {
                                    isAnalyzingSystem && hw == null -> "Analyzing…"
                                    hw?.totalRamBytes != null -> {
                                        val total = formatBytes(hw.totalRamBytes)
                                        val free = hw.availableRamBytes?.let { " (${formatBytes(it)} free)" }.orEmpty()
                                        "$total$free"
                                    }
                                    else -> "Unknown"
                                }
                                InfoRow("System RAM", ramLabel)

                                val gpu = hw?.gpu
                                InfoRow(
                                    "GPU",
                                    when {
                                        isAnalyzingSystem && hw == null -> "Analyzing…"
                                        gpu != null -> gpu.name
                                        else -> "Not detected"
                                    },
                                )

                                if (gpu != null) {
                                    val memLabel = when {
                                        gpu.isUnifiedMemory -> hw.totalRamBytes?.let { "${formatBytes(it)} (Unified)" } ?: "Unified (Unknown)"
                                        gpu.vramBytes != null -> formatBytes(gpu.vramBytes)
                                        else -> "Unknown"
                                    }
                                    InfoRow(
                                        if (gpu.isUnifiedMemory) "Unified Memory" else "GPU VRAM",
                                        memLabel,
                                    )
                                }

                                if (hw?.windowsDxcAvailable != null) {
                                    InfoRow(
                                        "Windows DXC",
                                        if (hw.windowsDxcAvailable) "Available" else "Missing (dxcompiler.dll)",
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                ) {
                                    TextButton(
                                        onClick = onReanalyzeSystem,
                                        enabled = !isAnalyzingSystem,
                                    ) {
                                        if (isAnalyzingSystem) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(14.dp),
                                                strokeWidth = 2.dp,
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Analyzing…", style = MaterialTheme.typography.labelSmall)
                                        } else {
                                            Icon(
                                                imageVector = Icons.Outlined.Refresh,
                                                contentDescription = null,
                                                modifier = Modifier.size(15.dp),
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Re-analyze", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    Button(onClick = onDismiss) {
                        Text("Done")
                    }
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear all chat history?") },
            text = {
                Text("This will permanently remove all $chatCount saved conversation${if (chatCount == 1) "" else "s"} from local storage.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmClear = false
                        onClearAllChats()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text("Clear All")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    if (confirmRemoveModel) {
        AlertDialog(
            onDismissRequest = { confirmRemoveModel = false },
            title = { Text("Remove downloaded model?") },
            text = {
                val fileDesc = installedModelFilename ?: "the MedGemma model file"
                val sizeDesc = if (installedModelSizeBytes > 0L) " (${formatBytes(installedModelSizeBytes)})" else ""
                Text("This will delete $fileDesc$sizeDesc from $modelsDirPath. Chat will be disabled until the model is downloaded again.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmRemoveModel = false
                        onRemoveModel()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text("Remove")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemoveModel = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun SettingsSection(
    icon: ImageVector,
    title: String,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        content()
    }
}

@Composable
private fun MedGemmaDownloadCard(
    hasToken: Boolean,
    status: ModelDownloadStatus,
    progress: Float,
    bytesDownloaded: Long,
    totalDownloadBytes: Long,
    downloadSpeedBps: Double,
    downloadEtaSeconds: Long?,
    downloadError: ModelDownloadError?,
    installedModelFilename: String?,
    installedModelSizeBytes: Long,
    partialModelSizeBytes: Long,
    modelsDirPath: String,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onRemove: () -> Unit,
) {
    val borderColor = when (status) {
        ModelDownloadStatus.READY -> MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
        ModelDownloadStatus.ERROR -> MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, borderColor, RoundedCornerShape(12.dp)),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Memory,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Column {
                        Text(
                            text = "MedGemma 2 E4B-IT (LiteRT-LM)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = MEDGEMMA_MODEL_REPO,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                IconButton(
                    onClick = { openExternalUrl(MEDGEMMA_MODEL_URL) },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                        contentDescription = "Open on Hugging Face",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            if (modelsDirPath.isNotBlank()) {
                Text(
                    text = "Location: $modelsDirPath",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            when (status) {
                ModelDownloadStatus.IDLE -> {
                    val sizeHint = if (totalDownloadBytes > 0L) {
                        "Download size: ${formatBytes(totalDownloadBytes)}."
                    } else {
                        "Estimated download size: $MEDGEMMA_MODEL_SIZE_LABEL."
                    }
                    Text(
                        text = if (hasToken) {
                            "$sizeHint Click Download Model to verify access and start."
                        } else {
                            "Enter a valid HF_TOKEN above to enable downloading this model."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (hasToken) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        Button(
                            onClick = onDownload,
                            enabled = hasToken,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Download,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Download Model")
                        }
                    }
                }

                ModelDownloadStatus.CHECKING -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Verifying Hugging Face token and model access…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        OutlinedButton(onClick = onCancel) {
                            Text("Cancel")
                        }
                    }
                }

                ModelDownloadStatus.DOWNLOADING -> {
                    val percent = (progress * 100).toInt().coerceIn(0, 100)
                    val bytesLabel = if (totalDownloadBytes > 0L) {
                        "${formatBytes(bytesDownloaded)} / ${formatBytes(totalDownloadBytes)}"
                    } else {
                        formatBytes(bytesDownloaded)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Downloading model weights…",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "$percent%",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        LinearProgressIndicator(
                            progress = { progress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = bytesLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "${formatSpeed(downloadSpeedBps)} · ETA ${formatEta(downloadEtaSeconds)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        OutlinedButton(onClick = onCancel) {
                            Text("Cancel")
                        }
                    }
                }

                ModelDownloadStatus.PAUSED -> {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val sizeInfo = if (totalDownloadBytes > 0L) {
                            "${formatBytes(partialModelSizeBytes)} of ${formatBytes(totalDownloadBytes)} downloaded."
                        } else {
                            "${formatBytes(partialModelSizeBytes)} downloaded."
                        }
                        Text(
                            text = "Partial download found — $sizeInfo Resume when ready.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (totalDownloadBytes > 0L) {
                            LinearProgressIndicator(
                                progress = { progress.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    ) {
                        TextButton(
                            onClick = onCancel,
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = MaterialTheme.colorScheme.error,
                            ),
                        ) {
                            Text("Discard Partial")
                        }
                        Button(
                            onClick = onDownload,
                            enabled = hasToken,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Download,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Resume Download")
                        }
                    }
                }

                ModelDownloadStatus.ERROR -> {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp),
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                val title = when (downloadError?.kind) {
                                    ModelDownloadErrorKind.INVALID_TOKEN -> "Invalid HF_TOKEN"
                                    ModelDownloadErrorKind.GATED_ACCESS_DENIED -> "Model agreement required"
                                    ModelDownloadErrorKind.DISK_SPACE -> "Storage error"
                                    ModelDownloadErrorKind.VERIFICATION_FAILED -> "Verification failed"
                                    ModelDownloadErrorKind.NETWORK -> "Download interrupted"
                                    else -> "Download failed"
                                }
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                                Text(
                                    text = downloadError?.message ?: "An unexpected error occurred.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                                if (partialModelSizeBytes > 0L) {
                                    Text(
                                        text = "Saved ${formatBytes(partialModelSizeBytes)} for resume.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f),
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (partialModelSizeBytes > 0L) {
                            TextButton(
                                onClick = onCancel,
                                colors = ButtonDefaults.textButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error,
                                ),
                            ) {
                                Text("Discard Partial")
                            }
                        }
                        if (downloadError?.kind == ModelDownloadErrorKind.GATED_ACCESS_DENIED) {
                            OutlinedButton(
                                onClick = { openExternalUrl(MEDGEMMA_MODEL_URL) },
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Open Hugging Face")
                            }
                        }
                        Button(
                            onClick = onDownload,
                            enabled = hasToken,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Retry")
                        }
                    }
                }

                ModelDownloadStatus.READY -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Column {
                                Text(
                                    text = "Installed locally",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                if (installedModelFilename != null) {
                                    Text(
                                        text = "$installedModelFilename (${formatBytes(installedModelSizeBytes)})",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        TextButton(
                            onClick = onRemove,
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = MaterialTheme.colorScheme.error,
                            ),
                        ) {
                            Text("Remove")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f).padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
