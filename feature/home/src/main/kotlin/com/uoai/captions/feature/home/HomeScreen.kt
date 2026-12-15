package com.uoai.captions.feature.home

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.uoai.captions.core.designsystem.AsyncThumbnailImage
import com.uoai.captions.core.designsystem.ErrorRecoveryCard
import com.uoai.captions.core.designsystem.FormatUtils
import com.uoai.captions.core.designsystem.StatusPill
import com.uoai.captions.core.designsystem.StudioCard
import com.uoai.captions.core.designsystem.StudioColors
import com.uoai.captions.core.model.CaptionProject
import com.uoai.captions.core.model.JobStage
import com.uoai.captions.core.model.ProviderPreflightSnapshot
import com.uoai.captions.core.model.ProviderReadinessStatus
import java.io.File

data class ActiveBackgroundJobBanner(
    val projectId: String,
    val title: String,
    val detail: String,
    val isExport: Boolean,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onVideoPicked: (String) -> Unit,
    onOpenProject: (CaptionProject) -> Unit,
    onOpenDiagnostics: () -> Unit,
    activeBackgroundJob: ActiveBackgroundJobBanner? = null,
    onResumeBackgroundJob: (ActiveBackgroundJobBanner) -> Unit = {},
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var pendingDeleteProject by remember { mutableStateOf<CaptionProject?>(null) }

    // Refresh live UOAI status whenever returning from com.uoai.provider
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshProviderStatus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val registerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        viewModel.onRegistrationResult(result.resultCode, result.data)
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            onVideoPicked(uri.toString())
        }
    }

    val safDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            onVideoPicked(uri.toString())
        }
    }

    pendingDeleteProject?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteProject = null },
            containerColor = StudioColors.Surface,
            title = { Text("Delete Project?", color = StudioColors.TextPrimary) },
            text = {
                Text(
                    "Remove \"${target.fileName}\" and all saved captions and edits from this app? Your original video file will not be affected.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = StudioColors.TextSecondary,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteProject(target.projectId)
                        pendingDeleteProject = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = StudioColors.Coral,
                        contentColor = Color(0xFF1F0607),
                    ),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingDeleteProject = null },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Text("Cancel")
                }
            },
        )
    }

    val preflight = state.preflight
    val providerInstalled = preflight?.providerInstalled == true

    Scaffold(
        containerColor = StudioColors.Background,
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Outlined.ClosedCaption,
                            contentDescription = null,
                            tint = StudioColors.Accent,
                            modifier = Modifier.size(26.dp),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("UOAI Captions")
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.refreshProviderStatus() },
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .semantics { contentDescription = "Refresh UOAI status" },
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Refresh")
                    }
                    IconButton(
                        onClick = onOpenDiagnostics,
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .semantics { contentDescription = "UOAI Diagnostics and Settings" },
                    ) {
                        Icon(Icons.Outlined.Settings, contentDescription = "Diagnostics and Settings")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = StudioColors.Background,
                    titleContentColor = StudioColors.TextPrimary,
                    actionIconContentColor = StudioColors.TextPrimary,
                ),
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (activeBackgroundJob != null) {
                item {
                    StudioCard(
                        modifier = Modifier.clickable { onResumeBackgroundJob(activeBackgroundJob) },
                        containerColor = StudioColors.AccentContainer,
                        borderColor = StudioColors.Accent.copy(alpha = 0.7f),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.Sync, contentDescription = null, tint = StudioColors.Accent)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = activeBackgroundJob.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = StudioColors.OnAccentContainer,
                                )
                                Text(
                                    text = "${activeBackgroundJob.detail} · Tap to view progress",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = StudioColors.OnAccentContainer.copy(alpha = 0.85f),
                                )
                            }
                        }
                    }
                }
            }

            item {
                UoaiStatusCard(
                    isChecking = state.isCheckingProvider,
                    preflight = preflight,
                    onConnectClick = {
                        viewModel.buildRegistrationIntent().onSuccess { intent ->
                            registerLauncher.launch(intent)
                        }
                    },
                    onOpenProviderClick = {
                        viewModel.buildOpenProviderIntent()?.let { intent ->
                            runCatching { context.startActivity(intent) }
                        }
                    },
                    onRetryClick = { viewModel.refreshProviderStatus() },
                    onDiagnosticsClick = onOpenDiagnostics,
                )
            }

            state.registrationError?.let { regErr ->
                item {
                    ErrorRecoveryCard(
                        error = regErr,
                        onPrimaryAction = {
                            viewModel.buildRegistrationIntent().onSuccess { intent ->
                                registerLauncher.launch(intent)
                            }
                        },
                        secondaryActionLabel = "Open UOAI",
                        onSecondaryAction = {
                            viewModel.buildOpenProviderIntent()?.let { intent ->
                                runCatching { context.startActivity(intent) }
                            }
                        },
                    )
                }
            }

            item {
                StudioCard {
                    Text(
                        text = "Caption a Video Locally",
                        style = MaterialTheme.typography.titleLarge,
                        color = StudioColors.TextPrimary,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Transcribe speech, refine names & terminology with Gemma 4, highlight keywords, and export styled MP4 or SRT/VTT.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = StudioColors.TextSecondary,
                    )
                    Spacer(modifier = Modifier.height(16.dp))

                    Button(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly),
                            )
                        },
                        enabled = providerInstalled,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 52.dp),
                    ) {
                        Icon(Icons.Outlined.VideoLibrary, contentDescription = null)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("Select Video", maxLines = 1)
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedButton(
                        onClick = { safDocumentLauncher.launch(arrayOf("video/*")) },
                        enabled = providerInstalled,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp),
                    ) {
                        Icon(Icons.Outlined.FolderOpen, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Browse Video Files", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Supports MP4, MOV, MKV, WebM (H.264 / H.265)",
                        style = MaterialTheme.typography.labelMedium,
                        color = StudioColors.TextSecondary,
                    )

                    Spacer(modifier = Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = StudioColors.Emerald,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Zero bundled models · Loopback-only 127.0.0.1:8765 · Zero telemetry",
                            style = MaterialTheme.typography.labelMedium,
                            color = StudioColors.TextSecondary,
                        )
                    }
                }
            }

            if (state.recentProjects.isEmpty()) {
                item {
                    StudioCard {
                        Text("How It Works", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "1. Pick a video from Gallery or Files\n" +
                                "2. Transcribe locally & refine with Gemma 4\n" +
                                "3. Pick templates, highlight key words & export MP4 / SRT",
                            style = MaterialTheme.typography.bodyMedium,
                            color = StudioColors.TextSecondary,
                        )
                    }
                }
            } else {
                item {
                    Text(
                        text = "Recent Projects",
                        style = MaterialTheme.typography.titleMedium,
                        color = StudioColors.TextPrimary,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                items(state.recentProjects, key = { it.projectId }) { project ->
                    RecentProjectCard(
                        project = project,
                        onClick = { onOpenProject(project) },
                        onDelete = { pendingDeleteProject = project },
                    )
                }
            }
        }
    }
}

@Composable
private fun UoaiStatusCard(
    isChecking: Boolean,
    preflight: ProviderPreflightSnapshot?,
    onConnectClick: () -> Unit,
    onOpenProviderClick: () -> Unit,
    onRetryClick: () -> Unit,
    onDiagnosticsClick: () -> Unit,
) {
    val status = preflight?.readinessStatus
    val (label, dot, bg, fg) = when (status) {
        ProviderReadinessStatus.LOCAL_AI_READY ->
            Quad("Local AI Ready", StudioColors.Emerald, StudioColors.EmeraldContainer, StudioColors.OnEmeraldContainer)
        ProviderReadinessStatus.EXTERNAL_AUDIO_PROVIDER_ACTIVE ->
            Quad("External Audio Provider Active", StudioColors.Amber, StudioColors.AmberContainer, StudioColors.OnAmberContainer)
        ProviderReadinessStatus.REGISTRATION_REQUIRED ->
            Quad("Registration Required", StudioColors.Accent, StudioColors.AccentContainer, StudioColors.OnAccentContainer)
        ProviderReadinessStatus.PROVIDER_STOPPED ->
            Quad("Provider Stopped", StudioColors.Amber, StudioColors.AmberContainer, StudioColors.OnAmberContainer)
        ProviderReadinessStatus.MODEL_NOT_INSTALLED ->
            Quad("Model Not Installed", StudioColors.Amber, StudioColors.AmberContainer, StudioColors.OnAmberContainer)
        ProviderReadinessStatus.MODEL_NOT_LOADED ->
            Quad("Model Not Loaded", StudioColors.Amber, StudioColors.AmberContainer, StudioColors.OnAmberContainer)
        ProviderReadinessStatus.LOCAL_AUDIO_NOT_READY ->
            Quad("Local Audio Not Ready", StudioColors.Amber, StudioColors.AmberContainer, StudioColors.OnAmberContainer)
        ProviderReadinessStatus.PROVIDER_NOT_INSTALLED ->
            Quad("Provider Not Installed", StudioColors.Coral, StudioColors.CoralContainer, StudioColors.OnCoralContainer)
        null ->
            Quad("Checking UOAI...", StudioColors.Accent, StudioColors.SurfaceElevated, StudioColors.TextPrimary)
    }

    StudioCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Universal Offline AI Provider",
                style = MaterialTheme.typography.titleMedium,
                color = StudioColors.TextPrimary,
            )
            if (isChecking) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        StatusPill(label = label, dotColor = dot, containerColor = bg, contentColor = fg)
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = preflight?.statusDetail ?: "Inspecting local provider health, models, and audio engines...",
            style = MaterialTheme.typography.bodyMedium,
            color = StudioColors.TextSecondary,
        )
        Spacer(modifier = Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            when (status) {
                ProviderReadinessStatus.REGISTRATION_REQUIRED -> {
                    Button(
                        onClick = onConnectClick,
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text("Connect Local AI")
                    }
                }
                ProviderReadinessStatus.PROVIDER_STOPPED,
                ProviderReadinessStatus.MODEL_NOT_INSTALLED,
                ProviderReadinessStatus.MODEL_NOT_LOADED,
                ProviderReadinessStatus.LOCAL_AUDIO_NOT_READY,
                ProviderReadinessStatus.EXTERNAL_AUDIO_PROVIDER_ACTIVE -> {
                    Button(
                        onClick = onOpenProviderClick,
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Open UOAI")
                    }
                    OutlinedButton(
                        onClick = onRetryClick,
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text("Retry")
                    }
                }
                ProviderReadinessStatus.PROVIDER_NOT_INSTALLED -> {
                    OutlinedButton(
                        onClick = onRetryClick,
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text("Recheck")
                    }
                }
                ProviderReadinessStatus.LOCAL_AI_READY -> {
                    OutlinedButton(
                        onClick = onDiagnosticsClick,
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text("Provider Diagnostics")
                    }
                }
                null -> Unit
            }
        }
    }
}

@Composable
private fun RecentProjectCard(
    project: CaptionProject,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    val stageBadge = when (project.jobStage) {
        JobStage.READY_FOR_EDITING -> "Ready to Edit"
        JobStage.EXPORT_COMPLETED -> "Exported"
        JobStage.CHUNKING_AND_TRANSCRIBING,
        JobStage.REFINING_WITH_LLM,
        JobStage.TRANSLATING_CAPTIONS,
        JobStage.FAILED_RECOVERABLE -> "Resume Checkpoint"
        else -> "Draft"
    }
    val langTag = project.targetLanguageCode?.let { " · ${it.uppercase()}" }.orEmpty()

    StudioCard(
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(width = 76.dp, height = 56.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(StudioColors.SurfaceElevated),
                contentAlignment = Alignment.Center,
            ) {
                AsyncThumbnailImage(
                    thumbnailPath = project.thumbnailPath,
                    contentDescription = "Video thumbnail",
                ) {
                    Icon(
                        imageVector = Icons.Outlined.VideoLibrary,
                        contentDescription = null,
                        tint = StudioColors.TextSecondary,
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = project.fileName,
                    style = MaterialTheme.typography.titleMedium,
                    color = StudioColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${FormatUtils.formatDuration(project.durationMs)} · ${project.effectiveWidthPx}×${project.effectiveHeightPx} · $stageBadge$langTag",
                    style = MaterialTheme.typography.labelMedium,
                    color = StudioColors.TextSecondary,
                )
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .semantics { contentDescription = "Delete project ${project.fileName}" },
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = "Delete",
                    tint = StudioColors.TextSecondary,
                )
            }
        }
    }
}

private data class Quad(val label: String, val dot: Color, val bg: Color, val fg: Color)
