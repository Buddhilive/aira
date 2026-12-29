package com.buddhilive.aira.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.MedicalInformation
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import com.buddhilive.aira.model.AmbientNote
import com.buddhilive.aira.model.MedicalRecord
import com.buddhilive.aira.model.Patient
import com.buddhilive.aira.model.RecordCategory
import com.buddhilive.aira.model.RecordStatus
import com.buddhilive.aira.state.PatientScreenPhase
import com.buddhilive.aira.state.PatientStateHolder

@Composable
fun PatientsScreen(
    patients: PatientStateHolder,
    isModelReady: Boolean,
    onOpenSettings: () -> Unit,
    onOpenAmbientNote: (AmbientNote) -> Unit,
    onStartChatWithPatient: (Patient) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.fillMaxSize()) {
        when (patients.phase) {
            PatientScreenPhase.LIST -> PatientsDirectoryView(
                patients = patients,
            )
            PatientScreenPhase.PATIENT_FORM -> PatientDemographicsForm(
                initial = patients.editingPatient,
                onSave = patients::savePatient,
                onCancel = patients::cancelPatientForm,
            )
            PatientScreenPhase.PROFILE -> {
                val patient = patients.selectedPatient
                if (patient != null) {
                    PatientProfileView(
                        patient = patient,
                        records = patients.patientRecords,
                        linkedAmbientNotes = patients.linkedAmbientNotes,
                        selectedCategoryTab = patients.selectedCategoryTab,
                        onBack = patients::backToList,
                        onEditPatient = { patients.openEditPatientForm(patient) },
                        onDeletePatient = { patients.deletePatient(patient.id) },
                        onAddRecord = patients::openAddRecordScreen,
                        onSelectCategoryTab = patients::selectCategoryTab,
                        onOpenRecord = patients::openRecordReview,
                        onOpenAmbientNote = onOpenAmbientNote,
                        onUnlinkAmbientNote = patients::unlinkAmbientNote,
                        onStartChatWithPatient = { onStartChatWithPatient(patient) },
                    )
                } else {
                    PatientsDirectoryView(patients = patients)
                }
            }
            PatientScreenPhase.ADD_RECORD -> AddRecordUploadView(
                patientName = patients.selectedPatient?.fullName.orEmpty(),
                pendingPaths = patients.pendingUploadPaths,
                uploadErrors = patients.uploadErrors,
                isExtracting = patients.isExtracting,
                extractionProgressText = patients.extractionProgressText,
                extractionError = patients.extractionError,
                isModelReady = isModelReady,
                onBack = patients::backToProfile,
                onPickFiles = patients::pickScanFiles,
                onRemovePath = patients::removePendingUploadPath,
                onDismissErrors = patients::dismissUploadErrors,
                onExtract = patients::importAndExtractPendingScans,
                onCancelExtraction = patients::cancelExtraction,
                onManualEntry = patients::startManualRecord,
                onOpenSettings = onOpenSettings,
            )
            PatientScreenPhase.REVIEW_RECORD -> {
                val record = patients.activeRecord
                if (record != null) {
                    RecordReviewSplitPane(
                        patientName = patients.selectedPatient?.fullName.orEmpty(),
                        record = record,
                        isExtracting = patients.isExtracting,
                        extractionProgressText = patients.extractionProgressText,
                        extractionError = patients.extractionError,
                        isModelReady = isModelReady,
                        onBack = patients::backToProfile,
                        onUpdateRecord = patients::updateActiveRecord,
                        onSaveDraft = patients::saveActiveRecordAsDraft,
                        onApprove = patients::approveActiveRecord,
                        onSaveApprovedEdits = patients::saveEditedApprovedRecord,
                        onReextract = patients::reextractActiveRecord,
                        onCancelExtraction = patients::cancelExtraction,
                        onDelete = { patients.deleteRecord(record.id) },
                    )
                } else {
                    patients.backToProfile()
                }
            }
        }

        val toast = patients.toastMessage
        if (!toast.isNullOrBlank()) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 20.dp),
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.inverseSurface,
                tonalElevation = 4.dp,
            ) {
                Text(
                    text = toast,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.inverseOnSurface,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                )
            }
        }
    }
}

@Composable
private fun PatientsDirectoryView(
    patients: PatientStateHolder,
) {
    val page = patients.patientsPage

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Header row with title, search, and top-right "New" button
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Patients",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = "${page.totalCount} patient${if (page.totalCount == 1) "" else "s"} in local directory",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Button(
                onClick = patients::openNewPatientForm,
                shape = RoundedCornerShape(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("New", fontWeight = FontWeight.SemiBold)
            }
        }

        OutlinedTextField(
            value = patients.searchQuery,
            onValueChange = patients::updateSearch,
            placeholder = { Text("Search patients by name, MRN, or contact…") },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            trailingIcon = {
                if (patients.searchQuery.isNotEmpty()) {
                    IconButton(onClick = { patients.updateSearch("") }) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Clear search",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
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
                    Icon(
                        imageVector = Icons.Outlined.MedicalInformation,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.size(48.dp),
                    )
                    Text(
                        text = if (patients.searchQuery.isBlank()) {
                            "No patients yet"
                        } else {
                            "No patients match \"${patients.searchQuery}\""
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Click \"New\" to add a patient profile and start extracting medical records.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (patients.searchQuery.isBlank()) {
                        Button(onClick = patients::openNewPatientForm) {
                            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Add First Patient")
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 8.dp),
            ) {
                items(page.items, key = { it.id }) { patient ->
                    PatientDirectoryRow(
                        patient = patient,
                        onClick = { patients.openPatientProfile(patient.id) },
                    )
                }
            }
        }

        // Pagination footer
        if (page.totalCount > 0) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Page ${page.page + 1} of ${page.totalPages} (${page.totalCount} total)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { patients.setPageIndex(page.page - 1) },
                        enabled = page.page > 0,
                    ) {
                        Text("Previous")
                    }
                    OutlinedButton(
                        onClick = { patients.setPageIndex(page.page + 1) },
                        enabled = page.page + 1 < page.totalPages,
                    ) {
                        Text("Next")
                    }
                }
            }
        }
    }
}

@Composable
private fun PatientDirectoryRow(
    patient: Patient,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Person,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(22.dp),
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = patient.fullName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (patient.mrn.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                        ) {
                            Text(
                                text = "MRN: ${patient.mrn}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    if (patient.bloodGroup.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Text(
                                text = patient.bloodGroup,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }

                val meta = buildList {
                    if (patient.dobOrAge.isNotBlank()) add("DOB/Age: ${patient.dobOrAge}")
                    if (patient.sexGender.isNotBlank()) add(patient.sexGender)
                    if (patient.contact.isNotBlank()) add(patient.contact)
                }.joinToString(" · ")
                if (meta.isNotBlank()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (patient.allergies.isNotBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "Allergies: ${patient.allergies}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PatientDemographicsForm(
    initial: Patient?,
    onSave: (
        fullName: String,
        dobOrAge: String,
        sexGender: String,
        mrn: String,
        bloodGroup: String,
        allergies: String,
        chronicConditions: String,
        contact: String,
        notes: String,
    ) -> Unit,
    onCancel: () -> Unit,
) {
    var fullName by remember(initial?.id) { mutableStateOf(initial?.fullName.orEmpty()) }
    var dobOrAge by remember(initial?.id) { mutableStateOf(initial?.dobOrAge.orEmpty()) }
    var sexGender by remember(initial?.id) { mutableStateOf(initial?.sexGender.orEmpty()) }
    var mrn by remember(initial?.id) { mutableStateOf(initial?.mrn.orEmpty()) }
    var bloodGroup by remember(initial?.id) { mutableStateOf(initial?.bloodGroup.orEmpty()) }
    var allergies by remember(initial?.id) { mutableStateOf(initial?.allergies.orEmpty()) }
    var chronicConditions by remember(initial?.id) { mutableStateOf(initial?.chronicConditions.orEmpty()) }
    var contact by remember(initial?.id) { mutableStateOf(initial?.contact.orEmpty()) }
    var notes by remember(initial?.id) { mutableStateOf(initial?.notes.orEmpty()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 28.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 760.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(onClick = onCancel) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                }
                Text(
                    text = if (initial == null) "New Patient" else "Edit Patient Demographics",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
            }

            OutlinedTextField(
                value = fullName,
                onValueChange = { fullName = it },
                label = { Text("Full Name *") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = dobOrAge,
                    onValueChange = { dobOrAge = it },
                    label = { Text("DOB or Age") },
                    placeholder = { Text("e.g. 1985-04-12 or 41y") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = sexGender,
                    onValueChange = { sexGender = it },
                    label = { Text("Sex / Gender") },
                    placeholder = { Text("e.g. Female, Male") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = mrn,
                    onValueChange = { mrn = it },
                    label = { Text("Patient ID / MRN") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = bloodGroup,
                    onValueChange = { bloodGroup = it },
                    label = { Text("Blood Group") },
                    placeholder = { Text("e.g. O+, A-") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }

            OutlinedTextField(
                value = allergies,
                onValueChange = { allergies = it },
                label = { Text("Allergies") },
                placeholder = { Text("e.g. Penicillin, Sulfa drugs, NKDA") },
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = chronicConditions,
                onValueChange = { chronicConditions = it },
                label = { Text("Chronic Conditions") },
                placeholder = { Text("e.g. Type 2 Diabetes, Hypertension") },
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = contact,
                onValueChange = { contact = it },
                label = { Text("Contact (Phone / Email / Emergency)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text("General Notes") },
                minLines = 3,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(onClick = onCancel) {
                    Text("Cancel")
                }
                Spacer(modifier = Modifier.width(10.dp))
                Button(
                    onClick = {
                        onSave(
                            fullName,
                            dobOrAge,
                            sexGender,
                            mrn,
                            bloodGroup,
                            allergies,
                            chronicConditions,
                            contact,
                            notes,
                        )
                    },
                    enabled = fullName.isNotBlank(),
                ) {
                    Text(if (initial == null) "Create Patient" else "Save Changes")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PatientProfileView(
    patient: Patient,
    records: List<MedicalRecord>,
    linkedAmbientNotes: List<AmbientNote>,
    selectedCategoryTab: RecordCategory?,
    onBack: () -> Unit,
    onEditPatient: () -> Unit,
    onDeletePatient: () -> Unit,
    onAddRecord: () -> Unit,
    onSelectCategoryTab: (RecordCategory?) -> Unit,
    onOpenRecord: (MedicalRecord) -> Unit,
    onOpenAmbientNote: (AmbientNote) -> Unit,
    onUnlinkAmbientNote: (String) -> Unit,
    onStartChatWithPatient: () -> Unit,
) {
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val filteredRecords = if (selectedCategoryTab == null) {
        records
    } else {
        records.filter { it.category == selectedCategoryTab }
    }
    val showAmbientInTab = selectedCategoryTab == null || selectedCategoryTab == RecordCategory.CLINICAL_NOTE
    val visibleAmbientNotes = if (showAmbientInTab) linkedAmbientNotes else emptyList()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Top action bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back to Patients")
                }
                Column {
                    Text(
                        text = patient.fullName,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    val subtitle = buildList {
                        if (patient.mrn.isNotBlank()) add("MRN: ${patient.mrn}")
                        if (patient.dobOrAge.isNotBlank()) add(patient.dobOrAge)
                        if (patient.sexGender.isNotBlank()) add(patient.sexGender)
                    }.joinToString(" · ")
                    if (subtitle.isNotBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(onClick = onStartChatWithPatient) {
                    Icon(Icons.AutoMirrored.Outlined.Chat, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Ask in Chat")
                }
                OutlinedButton(onClick = onEditPatient) {
                    Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Edit")
                }
                IconButton(onClick = { showDeleteConfirm = true }) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = "Delete Patient",
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
                Button(
                    onClick = onAddRecord,
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Add", fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // Top demographics & alerts summary card
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp,
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (patient.bloodGroup.isNotBlank()) {
                        ProfileInfoBadge(
                            label = "Blood Group: ${patient.bloodGroup}",
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                    if (patient.allergies.isNotBlank()) {
                        ProfileInfoBadge(
                            label = "Allergies: ${patient.allergies}",
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                    if (patient.chronicConditions.isNotBlank()) {
                        ProfileInfoBadge(
                            label = "Conditions: ${patient.chronicConditions}",
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                    if (patient.contact.isNotBlank()) {
                        ProfileInfoBadge(
                            label = "Contact: ${patient.contact}",
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (patient.notes.isNotBlank()) {
                    Text(
                        text = patient.notes,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (patient.bloodGroup.isBlank() && patient.allergies.isBlank() &&
                    patient.chronicConditions.isBlank() && patient.contact.isBlank() && patient.notes.isBlank()
                ) {
                    Text(
                        text = "No additional clinical demographics recorded yet. Click Edit to add allergies, conditions, or blood group.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // Category filter tabs
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = selectedCategoryTab == null,
                onClick = { onSelectCategoryTab(null) },
                label = { Text("All (${records.size + linkedAmbientNotes.size})") },
            )
            RecordCategory.entries.forEach { cat ->
                val count = records.count { it.category == cat } +
                    if (cat == RecordCategory.CLINICAL_NOTE) linkedAmbientNotes.size else 0
                FilterChip(
                    selected = selectedCategoryTab == cat,
                    onClick = { onSelectCategoryTab(cat) },
                    label = { Text("${cat.tabLabel} ($count)") },
                )
            }
        }

        // Records + linked Ambient notes list
        if (filteredRecords.isEmpty() && visibleAmbientNotes.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Description,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.size(44.dp),
                    )
                    Text(
                        text = "No medical records in this category yet",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Click \"Add\" to upload a lab report, prescription, bill, or imaging scan.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 16.dp),
            ) {
                items(filteredRecords, key = { it.id }) { rec ->
                    MedicalRecordCard(
                        record = rec,
                        onClick = { onOpenRecord(rec) },
                    )
                }
                if (visibleAmbientNotes.isNotEmpty()) {
                    items(visibleAmbientNotes, key = { "ambient-${it.id}" }) { note ->
                        LinkedAmbientNoteCard(
                            note = note,
                            onOpen = { onOpenAmbientNote(note) },
                            onUnlink = { onUnlinkAmbientNote(note.id) },
                        )
                    }
                }
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete ${patient.fullName}?") },
            text = {
                Text(
                    "This permanently deletes the patient profile, all medical records, and stored scan files. " +
                        "Linked Ambient Notes and Chat conversations will be preserved and unlinked.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        onDeletePatient()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("Delete Patient")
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
private fun ProfileInfoBadge(
    label: String,
    containerColor: androidx.compose.ui.graphics.Color,
    contentColor: androidx.compose.ui.graphics.Color,
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = containerColor,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}

@Composable
private fun MedicalRecordCard(
    record: MedicalRecord,
    onClick: () -> Unit,
) {
    val isPending = record.status == RecordStatus.PENDING_REVIEW
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .border(
                1.dp,
                if (isPending) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.6f)
                else MaterialTheme.colorScheme.outlineVariant,
                RoundedCornerShape(12.dp),
            )
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Text(
                            text = record.category.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                    if (isPending) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                        ) {
                            Text(
                                text = "Pending Review",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                    Text(
                        text = record.title.ifBlank { record.category.label },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (record.recordDate.isNotBlank()) {
                    Text(
                        text = record.recordDate,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (record.facilityOrProvider.isNotBlank()) {
                Text(
                    text = record.facilityOrProvider,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (record.summary.isNotBlank()) {
                Text(
                    text = record.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            val pageCount = record.allPreviewImagePaths.size
            if (pageCount > 0) {
                Text(
                    text = "$pageCount scan page${if (pageCount == 1) "" else "s"} attached",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun LinkedAmbientNoteCard(
    note: AmbientNote,
    onOpen: () -> Unit,
    onUnlink: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
            .clickable(onClick = onOpen),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.GraphicEq,
                                contentDescription = null,
                                modifier = Modifier.size(13.dp),
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                            Text(
                                text = "Ambient · ${note.templateName}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                    }
                    Text(
                        text = note.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (note.patientInfo.encounterDate.isNotBlank()) {
                    Text(
                        text = "Encounter Date: ${note.patientInfo.encounterDate}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            IconButton(onClick = onUnlink) {
                Icon(
                    imageVector = Icons.Outlined.LinkOff,
                    contentDescription = "Unlink Ambient Note",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun AddRecordUploadView(
    patientName: String,
    pendingPaths: List<String>,
    uploadErrors: List<String>,
    isExtracting: Boolean,
    extractionProgressText: String?,
    extractionError: String?,
    isModelReady: Boolean,
    onBack: () -> Unit,
    onPickFiles: () -> Unit,
    onRemovePath: (String) -> Unit,
    onDismissErrors: () -> Unit,
    onExtract: () -> Unit,
    onCancelExtraction: () -> Unit,
    onManualEntry: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 28.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 760.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(onClick = onBack, enabled = !isExtracting) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                }
                Column {
                    Text(
                        text = "Add Medical Record",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    if (patientName.isNotBlank()) {
                        Text(
                            text = "Patient: $patientName",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (!isModelReady) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "MedGemma 2 is not downloaded yet. You can still upload scans or enter records manually.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onOpenSettings) {
                            Text("Settings")
                        }
                    }
                }
            }

            // Upload drop/select card
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
                    .clickable(enabled = !isExtracting, onClick = onPickFiles),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp, horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.UploadFile,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(40.dp),
                    )
                    Text(
                        text = "Upload Medical Scan Images or PDFs",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Supports PNG, JPEG, WebP, and multi-page PDFs (Lab reports, Prescriptions, Pharmacy bills, Imaging)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    OutlinedButton(onClick = onPickFiles, enabled = !isExtracting) {
                        Text("Choose Files")
                    }
                }
            }

            if (uploadErrors.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                        Column(modifier = Modifier.weight(1f)) {
                            uploadErrors.forEach { err ->
                                Text(err, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onErrorContainer)
                            }
                        }
                        IconButton(onClick = onDismissErrors, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Outlined.Close, contentDescription = "Dismiss", modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            if (pendingPaths.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Selected Files (${pendingPaths.size})",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    pendingPaths.forEach { path ->
                        val fileName = path.substringAfterLast('\\').substringAfterLast('/')
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp)),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = fileName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = { onRemovePath(path) },
                                    enabled = !isExtracting,
                                    modifier = Modifier.size(28.dp),
                                ) {
                                    Icon(Icons.Outlined.Close, contentDescription = "Remove", modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }

            if (isExtracting) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.5.dp)
                        Text(
                            text = extractionProgressText ?: "Extracting with MedGemma 2…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onCancelExtraction) {
                            Text("Cancel")
                        }
                    }
                }
            }

            if (!extractionError.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = extractionError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onManualEntry,
                    enabled = !isExtracting,
                ) {
                    Text("Enter Manually Without Scan")
                }

                Button(
                    onClick = onExtract,
                    enabled = !isExtracting && pendingPaths.isNotEmpty(),
                ) {
                    Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        if (isModelReady) "Extract with MedGemma 2" else "Import Scan as Draft",
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}
