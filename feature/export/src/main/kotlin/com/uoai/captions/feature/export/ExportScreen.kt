package com.uoai.captions.feature.export

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.uoai.captions.core.designsystem.ErrorRecoveryCard
import com.uoai.captions.core.designsystem.FormatUtils
import com.uoai.captions.core.designsystem.StatusPill
import com.uoai.captions.core.designsystem.StudioCard
import com.uoai.captions.core.designsystem.StudioColors
import com.uoai.captions.core.model.AppError
import com.uoai.captions.core.model.ExportFormat
import com.uoai.captions.core.model.ExportResolutionMode

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ExportScreen(
    onBack: () -> Unit,
    onDoneHome: () -> Unit,
    onKeepRunningInBackground: () -> Unit = onDoneHome,
    onServiceStateChanged: (running: Boolean, title: String, detail: String) -> Unit,
    viewModel: ExportViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val progress = state.progress
    var showLeaveDialog by remember { mutableStateOf(false) }

    val safSrtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/x-subrip"),
    ) { uri ->
        if (uri != null) viewModel.exportSubtitleToSafUri(uri)
    }

    val safVttLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/vtt"),
    ) { uri ->
        if (uri != null) viewModel.exportSubtitleToSafUri(uri)
    }

    LaunchedEffect(state.shareSubtitleUri) {
        val shareUri = state.shareSubtitleUri ?: return@LaunchedEffect
        viewModel.consumeShareSubtitleUri()
        val mime = if (state.selectedFormat == ExportFormat.VTT) "text/vtt" else "application/x-subrip"
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, shareUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { context.startActivity(Intent.createChooser(shareIntent, "Share Subtitles")) }
    }

    BackHandler(enabled = progress.isRunning) {
        showLeaveDialog = true
    }

    if (showLeaveDialog) {
        AlertDialog(
            onDismissRequest = { showLeaveDialog = false },
            containerColor = StudioColors.Surface,
            title = { Text("Export in Progress", color = StudioColors.TextPrimary) },
            text = {
                Text(
                    "Media3 Transformer is burning captions into MP4. Keep exporting in the background or cancel?",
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
                    Text("Keep in Background")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showLeaveDialog = false
                        viewModel.cancelExport()
                    },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Text("Cancel Export", color = StudioColors.Coral)
                }
            },
        )
    }

    // 4K Hardware Encoding Fallback Dialog (BRD §19.1)
    if (progress.error is AppError.Export4kHardwareFailed) {
        AlertDialog(
            onDismissRequest = {},
            containerColor = StudioColors.Surface,
            title = { Text("4K Hardware Encoding Failed") },
            text = {
                Text(
                    "Your device's 4K hardware encoder returned an error. The partial file has been deleted. Would you like to export at 1080p instead?",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.startMp4Export(
                            resolutionMode = ExportResolutionMode.FALLBACK_1080P,
                            onServiceStateChanged = onServiceStateChanged,
                        )
                    },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Text("Export at 1080p")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { viewModel.selectFormat(ExportFormat.BURNED_IN_MP4) },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Text("Cancel")
                }
            },
        )
    }

    Scaffold(
        containerColor = StudioColors.Background,
        topBar = {
            TopAppBar(
                title = { Text("Export Captions") },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            if (progress.isRunning) showLeaveDialog = true else onBack()
                        },
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = StudioColors.Background,
                    titleContentColor = StudioColors.TextPrimary,
                    navigationIconContentColor = StudioColors.TextPrimary,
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
                Text("Export Format", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(10.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = state.selectedFormat == ExportFormat.BURNED_IN_MP4,
                        onClick = { viewModel.selectFormat(ExportFormat.BURNED_IN_MP4) },
                        enabled = !progress.isRunning,
                        leadingIcon = { Icon(Icons.Outlined.Movie, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        label = { Text("Burned-in MP4") },
                    )
                    FilterChip(
                        selected = state.selectedFormat == ExportFormat.SRT,
                        onClick = { viewModel.selectFormat(ExportFormat.SRT) },
                        enabled = !progress.isRunning,
                        leadingIcon = { Icon(Icons.Outlined.Subtitles, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        label = { Text(".SRT") },
                    )
                    FilterChip(
                        selected = state.selectedFormat == ExportFormat.VTT,
                        onClick = { viewModel.selectFormat(ExportFormat.VTT) },
                        enabled = !progress.isRunning,
                        leadingIcon = { Icon(Icons.Outlined.Subtitles, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        label = { Text(".VTT") },
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Output file: ${state.suggestedFileName}",
                    style = MaterialTheme.typography.bodyLarge,
                    color = StudioColors.TextPrimary,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = when (state.selectedFormat) {
                        ExportFormat.BURNED_IN_MP4 ->
                            "Saved non-destructively to Movies/UOAI Captions. Original video is never modified."
                        ExportFormat.SRT ->
                            "UTF-8 SubRip subtitle file (HH:MM:SS,mmm) compatible with VLC, YouTube Studio, Premiere & DaVinci Resolve."
                        ExportFormat.VTT ->
                            "UTF-8 WebVTT subtitle file (WEBVTT / HH:MM:SS.mmm) for web players and editors."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = StudioColors.TextSecondary,
                )

                if (state.selectedFormat == ExportFormat.BURNED_IN_MP4) {
                    if (state.project?.is4kOrHigher == true) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Text("Output Resolution", style = MaterialTheme.typography.labelLarge, color = StudioColors.TextSecondary)
                        Spacer(modifier = Modifier.height(6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = state.selectedResolutionMode == ExportResolutionMode.ORIGINAL,
                                onClick = { viewModel.selectResolutionMode(ExportResolutionMode.ORIGINAL) },
                                enabled = !progress.isRunning,
                                label = { Text("Original (4K)") },
                            )
                            FilterChip(
                                selected = state.selectedResolutionMode == ExportResolutionMode.FALLBACK_1080P,
                                onClick = { viewModel.selectResolutionMode(ExportResolutionMode.FALLBACK_1080P) },
                                enabled = !progress.isRunning,
                                label = { Text("1080p Fast Share") },
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusPill(
                            label = "Free: ${FormatUtils.formatFileSize(state.availableStorageBytes)}",
                            dotColor = if (state.hasSufficientStorage) StudioColors.Emerald else StudioColors.Coral,
                            containerColor = if (state.hasSufficientStorage) StudioColors.EmeraldContainer else StudioColors.CoralContainer,
                            contentColor = if (state.hasSufficientStorage) StudioColors.OnEmeraldContainer else StudioColors.OnCoralContainer,
                        )
                        state.project?.let { p ->
                            StatusPill(
                                label = "${p.effectiveWidthPx}×${p.effectiveHeightPx}",
                                dotColor = StudioColors.Accent,
                                containerColor = StudioColors.SurfaceElevated,
                                contentColor = StudioColors.TextPrimary,
                            )
                        }
                    }
                }
            }

            if (state.cues.isEmpty() && !progress.isRunning) {
                StudioCard(
                    containerColor = StudioColors.AmberContainer,
                    borderColor = StudioColors.Amber.copy(alpha = 0.55f),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = StudioColors.Amber)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "This project has 0 caption cues. Return to the Editor to add manual captions before exporting.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = StudioColors.OnAmberContainer,
                        )
                    }
                }
            }

            if (progress.isRunning) {
                StudioCard {
                    Text(
                        text = if (progress.resolutionMode == ExportResolutionMode.FALLBACK_1080P) {
                            "Rendering 1080p Burned-in MP4..."
                        } else {
                            "Rendering Burned-in MP4..."
                        },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    val frac = progress.fraction
                    if (frac != null) {
                        LinearProgressIndicator(
                            progress = { frac.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(8.dp),
                            color = StudioColors.Accent,
                            trackColor = StudioColors.SurfaceElevated,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text("${(frac * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = StudioColors.Accent)
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().height(8.dp),
                            color = StudioColors.Accent,
                            trackColor = StudioColors.SurfaceElevated,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text("Initializing Media3 hardware encoder...", style = MaterialTheme.typography.labelMedium, color = StudioColors.TextSecondary)
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    OutlinedButton(
                        onClick = { viewModel.cancelExport() },
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp),
                    ) {
                        Icon(Icons.Outlined.Close, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Cancel Export")
                    }
                }
            }

            if (progress.completed && progress.outputUri != null) {
                StudioCard(
                    containerColor = StudioColors.EmeraldContainer,
                    borderColor = StudioColors.Emerald.copy(alpha = 0.6f),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = StudioColors.Emerald)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Export Complete", style = MaterialTheme.typography.titleMedium, color = StudioColors.TextPrimary)
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "${progress.outputFileName} saved to Movies/UOAI Captions.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = StudioColors.OnEmeraldContainer,
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    val outUri = Uri.parse(progress.outputUri)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = {
                                val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(outUri, "video/mp4")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                runCatching { context.startActivity(viewIntent) }
                            },
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp),
                        ) {
                            Icon(Icons.Outlined.PlayCircleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Open")
                        }
                        OutlinedButton(
                            onClick = {
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "video/mp4"
                                    putExtra(Intent.EXTRA_STREAM, outUri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                runCatching { context.startActivity(Intent.createChooser(shareIntent, "Share Captioned Video")) }
                            },
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp),
                        ) {
                            Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Share")
                        }
                        OutlinedButton(
                            onClick = onDoneHome,
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        ) {
                            Text("Done")
                        }
                    }
                }
            }

            state.subtitleMessage?.let { msg ->
                StudioCard(
                    containerColor = StudioColors.EmeraldContainer,
                    borderColor = StudioColors.Emerald.copy(alpha = 0.5f),
                ) {
                    Text(msg, style = MaterialTheme.typography.bodyMedium, color = StudioColors.OnEmeraldContainer)
                }
            }

            progress.error?.takeIf { it !is AppError.Export4kHardwareFailed }?.let { err ->
                ErrorRecoveryCard(
                    error = err,
                    onPrimaryAction = {
                        viewModel.startMp4Export(
                            resolutionMode = state.selectedResolutionMode,
                            onServiceStateChanged = onServiceStateChanged,
                        )
                    },
                )
            }

            if (!progress.isRunning) {
                when (state.selectedFormat) {
                    ExportFormat.BURNED_IN_MP4 -> {
                        Button(
                            onClick = {
                                viewModel.startMp4Export(
                                    resolutionMode = state.selectedResolutionMode,
                                    onServiceStateChanged = onServiceStateChanged,
                                )
                            },
                            enabled = state.hasSufficientStorage && state.project != null,
                            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 52.dp),
                        ) {
                            Icon(Icons.Outlined.Download, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Export Burned-In MP4")
                        }
                    }
                    ExportFormat.SRT, ExportFormat.VTT -> {
                        Button(
                            onClick = {
                                if (state.selectedFormat == ExportFormat.VTT) {
                                    safVttLauncher.launch(state.suggestedFileName)
                                } else {
                                    safSrtLauncher.launch(state.suggestedFileName)
                                }
                            },
                            enabled = state.cues.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 52.dp),
                        ) {
                            Icon(Icons.Outlined.Download, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Save ${state.suggestedFileName} to Storage")
                        }
                        OutlinedButton(
                            onClick = { viewModel.prepareShareSubtitle() },
                            enabled = state.cues.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp),
                        ) {
                            Icon(Icons.Outlined.Share, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Share ${state.suggestedFileName}")
                        }
                    }
                }
            }
        }
    }
}
