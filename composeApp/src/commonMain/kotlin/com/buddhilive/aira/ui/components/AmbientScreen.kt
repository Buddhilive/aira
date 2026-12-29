package com.buddhilive.aira.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.buddhilive.aira.ambientAudioExists
import com.buddhilive.aira.getPatient
import com.buddhilive.aira.model.AMBIENT_WARN_SECONDS_DEFAULT
import com.buddhilive.aira.model.AmbientBgStage
import com.buddhilive.aira.model.AmbientNote
import com.buddhilive.aira.model.AmbientSessionPhase
import com.buddhilive.aira.model.ChecklistEntry
import com.buddhilive.aira.model.KeyValueEntry
import com.buddhilive.aira.model.NoteSectionValue
import com.buddhilive.aira.model.NoteTemplate
import com.buddhilive.aira.model.TemplateFieldType
import com.buddhilive.aira.searchPatientsQuick
import com.buddhilive.aira.state.AmbientStateHolder
import com.buddhilive.aira.state.formatElapsed

@Composable
fun AmbientScreen(
    ambient: AmbientStateHolder,
    isModelReady: Boolean,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var pendingDeleteNote by remember { mutableStateOf<AmbientNote?>(null) }

    Box(modifier = modifier.fillMaxSize()) {
        when (ambient.sessionPhase) {
            AmbientSessionPhase.IDLE -> AmbientNotesListView(
                ambient = ambient,
                isModelReady = isModelReady,
                onOpenSettings = onOpenSettings,
                onRequestDelete = { pendingDeleteNote = it },
            )
            AmbientSessionPhase.RECORDING -> AmbientRecordingView(ambient = ambient)
            AmbientSessionPhase.TEMPLATE_SELECT -> AmbientTemplateSelectorView(ambient = ambient)
            AmbientSessionPhase.GENERATING -> AmbientGeneratingView(ambient = ambient)
            AmbientSessionPhase.REVIEW,
            AmbientSessionPhase.VIEW_SAVED,
            -> AmbientNoteDetailView(
                ambient = ambient,
                onRequestDelete = { pendingDeleteNote = it },
            )
        }

        // Toast pill
        ambient.toastMessage?.let { msg ->
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 24.dp),
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.inverseSurface,
                tonalElevation = 4.dp,
            ) {
                Text(
                    text = msg,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.inverseOnSurface,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
    }

    pendingDeleteNote?.let { note ->
        AlertDialog(
            onDismissRequest = { pendingDeleteNote = null },
            title = { Text("Delete ambient note?") },
            text = { Text("This will permanently delete \"${note.title}\" and any retained audio file.") },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDeleteNote = null
                        ambient.deleteNoteById(note.id)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteNote = null }) {
                    Text("Cancel")
                }
            },
        )
    }

    if (ambient.showRegeneratePicker) {
        RegenerateTemplateDialog(
            templates = ambient.selectorTemplates,
            onSelect = ambient::regenerateWithTemplate,
            onDismiss = ambient::dismissRegenerateTemplatePicker,
        )
    }
}

@Composable
private fun AmbientNotesListView(
    ambient: AmbientStateHolder,
    isModelReady: Boolean,
    onOpenSettings: () -> Unit,
    onRequestDelete: (AmbientNote) -> Unit,
) {
    val page = ambient.notesPage
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Header row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Ambient Notes",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "Record clinical encounters and generate structured notes locally with MedGemma 2.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Button(
                onClick = {
                    if (isModelReady) ambient.openNewSession() else onOpenSettings()
                },
                shape = RoundedCornerShape(10.dp),
            ) {
                Icon(Icons.Outlined.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("New Session")
            }
        }

        ambient.errorMessage?.let { err ->
            AmbientInlineBanner(
                text = err,
                isError = true,
                onDismiss = null,
            )
        }

        // Search input
        OutlinedTextField(
            value = ambient.notesSearchQuery,
            onValueChange = ambient::updateNotesSearch,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Search notes by title, patient, template, or transcript…") },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
            trailingIcon = {
                if (ambient.notesSearchQuery.isNotEmpty()) {
                    IconButton(onClick = { ambient.updateNotesSearch("") }) {
                        Icon(Icons.Outlined.Close, contentDescription = "Clear search", modifier = Modifier.size(16.dp))
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
        )

        if (page.items.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.size(64.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.GraphicEq,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(30.dp),
                            )
                        }
                    }
                    Text(
                        text = if (ambient.notesSearchQuery.isBlank()) "No ambient notes yet" else "No matching notes",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = if (ambient.notesSearchQuery.isBlank()) {
                            "Click \"New Session\" to record a clinical conversation and generate a structured note."
                        } else {
                            "Try a different search term or clear your filter."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 4.dp),
            ) {
                items(page.items, key = { it.id }) { note ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { ambient.openSavedNote(note) },
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                                    modifier = Modifier.size(38.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Outlined.Description,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = note.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val meta = buildList {
                                        add(note.templateName)
                                        if (note.patientInfo.name.isNotBlank()) add(note.patientInfo.name)
                                        if (note.patientInfo.encounterDate.isNotBlank()) add(note.patientInfo.encounterDate)
                                        if (note.audioDurationSeconds > 0.5) add(formatElapsed(note.audioDurationSeconds.toLong()))
                                    }.joinToString(" · ")
                                    Text(
                                        text = meta,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            IconButton(onClick = { onRequestDelete(note) }) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = "Delete note",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }

            PaginationFooter(
                currentPage = page.page,
                totalPages = page.totalPages,
                totalItems = page.totalCount,
                onPageChange = ambient::setNotesPageIndex,
            )
        }
    }
}

@Composable
private fun AmbientRecordingView(ambient: AmbientStateHolder) {
    var micMenuExpanded by remember { mutableStateOf(false) }
    val selectedDevice = ambient.inputDevices.firstOrNull { it.id == ambient.selectedDeviceId }
    val overWarnThreshold = ambient.elapsedSeconds >= AMBIENT_WARN_SECONDS_DEFAULT

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp)),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
        ) {
            Column(
                modifier = Modifier.padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(
                                if (ambient.isRecordingPaused) {
                                    MaterialTheme.colorScheme.tertiary
                                } else {
                                    MaterialTheme.colorScheme.error
                                },
                            ),
                    )
                    Text(
                        text = if (ambient.isRecordingPaused) "Paused" else "Recording Clinical Session",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                // Elapsed timer
                Text(
                    text = formatElapsed(ambient.elapsedSeconds),
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                // Live waveform level meter
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                ) {
                    ambient.waveformSamples.forEach { sample ->
                        val heightFraction = (0.12f + sample * 0.88f).coerceIn(0.12f, 1f)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height((44f * heightFraction).dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(
                                    if (ambient.isRecordingPaused) {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    },
                                ),
                        )
                    }
                }

                if (overWarnThreshold) {
                    AmbientInlineBanner(
                        text = "Session exceeds 20 minutes — transcription and synthesis may take longer on your current context length.",
                        isError = false,
                        onDismiss = null,
                    )
                }

                // Microphone selector
                Box {
                    OutlinedButton(onClick = { micMenuExpanded = true }) {
                        Icon(Icons.Outlined.Mic, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = selectedDevice?.name ?: "Default Microphone",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(Icons.Outlined.ExpandMore, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                    DropdownMenu(
                        expanded = micMenuExpanded,
                        onDismissRequest = { micMenuExpanded = false },
                    ) {
                        ambient.inputDevices.forEach { device ->
                            DropdownMenuItem(
                                text = { Text(device.name) },
                                onClick = {
                                    micMenuExpanded = false
                                    ambient.selectAudioDevice(device.id)
                                },
                            )
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // Recorder controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                ) {
                    TextButton(
                        onClick = ambient::discardCurrentRecording,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) {
                        Icon(Icons.Outlined.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Discard")
                    }
                    OutlinedButton(onClick = ambient::togglePauseRecording) {
                        Icon(
                            imageVector = if (ambient.isRecordingPaused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (ambient.isRecordingPaused) "Resume" else "Pause")
                    }
                    Button(onClick = ambient::finishRecordingAndTranscribe) {
                        Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Done")
                    }
                }
            }
        }
    }
}

@Composable
private fun AmbientTemplateSelectorView(ambient: AmbientStateHolder) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Stage banner showing live background transcription progress
        AmbientStageStepper(
            bgStage = ambient.bgStage,
            currentChunk = ambient.currentChunkIndex,
            totalChunks = ambient.chunkCount,
            statusMessage = ambient.statusMessage,
            errorMessage = ambient.errorMessage,
            onCancel = ambient::cancelActivePipeline,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Select a Note Template",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Audio is transcribing in the background. Pick a template to generate your structured note.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        OutlinedTextField(
            value = ambient.selectorSearchQuery,
            onValueChange = ambient::updateSelectorSearch,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Search templates…") },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
        )

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(ambient.selectorTemplates, key = { it.id }) { template ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { ambient.selectTemplateForSession(template) },
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = template.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                if (template.isBuiltIn) {
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                    ) {
                                        Text(
                                            text = "Built-in",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                            }
                            if (template.description.isNotBlank()) {
                                Text(
                                    text = template.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = template.sections.joinToString(" · ") { it.title },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Button(onClick = { ambient.selectTemplateForSession(template) }) {
                            Text("Use Template")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AmbientGeneratingView(ambient: AmbientStateHolder) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 580.dp)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp)),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
        ) {
            Column(
                modifier = Modifier.padding(28.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (ambient.bgStage == AmbientBgStage.ERROR) {
                    Icon(
                        imageVector = Icons.Outlined.WarningAmber,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(40.dp),
                    )
                } else {
                    CircularProgressIndicator(modifier = Modifier.size(40.dp), strokeWidth = 3.dp)
                }

                Text(
                    text = when (ambient.bgStage) {
                        AmbientBgStage.TRANSCRIBING -> "Transcribing Clinical Audio…"
                        AmbientBgStage.GENERATING -> "Generating ${ambient.selectedTemplate?.name ?: "Structured Note"}…"
                        AmbientBgStage.ERROR -> "Processing Interrupted"
                        else -> "Processing…"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )

                AmbientStageStepper(
                    bgStage = ambient.bgStage,
                    currentChunk = ambient.currentChunkIndex,
                    totalChunks = ambient.chunkCount,
                    statusMessage = ambient.statusMessage,
                    errorMessage = ambient.errorMessage,
                    onCancel = ambient::cancelActivePipeline,
                )

                if (ambient.transcriptText.isNotBlank()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 180.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "Live Transcript Preview",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = ambient.transcriptText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }

                OutlinedButton(onClick = ambient::cancelActivePipeline) {
                    Text(if (ambient.bgStage == AmbientBgStage.ERROR) "Back to Notes" else "Cancel")
                }
            }
        }
    }
}

@Composable
private fun AmbientStageStepper(
    bgStage: AmbientBgStage,
    currentChunk: Int,
    totalChunks: Int,
    statusMessage: String?,
    errorMessage: String?,
    onCancel: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StageChip("1. Recorded", done = true, active = false)
                StageChip(
                    label = if (totalChunks > 0 && bgStage == AmbientBgStage.TRANSCRIBING) {
                        "2. Transcribing ($currentChunk/$totalChunks)"
                    } else {
                        "2. Transcribed"
                    },
                    done = bgStage == AmbientBgStage.WAITING_FOR_TEMPLATE ||
                        bgStage == AmbientBgStage.GENERATING ||
                        bgStage == AmbientBgStage.READY,
                    active = bgStage == AmbientBgStage.TRANSCRIBING,
                )
                StageChip(
                    label = "3. Structuring",
                    done = bgStage == AmbientBgStage.READY,
                    active = bgStage == AmbientBgStage.GENERATING,
                )
            }
            if (bgStage == AmbientBgStage.TRANSCRIBING || bgStage == AmbientBgStage.GENERATING) {
                if (bgStage == AmbientBgStage.TRANSCRIBING && totalChunks > 0) {
                    LinearProgressIndicator(
                        progress = { (currentChunk.toFloat() / totalChunks.toFloat()).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
            statusMessage?.let {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onCancel, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                        Text("Cancel", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            errorMessage?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun StageChip(label: String, done: Boolean, active: Boolean) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        when {
            done -> Icon(
                Icons.Outlined.CheckCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(14.dp),
            )
            active -> CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 2.dp)
            else -> Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.outlineVariant),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (active || done) FontWeight.SemiBold else FontWeight.Normal,
            color = when {
                active -> MaterialTheme.colorScheme.primary
                done -> MaterialTheme.colorScheme.onSurface
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

@Composable
private fun AmbientNoteDetailView(
    ambient: AmbientStateHolder,
    onRequestDelete: (AmbientNote) -> Unit,
) {
    val note = ambient.activeNote ?: return
    var transcriptExpanded by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        // Action toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                IconButton(onClick = ambient::backToNotesList) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back to notes")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (ambient.isEditingNote) "Editing Note" else note.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${note.templateName}${if (ambient.isSavedNote) " · Saved" else " · Unsaved draft"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (ambient.isEditingNote) {
                    OutlinedButton(onClick = ambient::cancelEditMode) {
                        Text("Cancel")
                    }
                    Button(onClick = ambient::saveActiveNote) {
                        Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save Note")
                    }
                } else {
                    if (!ambient.isSavedNote) {
                        Button(onClick = ambient::saveActiveNote) {
                            Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Save Note")
                        }
                    }
                    OutlinedButton(onClick = ambient::enterEditMode) {
                        Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Edit")
                    }
                    IconButton(onClick = ambient::copyActiveNoteMarkdown) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy Markdown", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = ambient::openRegenerateTemplatePicker) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Regenerate with different template", modifier = Modifier.size(18.dp))
                    }
                    if (ambient.isSavedNote) {
                        IconButton(onClick = { onRequestDelete(note) }) {
                            Icon(
                                Icons.Outlined.DeleteOutline,
                                contentDescription = "Delete note",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Scrollable note content
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            ambient.errorMessage?.let { err ->
                AmbientInlineBanner(text = err, isError = false, onDismiss = null)
            }

            // Optional retained audio playback bar
            val audioPath = note.audioFilePath
            if (!audioPath.isNullOrBlank() && ambientAudioExists(audioPath)) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        IconButton(onClick = ambient::toggleAudioPlayback, modifier = Modifier.size(34.dp)) {
                            Icon(
                                imageVector = if (ambient.isPlayingAudio) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                                contentDescription = if (ambient.isPlayingAudio) "Stop playback" else "Play audio",
                            )
                        }
                        Text(
                            text = if (ambient.isPlayingAudio) {
                                "Playing session recording…"
                            } else {
                                "Session recording (${formatElapsed(note.audioDurationSeconds.toLong())})"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            // Title editor (edit mode only)
            if (ambient.isEditingNote) {
                OutlinedTextField(
                    value = note.title,
                    onValueChange = ambient::updateDraftTitle,
                    label = { Text("Note Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // Built-in Patient Info header
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Patient Information",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    val p = note.patientInfo
                    val linkedPatient = remember(note.patientId) {
                        note.patientId?.let { getPatient(it) }
                    }
                    var patientPickerOpen by remember { mutableStateOf(false) }
                    var patientPickerQuery by remember { mutableStateOf("") }
                    val candidatePatients = remember(patientPickerOpen, patientPickerQuery) {
                        if (patientPickerOpen) searchPatientsQuick(patientPickerQuery, 8) else emptyList()
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        if (linkedPatient != null) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = "Linked Patient: ${linkedPatient.fullName}",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                    IconButton(
                                        onClick = { ambient.linkActiveNoteToPatient(null) },
                                        modifier = Modifier.size(20.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Close,
                                            contentDescription = "Unlink patient",
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.size(14.dp),
                                        )
                                    }
                                }
                            }
                        } else {
                            Text(
                                text = "Not linked to a Patient Record",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        Box {
                            OutlinedButton(
                                onClick = {
                                    patientPickerQuery = ""
                                    patientPickerOpen = true
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = if (linkedPatient == null) "Link Patient" else "Change Patient",
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                            DropdownMenu(
                                expanded = patientPickerOpen,
                                onDismissRequest = { patientPickerOpen = false },
                            ) {
                                OutlinedTextField(
                                    value = patientPickerQuery,
                                    onValueChange = { patientPickerQuery = it },
                                    placeholder = { Text("Search patient…") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .widthIn(min = 240.dp)
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                )
                                if (candidatePatients.isEmpty()) {
                                    DropdownMenuItem(
                                        text = { Text("No patients found") },
                                        onClick = {},
                                        enabled = false,
                                    )
                                } else {
                                    candidatePatients.forEach { pat ->
                                        DropdownMenuItem(
                                            text = {
                                                Column {
                                                    Text(pat.fullName, fontWeight = FontWeight.Medium)
                                                    val sub = listOfNotNull(
                                                        pat.mrn.takeIf(String::isNotBlank)?.let { "MRN: $it" },
                                                        pat.dobOrAge.takeIf(String::isNotBlank),
                                                    ).joinToString(" · ")
                                                    if (sub.isNotBlank()) {
                                                        Text(
                                                            sub,
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        )
                                                    }
                                                }
                                            },
                                            onClick = {
                                                patientPickerOpen = false
                                                ambient.linkActiveNoteToPatient(pat)
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (ambient.isEditingNote) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedTextField(
                                value = p.name,
                                onValueChange = { ambient.updateDraftPatientInfo(p.copy(name = it)) },
                                label = { Text("Patient Name") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = p.ageOrDob,
                                onValueChange = { ambient.updateDraftPatientInfo(p.copy(ageOrDob = it)) },
                                label = { Text("Age / DOB") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedTextField(
                                value = p.sexGender,
                                onValueChange = { ambient.updateDraftPatientInfo(p.copy(sexGender = it)) },
                                label = { Text("Sex / Gender") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = p.patientId,
                                onValueChange = { ambient.updateDraftPatientInfo(p.copy(patientId = it)) },
                                label = { Text("Patient ID / MRN") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = p.encounterDate,
                                onValueChange = { ambient.updateDraftPatientInfo(p.copy(encounterDate = it)) },
                                label = { Text("Encounter Date") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(24.dp),
                        ) {
                            PatientFieldChip("Name", p.name, Modifier.weight(1f))
                            PatientFieldChip("Age / DOB", p.ageOrDob, Modifier.weight(1f))
                            PatientFieldChip("Sex / Gender", p.sexGender, Modifier.weight(1f))
                            PatientFieldChip("ID / MRN", p.patientId, Modifier.weight(1f))
                            PatientFieldChip("Date", p.encounterDate, Modifier.weight(1f))
                        }
                    }
                }
            }

            // Structured note sections
            note.sections.forEach { section ->
                NoteSectionCard(
                    section = section,
                    editing = ambient.isEditingNote,
                    onTextChange = { ambient.updateSectionText(section.sectionId, it) },
                    onListChange = { ambient.updateSectionList(section.sectionId, it) },
                    onKvChange = { ambient.updateSectionKv(section.sectionId, it) },
                    onChecklistChange = { ambient.updateSectionChecklist(section.sectionId, it) },
                )
            }

            // Collapsible raw transcript panel
            if (note.rawTranscript.isNotBlank()) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { transcriptExpanded = !transcriptExpanded }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "Raw Encounter Transcript",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Medium,
                            )
                            Icon(
                                imageVector = if (transcriptExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                contentDescription = null,
                            )
                        }
                        AnimatedVisibility(visible = transcriptExpanded) {
                            Column {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                Text(
                                    text = note.rawTranscript,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(16.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PatientFieldChip(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value.ifBlank { "—" },
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun NoteSectionCard(
    section: NoteSectionValue,
    editing: Boolean,
    onTextChange: (String) -> Unit,
    onListChange: (List<String>) -> Unit,
    onKvChange: (List<KeyValueEntry>) -> Unit,
    onChecklistChange: (List<ChecklistEntry>) -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = section.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )

            when (section.fieldType) {
                TemplateFieldType.PARAGRAPH -> {
                    if (editing) {
                        OutlinedTextField(
                            value = section.textValue,
                            onValueChange = onTextChange,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 84.dp),
                            placeholder = { Text("Enter clinical details…") },
                        )
                    } else {
                        Text(
                            text = section.textValue.ifBlank { "None documented." },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (section.textValue.isBlank()) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        )
                    }
                }
                TemplateFieldType.BULLET_LIST -> {
                    if (editing) {
                        OutlinedTextField(
                            value = section.listItems.joinToString("\n"),
                            onValueChange = { raw -> onListChange(raw.lines()) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 84.dp),
                            label = { Text("One item per line") },
                        )
                    } else if (section.listItems.isEmpty()) {
                        Text("None documented.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            section.listItems.filter { it.isNotBlank() }.forEach { item ->
                                Text("• $item", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
                TemplateFieldType.KEY_VALUE -> {
                    if (editing) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            section.kvPairs.forEachIndexed { idx, kv ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    OutlinedTextField(
                                        value = kv.key,
                                        onValueChange = { k ->
                                            onKvChange(section.kvPairs.mapIndexed { i, e -> if (i == idx) e.copy(key = k) else e })
                                        },
                                        label = { Text("Field") },
                                        singleLine = true,
                                        modifier = Modifier.weight(0.4f),
                                    )
                                    OutlinedTextField(
                                        value = kv.value,
                                        onValueChange = { v ->
                                            onKvChange(section.kvPairs.mapIndexed { i, e -> if (i == idx) e.copy(value = v) else e })
                                        },
                                        label = { Text("Value") },
                                        singleLine = true,
                                        modifier = Modifier.weight(0.6f),
                                    )
                                    IconButton(onClick = { onKvChange(section.kvPairs.filterIndexed { i, _ -> i != idx }) }) {
                                        Icon(Icons.Outlined.Close, contentDescription = "Remove pair", modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                            TextButton(onClick = { onKvChange(section.kvPairs + KeyValueEntry("", "")) }) {
                                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Add Field")
                            }
                        }
                    } else if (section.kvPairs.isEmpty()) {
                        Text("None documented.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            section.kvPairs.forEach { kv ->
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = "${kv.key}:",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    Text(text = kv.value, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                }
                TemplateFieldType.CHECKLIST -> {
                    if (editing) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            section.checklistItems.forEachIndexed { idx, item ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Checkbox(
                                        checked = item.checked,
                                        onCheckedChange = { c ->
                                            onChecklistChange(section.checklistItems.mapIndexed { i, e -> if (i == idx) e.copy(checked = c) else e })
                                        },
                                    )
                                    OutlinedTextField(
                                        value = item.label,
                                        onValueChange = { l ->
                                            onChecklistChange(section.checklistItems.mapIndexed { i, e -> if (i == idx) e.copy(label = l) else e })
                                        },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                    )
                                    IconButton(onClick = { onChecklistChange(section.checklistItems.filterIndexed { i, _ -> i != idx }) }) {
                                        Icon(Icons.Outlined.Close, contentDescription = "Remove item", modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                            TextButton(onClick = { onChecklistChange(section.checklistItems + ChecklistEntry("", false)) }) {
                                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Add Item")
                            }
                        }
                    } else if (section.checklistItems.isEmpty()) {
                        Text("None documented.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            section.checklistItems.forEachIndexed { idx, item ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.clickable {
                                        onChecklistChange(
                                            section.checklistItems.mapIndexed { i, e ->
                                                if (i == idx) e.copy(checked = !e.checked) else e
                                            },
                                        )
                                    },
                                ) {
                                    Checkbox(
                                        checked = item.checked,
                                        onCheckedChange = { c ->
                                            onChecklistChange(
                                                section.checklistItems.mapIndexed { i, e ->
                                                    if (i == idx) e.copy(checked = c) else e
                                                },
                                            )
                                        },
                                    )
                                    Text(text = item.label, style = MaterialTheme.typography.bodyMedium)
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
private fun RegenerateTemplateDialog(
    templates: List<NoteTemplate>,
    onSelect: (NoteTemplate) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .heightIn(max = 520.dp)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Regenerate with Template",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Reuses the existing encounter transcript without re-transcribing.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LazyColumn(
                    modifier = Modifier.weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(templates, key = { it.id }) { tpl ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onSelect(tpl) },
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(tpl.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                    Text(
                                        tpl.sections.joinToString(" · ") { it.title },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                }
            }
        }
    }
}

@Composable
internal fun AmbientInlineBanner(
    text: String,
    isError: Boolean,
    onDismiss: (() -> Unit)?,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = if (isError) {
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f)
        } else {
            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
        },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.WarningAmber,
                contentDescription = null,
                tint = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (onDismiss != null) {
                IconButton(onClick = onDismiss, modifier = Modifier.size(24.dp)) {
                    Icon(Icons.Outlined.Close, contentDescription = "Dismiss", modifier = Modifier.size(14.dp))
                }
            }
        }
    }
}

@Composable
internal fun PaginationFooter(
    currentPage: Int,
    totalPages: Int,
    totalItems: Int,
    onPageChange: (Int) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = "$totalItems total item${if (totalItems == 1) "" else "s"}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            IconButton(
                onClick = { onPageChange(currentPage - 1) },
                enabled = currentPage > 0,
            ) {
                Icon(Icons.Outlined.ChevronLeft, contentDescription = "Previous page")
            }
            Text(
                text = "Page ${currentPage + 1} of $totalPages",
                style = MaterialTheme.typography.labelMedium,
            )
            IconButton(
                onClick = { onPageChange(currentPage + 1) },
                enabled = currentPage + 1 < totalPages,
            ) {
                Icon(Icons.Outlined.ChevronRight, contentDescription = "Next page")
            }
        }
    }
}
