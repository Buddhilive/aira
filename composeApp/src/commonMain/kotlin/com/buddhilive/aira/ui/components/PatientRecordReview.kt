package com.buddhilive.aira.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.NavigateBefore
import androidx.compose.material.icons.automirrored.outlined.NavigateNext
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.ZoomOut
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.buddhilive.aira.model.BillLineItem
import com.buddhilive.aira.model.KeyValueEntry
import com.buddhilive.aira.model.LabTestItem
import com.buddhilive.aira.model.MedicalRecord
import com.buddhilive.aira.model.MedicationItem
import com.buddhilive.aira.model.RecordCategory
import com.buddhilive.aira.model.RecordStatus

@Composable
fun RecordReviewSplitPane(
    patientName: String,
    record: MedicalRecord,
    isExtracting: Boolean,
    extractionProgressText: String?,
    extractionError: String?,
    isModelReady: Boolean,
    onBack: () -> Unit,
    onUpdateRecord: ((MedicalRecord) -> MedicalRecord) -> Unit,
    onSaveDraft: () -> Unit,
    onApprove: () -> Unit,
    onSaveApprovedEdits: () -> Unit,
    onReextract: () -> Unit,
    onCancelExtraction: () -> Unit,
    onDelete: () -> Unit,
) {
    val pages = record.allPreviewImagePaths
    var currentPageIdx by remember(record.id) { mutableIntStateOf(0) }
    var zoomScale by remember(record.id) { mutableFloatStateOf(1f) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val safePageIdx = currentPageIdx.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
    val isPending = record.status == RecordStatus.PENDING_REVIEW

    Column(modifier = Modifier.fillMaxSize()) {
        // Top action bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(onClick = onBack, enabled = !isExtracting) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back to Profile")
                }
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = if (isPending) "Verify & Approve Record" else "Edit Medical Record",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (isPending) MaterialTheme.colorScheme.tertiaryContainer
                            else MaterialTheme.colorScheme.primaryContainer,
                        ) {
                            Text(
                                text = record.status.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isPending) MaterialTheme.colorScheme.onTertiaryContainer
                                else MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                    if (patientName.isNotBlank()) {
                        Text(
                            text = "Patient: $patientName",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (pages.isNotEmpty()) {
                    OutlinedButton(
                        onClick = onReextract,
                        enabled = !isExtracting && isModelReady,
                    ) {
                        Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Re-extract")
                    }
                }
                IconButton(
                    onClick = { showDeleteConfirm = true },
                    enabled = !isExtracting,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = "Delete Record",
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
                if (isPending) {
                    OutlinedButton(onClick = onSaveDraft, enabled = !isExtracting) {
                        Text("Save Draft")
                    }
                    Button(onClick = onApprove, enabled = !isExtracting) {
                        Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Approve & Add", fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    Button(onClick = onSaveApprovedEdits, enabled = !isExtracting) {
                        Text("Save Changes", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        if (isExtracting) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f))
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Text(
                    text = extractionProgressText ?: "Extracting with MedGemma 2…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onCancelExtraction) {
                    Text("Cancel")
                }
            }
        }

        if (!extractionError.isNullOrBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = extractionError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
        }

        // Split-pane content
        Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
            // Left pane: Scan preview (if attached)
            if (pages.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .weight(0.46f)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
                ) {
                    // Preview toolbar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { currentPageIdx = (safePageIdx - 1).coerceAtLeast(0) },
                                enabled = safePageIdx > 0,
                                modifier = Modifier.size(30.dp),
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.NavigateBefore, contentDescription = "Previous page")
                            }
                            Text(
                                text = "Page ${safePageIdx + 1} / ${pages.size}",
                                style = MaterialTheme.typography.labelMedium,
                            )
                            IconButton(
                                onClick = { currentPageIdx = (safePageIdx + 1).coerceAtMost(pages.lastIndex) },
                                enabled = safePageIdx < pages.lastIndex,
                                modifier = Modifier.size(30.dp),
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.NavigateNext, contentDescription = "Next page")
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { zoomScale = (zoomScale - 0.25f).coerceAtLeast(0.5f) },
                                modifier = Modifier.size(30.dp),
                            ) {
                                Icon(Icons.Outlined.ZoomOut, contentDescription = "Zoom out", modifier = Modifier.size(18.dp))
                            }
                            Text(
                                text = "${(zoomScale * 100).toInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                            )
                            IconButton(
                                onClick = { zoomScale = (zoomScale + 0.25f).coerceAtMost(3.0f) },
                                modifier = Modifier.size(30.dp),
                            ) {
                                Icon(Icons.Outlined.ZoomIn, contentDescription = "Zoom in", modifier = Modifier.size(18.dp))
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .horizontalScroll(rememberScrollState())
                            .padding(16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        val bitmap = rememberLocalImageBitmap(pages[safePageIdx])
                        if (bitmap != null) {
                            Image(
                                bitmap = bitmap,
                                contentDescription = "Scan page ${safePageIdx + 1}",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .graphicsLayer(
                                        scaleX = zoomScale,
                                        scaleY = zoomScale,
                                    ),
                            )
                        } else {
                            Text(
                                text = "Preview unavailable for ${pages[safePageIdx]}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }

            // Right pane: Editable structured form
            Column(
                modifier = Modifier
                    .weight(if (pages.isNotEmpty()) 0.54f else 1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Category selector + date
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    var categoryMenuExpanded by remember { mutableStateOf(false) }
                    Box(modifier = Modifier.weight(1f)) {
                        OutlinedButton(
                            onClick = { categoryMenuExpanded = true },
                            modifier = Modifier.fillMaxWidth().height(54.dp),
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Text("Category: ${record.category.label}", maxLines = 1)
                        }
                        DropdownMenu(
                            expanded = categoryMenuExpanded,
                            onDismissRequest = { categoryMenuExpanded = false },
                        ) {
                            RecordCategory.entries.forEach { cat ->
                                DropdownMenuItem(
                                    text = { Text(cat.label) },
                                    onClick = {
                                        categoryMenuExpanded = false
                                        onUpdateRecord { it.copy(category = cat) }
                                    },
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = record.recordDate,
                        onValueChange = { v -> onUpdateRecord { it.copy(recordDate = v) } },
                        label = { Text("Record Date") },
                        placeholder = { Text("YYYY-MM-DD") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }

                OutlinedTextField(
                    value = record.title,
                    onValueChange = { v -> onUpdateRecord { it.copy(title = v) } },
                    label = { Text("Record Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = record.facilityOrProvider,
                    onValueChange = { v -> onUpdateRecord { it.copy(facilityOrProvider = v) } },
                    label = { Text("Facility / Lab / Clinic / Provider") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = record.summary,
                    onValueChange = { v -> onUpdateRecord { it.copy(summary = v) } },
                    label = { Text("Clinical Summary") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth(),
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // Category-specific structured fields
                StructuredFieldsEditor(
                    record = record,
                    onUpdateRecord = onUpdateRecord,
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                OutlinedTextField(
                    value = record.notes,
                    onValueChange = { v -> onUpdateRecord { it.copy(notes = v) } },
                    label = { Text("Additional Notes") },
                    minLines = 2,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete this record?") },
            text = { Text("This permanently deletes the record and any stored scan files.") },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        onDelete()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun StructuredFieldsEditor(
    record: MedicalRecord,
    onUpdateRecord: ((MedicalRecord) -> MedicalRecord) -> Unit,
) {
    val sd = record.structuredData

    when (record.category) {
        RecordCategory.LAB_REPORT -> {
            SectionHeaderWithAdd(
                title = "Lab Test Results (${sd.labTests.size})",
                onAdd = {
                    onUpdateRecord {
                        it.copy(structuredData = it.structuredData.copy(labTests = it.structuredData.labTests + LabTestItem()))
                    }
                },
            )
            sd.labTests.forEachIndexed { idx, test ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp)),
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = test.testName,
                                onValueChange = { v ->
                                    onUpdateRecord { r ->
                                        val list = r.structuredData.labTests.toMutableList()
                                        list[idx] = list[idx].copy(testName = v)
                                        r.copy(structuredData = r.structuredData.copy(labTests = list))
                                    }
                                },
                                label = { Text("Test Name") },
                                singleLine = true,
                                modifier = Modifier.weight(1.4f),
                            )
                            OutlinedTextField(
                                value = test.value,
                                onValueChange = { v ->
                                    onUpdateRecord { r ->
                                        val list = r.structuredData.labTests.toMutableList()
                                        list[idx] = list[idx].copy(value = v)
                                        r.copy(structuredData = r.structuredData.copy(labTests = list))
                                    }
                                },
                                label = { Text("Value") },
                                singleLine = true,
                                modifier = Modifier.weight(0.8f),
                            )
                            OutlinedTextField(
                                value = test.unit,
                                onValueChange = { v ->
                                    onUpdateRecord { r ->
                                        val list = r.structuredData.labTests.toMutableList()
                                        list[idx] = list[idx].copy(unit = v)
                                        r.copy(structuredData = r.structuredData.copy(labTests = list))
                                    }
                                },
                                label = { Text("Unit") },
                                singleLine = true,
                                modifier = Modifier.weight(0.7f),
                            )
                            IconButton(
                                onClick = {
                                    onUpdateRecord { r ->
                                        val list = r.structuredData.labTests.toMutableList().apply { removeAt(idx) }
                                        r.copy(structuredData = r.structuredData.copy(labTests = list))
                                    }
                                },
                            ) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Remove row", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = test.referenceRange,
                                onValueChange = { v ->
                                    onUpdateRecord { r ->
                                        val list = r.structuredData.labTests.toMutableList()
                                        list[idx] = list[idx].copy(referenceRange = v)
                                        r.copy(structuredData = r.structuredData.copy(labTests = list))
                                    }
                                },
                                label = { Text("Reference Range") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = test.flag,
                                onValueChange = { v ->
                                    onUpdateRecord { r ->
                                        val list = r.structuredData.labTests.toMutableList()
                                        list[idx] = list[idx].copy(flag = v)
                                        r.copy(structuredData = r.structuredData.copy(labTests = list))
                                    }
                                },
                                label = { Text("Flag (Normal/High/Low)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }

        RecordCategory.PRESCRIPTION -> {
            OutlinedTextField(
                value = sd.prescriber,
                onValueChange = { v ->
                    onUpdateRecord { it.copy(structuredData = it.structuredData.copy(prescriber = v)) }
                },
                label = { Text("Prescriber") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            SectionHeaderWithAdd(
                title = "Medications (${sd.medications.size})",
                onAdd = {
                    onUpdateRecord {
                        it.copy(structuredData = it.structuredData.copy(medications = it.structuredData.medications + MedicationItem()))
                    }
                },
            )
            sd.medications.forEachIndexed { idx, med ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp)),
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = med.name,
                                onValueChange = { v ->
                                    onUpdateRecord { r ->
                                        val list = r.structuredData.medications.toMutableList()
                                        list[idx] = list[idx].copy(name = v)
                                        r.copy(structuredData = r.structuredData.copy(medications = list))
                                    }
                                },
                                label = { Text("Medication") },
                                singleLine = true,
                                modifier = Modifier.weight(1.3f),
                            )
                            OutlinedTextField(
                                value = med.dosage,
                                onValueChange = { v ->
                                    onUpdateRecord { r ->
                                        val list = r.structuredData.medications.toMutableList()
                                        list[idx] = list[idx].copy(dosage = v)
                                        r.copy(structuredData = r.structuredData.copy(medications = list))
                                    }
                                },
                                label = { Text("Dosage") },
                                singleLine = true,
                                modifier = Modifier.weight(0.9f),
                            )
                            IconButton(
                                onClick = {
                                    onUpdateRecord { r ->
                                        val list = r.structuredData.medications.toMutableList().apply { removeAt(idx) }
                                        r.copy(structuredData = r.structuredData.copy(medications = list))
                                    }
                                },
                            ) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Remove", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = med.frequency,
                                onValueChange = { v ->
                                    onUpdateRecord { r ->
                                        val list = r.structuredData.medications.toMutableList()
                                        list[idx] = list[idx].copy(frequency = v)
                                        r.copy(structuredData = r.structuredData.copy(medications = list))
                                    }
                                },
                                label = { Text("Frequency") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = med.duration,
                                onValueChange = { v ->
                                    onUpdateRecord { r ->
                                        val list = r.structuredData.medications.toMutableList()
                                        list[idx] = list[idx].copy(duration = v)
                                        r.copy(structuredData = r.structuredData.copy(medications = list))
                                    }
                                },
                                label = { Text("Duration") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        OutlinedTextField(
                            value = med.instructions,
                            onValueChange = { v ->
                                onUpdateRecord { r ->
                                    val list = r.structuredData.medications.toMutableList()
                                    list[idx] = list[idx].copy(instructions = v)
                                    r.copy(structuredData = r.structuredData.copy(medications = list))
                                }
                            },
                            label = { Text("Instructions") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }

        RecordCategory.PHARMACY_BILL -> {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = sd.pharmacyName,
                    onValueChange = { v ->
                        onUpdateRecord { it.copy(structuredData = it.structuredData.copy(pharmacyName = v)) }
                    },
                    label = { Text("Pharmacy Name") },
                    singleLine = true,
                    modifier = Modifier.weight(1.4f),
                )
                OutlinedTextField(
                    value = sd.billCurrency,
                    onValueChange = { v ->
                        onUpdateRecord { it.copy(structuredData = it.structuredData.copy(billCurrency = v)) }
                    },
                    label = { Text("Currency") },
                    singleLine = true,
                    modifier = Modifier.weight(0.6f),
                )
                OutlinedTextField(
                    value = sd.billTotal,
                    onValueChange = { v ->
                        onUpdateRecord { it.copy(structuredData = it.structuredData.copy(billTotal = v)) }
                    },
                    label = { Text("Total") },
                    singleLine = true,
                    modifier = Modifier.weight(0.8f),
                )
            }
            SectionHeaderWithAdd(
                title = "Bill Line Items (${sd.billItems.size})",
                onAdd = {
                    onUpdateRecord {
                        it.copy(structuredData = it.structuredData.copy(billItems = it.structuredData.billItems + BillLineItem()))
                    }
                },
            )
            sd.billItems.forEachIndexed { idx, item ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = item.itemName,
                        onValueChange = { v ->
                            onUpdateRecord { r ->
                                val list = r.structuredData.billItems.toMutableList()
                                list[idx] = list[idx].copy(itemName = v)
                                r.copy(structuredData = r.structuredData.copy(billItems = list))
                            }
                        },
                        label = { Text("Item") },
                        singleLine = true,
                        modifier = Modifier.weight(1.5f),
                    )
                    OutlinedTextField(
                        value = item.quantity,
                        onValueChange = { v ->
                            onUpdateRecord { r ->
                                val list = r.structuredData.billItems.toMutableList()
                                list[idx] = list[idx].copy(quantity = v)
                                r.copy(structuredData = r.structuredData.copy(billItems = list))
                            }
                        },
                        label = { Text("Qty") },
                        singleLine = true,
                        modifier = Modifier.weight(0.5f),
                    )
                    OutlinedTextField(
                        value = item.totalPrice,
                        onValueChange = { v ->
                            onUpdateRecord { r ->
                                val list = r.structuredData.billItems.toMutableList()
                                list[idx] = list[idx].copy(totalPrice = v)
                                r.copy(structuredData = r.structuredData.copy(billItems = list))
                            }
                        },
                        label = { Text("Price") },
                        singleLine = true,
                        modifier = Modifier.weight(0.7f),
                    )
                    IconButton(
                        onClick = {
                            onUpdateRecord { r ->
                                val list = r.structuredData.billItems.toMutableList().apply { removeAt(idx) }
                                r.copy(structuredData = r.structuredData.copy(billItems = list))
                            }
                        },
                    ) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Remove", tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }

        RecordCategory.MEDICAL_IMAGING -> {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = sd.imaging.modality,
                    onValueChange = { v ->
                        onUpdateRecord { it.copy(structuredData = it.structuredData.copy(imaging = it.structuredData.imaging.copy(modality = v))) }
                    },
                    label = { Text("Modality (X-Ray, CT, MRI, US)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = sd.imaging.bodyPart,
                    onValueChange = { v ->
                        onUpdateRecord { it.copy(structuredData = it.structuredData.copy(imaging = it.structuredData.imaging.copy(bodyPart = v))) }
                    },
                    label = { Text("Body Part / Region") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }
            OutlinedTextField(
                value = sd.imaging.findings,
                onValueChange = { v ->
                    onUpdateRecord { it.copy(structuredData = it.structuredData.copy(imaging = it.structuredData.imaging.copy(findings = v))) }
                },
                label = { Text("Findings") },
                minLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = sd.imaging.impression,
                onValueChange = { v ->
                    onUpdateRecord { it.copy(structuredData = it.structuredData.copy(imaging = it.structuredData.imaging.copy(impression = v))) }
                },
                label = { Text("Impression / Conclusion") },
                minLines = 2,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        RecordCategory.CLINICAL_NOTE -> {
            OutlinedTextField(
                value = sd.clinicalNote.provider,
                onValueChange = { v ->
                    onUpdateRecord { it.copy(structuredData = it.structuredData.copy(clinicalNote = it.structuredData.clinicalNote.copy(provider = v))) }
                },
                label = { Text("Attending Provider") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = sd.clinicalNote.chiefComplaint,
                onValueChange = { v ->
                    onUpdateRecord { it.copy(structuredData = it.structuredData.copy(clinicalNote = it.structuredData.clinicalNote.copy(chiefComplaint = v))) }
                },
                label = { Text("Chief Complaint") },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = sd.clinicalNote.diagnosis,
                onValueChange = { v ->
                    onUpdateRecord { it.copy(structuredData = it.structuredData.copy(clinicalNote = it.structuredData.clinicalNote.copy(diagnosis = v))) }
                },
                label = { Text("Diagnosis") },
                minLines = 2,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = sd.clinicalNote.plan,
                onValueChange = { v ->
                    onUpdateRecord { it.copy(structuredData = it.structuredData.copy(clinicalNote = it.structuredData.clinicalNote.copy(plan = v))) }
                },
                label = { Text("Treatment Plan / Follow-up") },
                minLines = 2,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        RecordCategory.OTHER -> {
            SectionHeaderWithAdd(
                title = "Extracted Key-Value Fields (${sd.otherFields.size})",
                onAdd = {
                    onUpdateRecord {
                        it.copy(structuredData = it.structuredData.copy(otherFields = it.structuredData.otherFields + KeyValueEntry()))
                    }
                },
            )
            sd.otherFields.forEachIndexed { idx, kv ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = kv.key,
                        onValueChange = { v ->
                            onUpdateRecord { r ->
                                val list = r.structuredData.otherFields.toMutableList()
                                list[idx] = list[idx].copy(key = v)
                                r.copy(structuredData = r.structuredData.copy(otherFields = list))
                            }
                        },
                        label = { Text("Field") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = kv.value,
                        onValueChange = { v ->
                            onUpdateRecord { r ->
                                val list = r.structuredData.otherFields.toMutableList()
                                list[idx] = list[idx].copy(value = v)
                                r.copy(structuredData = r.structuredData.copy(otherFields = list))
                            }
                        },
                        label = { Text("Value") },
                        singleLine = true,
                        modifier = Modifier.weight(1.4f),
                    )
                    IconButton(
                        onClick = {
                            onUpdateRecord { r ->
                                val list = r.structuredData.otherFields.toMutableList().apply { removeAt(idx) }
                                r.copy(structuredData = r.structuredData.copy(otherFields = list))
                            }
                        },
                    ) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Remove", tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeaderWithAdd(
    title: String,
    onAdd: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        TextButton(onClick = onAdd) {
            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("Add Row")
        }
    }
}
