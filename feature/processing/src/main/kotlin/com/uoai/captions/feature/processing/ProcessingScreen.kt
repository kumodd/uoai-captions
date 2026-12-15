package com.uoai.captions.feature.processing

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.uoai.captions.core.designsystem.ErrorRecoveryCard
import com.uoai.captions.core.designsystem.FormatUtils
import com.uoai.captions.core.designsystem.StudioCard
import com.uoai.captions.core.designsystem.StudioColors
import com.uoai.captions.core.model.AppError
import com.uoai.captions.core.model.JobStage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProcessingScreen(
    onProcessingComplete: (String) -> Unit,
    onCancelledBack: () -> Unit,
    onKeepRunningInBackground: () -> Unit = onCancelledBack,
    onServiceStateChanged: (running: Boolean, title: String, detail: String) -> Unit,
    viewModel: ProcessingViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    var showLeaveDialog by remember { mutableStateOf(false) }

    val registerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        viewModel.onRegistrationResult(result.resultCode, result.data, onServiceStateChanged)
    }

    LaunchedEffect(Unit) {
        viewModel.startIfNeeded(onServiceStateChanged)
    }

    LaunchedEffect(state.shouldNavigateToEditor) {
        if (state.shouldNavigateToEditor) {
            viewModel.markNavigationHandled()
            onProcessingComplete(state.projectId)
        }
    }

    LaunchedEffect(state.shouldNavigateBackToPreflight) {
        if (state.shouldNavigateBackToPreflight) {
            viewModel.markNavigationHandled()
            onCancelledBack()
        }
    }

    val progress = state.progress
    val currentStage = progress?.stage ?: JobStage.PREFLIGHT_CHECKING

    BackHandler(enabled = currentStage.isActiveProcessing) {
        showLeaveDialog = true
    }

    if (showLeaveDialog) {
        AlertDialog(
            onDismissRequest = { showLeaveDialog = false },
            containerColor = StudioColors.Surface,
            title = { Text("Captioning in Progress", color = StudioColors.TextPrimary) },
            text = {
                Text(
                    "Your video is currently being processed locally. Keep it running in the background or cancel the job?",
                    style = MaterialTheme.typography.bodyMedium,
                    color = StudioColors.TextSecondary,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showLeaveDialog = false
                        onKeepRunningInBackground()
                    },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Text("Run in Background")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showLeaveDialog = false
                        viewModel.cancelProcessing()
                    },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Text("Cancel Job", color = StudioColors.Coral)
                }
            },
        )
    }

    Scaffold(
        containerColor = StudioColors.Background,
        topBar = {
            TopAppBar(
                title = { Text("Generating Captions") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = StudioColors.Background,
                    titleContentColor = StudioColors.TextPrimary,
                ),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            StudioCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = progress?.stageTitle ?: "Starting Pipeline",
                            style = MaterialTheme.typography.titleLarge,
                            color = StudioColors.TextPrimary,
                        )
                        if (state.fileName.isNotBlank()) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = state.fileName,
                                style = MaterialTheme.typography.bodyMedium,
                                color = StudioColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Text(
                        text = FormatUtils.formatDuration(progress?.elapsedMs ?: 0L),
                        style = MaterialTheme.typography.titleMedium,
                        color = StudioColors.Accent,
                        modifier = Modifier.semantics { contentDescription = "Elapsed time" },
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                if (currentStage.isActiveProcessing) {
                    val frac = progress?.fraction
                    if (frac != null) {
                        LinearProgressIndicator(
                            progress = { frac.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp),
                            color = StudioColors.Accent,
                            trackColor = StudioColors.SurfaceElevated,
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp),
                            color = StudioColors.Accent,
                            trackColor = StudioColors.SurfaceElevated,
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                }

                Text(
                    text = progress?.detail?.ifBlank { "Processing locally via Universal Offline AI Provider..." }
                        ?: "Preparing audio and provider session...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = StudioColors.TextSecondary,
                )

                if (currentStage.isActiveProcessing) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = StudioColors.Emerald,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Safe to lock screen or switch apps — local progress is checkpointed.",
                            style = MaterialTheme.typography.labelMedium,
                            color = StudioColors.TextSecondary,
                        )
                    }
                }
            }

            StudioCard {
                Text(
                    text = "Pipeline Stages",
                    style = MaterialTheme.typography.titleMedium,
                    color = StudioColors.TextPrimary,
                )
                Spacer(modifier = Modifier.height(12.dp))
                val stages = listOf(
                    JobStage.EXTRACTING_AUDIO to "1. Extracting Audio (Local 16 kHz Mono WAV)",
                    JobStage.CHUNKING_AND_TRANSCRIBING to "2. Transcribing Speech (Sequential UOAI ASR)",
                    JobStage.REFINING_WITH_LLM to "3. Refining Transcript with Gemma 4",
                    JobStage.TRANSLATING_CAPTIONS to "4. Translating Captions (Optional Gemma 4)",
                    JobStage.ALIGNING_AND_SEGMENTING to "5. Building & Synchronizing Captions",
                )
                val displayStage = if (currentStage == JobStage.FAILED_RECOVERABLE) {
                    progress?.lastActiveStage ?: currentStage
                } else {
                    currentStage
                }
                val activeOrdinal = stageOrder(displayStage)
                stages.forEach { (stage, label) ->
                    val ord = stageOrder(stage)
                    val isDone = activeOrdinal > ord
                    val isCurrent = activeOrdinal == ord && currentStage.isActiveProcessing
                    val isFailed = activeOrdinal == ord && currentStage == JobStage.FAILED_RECOVERABLE
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        when {
                            isDone -> Icon(
                                imageVector = Icons.Outlined.CheckCircle,
                                contentDescription = "Completed",
                                tint = StudioColors.Emerald,
                                modifier = Modifier.size(22.dp),
                            )
                            isCurrent -> CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.5.dp,
                                color = StudioColors.Accent,
                            )
                            isFailed -> Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "Failed",
                                tint = StudioColors.Coral,
                                modifier = Modifier.size(22.dp),
                            )
                            else -> Icon(
                                imageVector = Icons.Outlined.RadioButtonUnchecked,
                                contentDescription = "Pending",
                                tint = StudioColors.TextSecondary.copy(alpha = 0.65f),
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyLarge,
                            color = when {
                                isDone -> StudioColors.Emerald
                                isCurrent -> StudioColors.TextPrimary
                                isFailed -> StudioColors.Coral
                                else -> StudioColors.TextSecondary
                            },
                        )
                    }
                }
            }

            // Single consolidated recovery card (zero duplicate retry buttons)
            progress?.error?.let { err ->
                if (!err.isUserCancellation) {
                    val isExternalGate = err is AppError.ExternalAudioConsentRequired
                    val needsProviderOpen = err is AppError.ProviderStopped ||
                        err is AppError.ModelNotInstalled ||
                        err is AppError.ModelNotLoaded ||
                        err is AppError.PermissionDenied ||
                        isExternalGate

                    ErrorRecoveryCard(
                        error = err,
                        onPrimaryAction = {
                            when {
                                err is AppError.RegistrationRequired -> {
                                    viewModel.buildRegistrationIntent().onSuccess { registerLauncher.launch(it) }
                                }
                                err is AppError.InsufficientStorage -> {
                                    viewModel.clearCacheAndRetry(onServiceStateChanged)
                                }
                                needsProviderOpen -> {
                                    viewModel.buildOpenProviderIntent()?.let { intent ->
                                        runCatching { context.startActivity(intent) }
                                    }
                                }
                                else -> viewModel.retry(onServiceStateChanged)
                            }
                        },
                        secondaryActionLabel = when {
                            isExternalGate -> "Continue Externally"
                            needsProviderOpen -> "Retry"
                            else -> "Back"
                        },
                        onSecondaryAction = {
                            when {
                                isExternalGate -> viewModel.confirmExternalAudioAndContinue(onServiceStateChanged)
                                needsProviderOpen -> viewModel.retry(onServiceStateChanged)
                                else -> onCancelledBack()
                            }
                        },
                    )

                    if (needsProviderOpen) {
                        OutlinedButton(
                            onClick = onCancelledBack,
                            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp),
                        ) {
                            Text("Back to Preflight")
                        }
                    }
                }
            }

            if (currentStage.isActiveProcessing) {
                OutlinedButton(
                    onClick = { viewModel.cancelProcessing() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp),
                ) {
                    Icon(Icons.Outlined.Close, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Cancel Processing")
                }
            }
        }
    }
}

private fun stageOrder(stage: JobStage): Int = when (stage) {
    JobStage.IDLE, JobStage.PREFLIGHT_CHECKING, JobStage.AWAITING_EXTERNAL_AUDIO_CONSENT -> 0
    JobStage.EXTRACTING_AUDIO -> 1
    JobStage.CHUNKING_AND_TRANSCRIBING -> 2
    JobStage.REFINING_WITH_LLM -> 3
    JobStage.TRANSLATING_CAPTIONS -> 4
    JobStage.ALIGNING_AND_SEGMENTING -> 5
    JobStage.READY_FOR_EDITING, JobStage.EXPORTING_VIDEO, JobStage.EXPORT_COMPLETED -> 6
    else -> 0
}
