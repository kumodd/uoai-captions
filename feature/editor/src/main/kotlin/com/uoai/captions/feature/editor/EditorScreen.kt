package com.uoai.captions.feature.editor

import android.content.res.Configuration
import android.net.Uri
import android.view.ViewGroup
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.CallSplit
import androidx.compose.material.icons.automirrored.outlined.MergeType
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.ClosedCaptionDisabled
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FindReplace
import androidx.compose.material.icons.outlined.Forward5
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.Replay5
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.uoai.captions.core.caption.CaptionSegmenter
import com.uoai.captions.core.caption.CaptionTimelineEditor
import com.uoai.captions.core.caption.SubtitleSerializer
import com.uoai.captions.core.designsystem.CaptionOverlayCanvas
import com.uoai.captions.core.designsystem.ColorSwatchCircle
import com.uoai.captions.core.designsystem.EnforceDarkSheetSystemBars
import com.uoai.captions.core.designsystem.StudioCard
import com.uoai.captions.core.designsystem.StudioColors
import com.uoai.captions.core.designsystem.VideoTimelineScrubber
import com.uoai.captions.core.designsystem.rememberCaptionComposeFontFamily
import com.uoai.captions.core.designsystem.studioSliderColors
import com.uoai.captions.core.model.CaptionBackgroundMode
import com.uoai.captions.core.model.CaptionCue
import com.uoai.captions.core.model.CaptionFontFamily
import com.uoai.captions.core.model.CaptionHorizontalAlign
import com.uoai.captions.core.model.CaptionStyle
import com.uoai.captions.core.model.CaptionTemplate
import com.uoai.captions.core.model.CaptionVerticalPosition
import com.uoai.captions.core.model.TranslationLanguage
import com.uoai.captions.core.model.TranslationMode
import com.uoai.captions.core.model.VideoAspectRatio
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import java.util.Locale

@Stable
private class PlaybackClockState {
    var positionMs by mutableLongStateOf(0L)
    var isPlaying by mutableStateOf(false)
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun EditorScreen(
    onBack: () -> Unit,
    onExportClick: (String) -> Unit,
    viewModel: EditorViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val project = state.project

    val exoPlayer = remember {
        ExoPlayer.Builder(context).build()
    }

    val playbackClock = remember { PlaybackClockState() }
    var playerError by remember { mutableStateOf<String?>(null) }
    var showFindReplaceDialog by remember { mutableStateOf(false) }
    var isPreviewExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(project?.sourceUri) {
        val uriStr = project?.sourceUri ?: return@LaunchedEffect
        playerError = null
        exoPlayer.setMediaItem(MediaItem.fromUri(Uri.parse(uriStr)))
        exoPlayer.prepare()
    }

    // Pause ExoPlayer cleanly on background / screen lock
    DisposableEffect(lifecycleOwner, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                exoPlayer.pause()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                playbackClock.isPlaying = playing
                if (!playing) {
                    playbackClock.positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                playbackClock.positionMs = newPosition.positionMs.coerceAtLeast(0L)
            }

            override fun onPlayerError(error: PlaybackException) {
                playerError = error.localizedMessage ?: "Unable to load source video preview."
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    // Zero idle CPU when paused; 30 Hz sync only while playing
    LaunchedEffect(exoPlayer) {
        while (true) {
            if (!playbackClock.isPlaying) {
                snapshotFlow { playbackClock.isPlaying }.filter { it }.first()
            }
            playbackClock.positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            delay(33L)
        }
    }

    val totalDurationMs = (project?.durationMs ?: exoPlayer.duration.coerceAtLeast(1L)).coerceAtLeast(1L)

    // IME-safe Cue Text + Highlight Word Chips ModalBottomSheet
    val editingCue = state.editingCueId?.let { id -> state.cues.firstOrNull { it.cueId == id } }
    if (editingCue != null) {
        CueEditAndHighlightSheet(
            cue = editingCue,
            style = state.style,
            aspectRatio = project?.aspectRatio ?: VideoAspectRatio.LANDSCAPE_16_9,
            onDismiss = { viewModel.dismissInlineEditor() },
            onSave = { newText, highlightedIndices ->
                viewModel.updateCueTextAndHighlights(editingCue.cueId, newText, highlightedIndices)
            },
            onHighlightAcrossAll = { word ->
                viewModel.highlightWordAcrossAllCues(word)
            },
        )
    }

    if (state.showTranslateSheet) {
        TranslateCaptionsSheet(
            initialLanguageCode = project?.targetLanguageCode,
            initialMode = project?.translationMode ?: TranslationMode.REPLACE,
            cueCount = state.cues.size,
            isTranslating = state.isTranslating,
            progress = state.translationProgress,
            errorMessage = state.translationError,
            canOpenProvider = viewModel.buildOpenProviderIntent() != null,
            onDismiss = { viewModel.dismissTranslateSheet() },
            onCancelTranslation = { viewModel.cancelTranslation() },
            onTranslate = { lang, mode -> viewModel.translateCaptions(lang, mode) },
            onOpenProvider = {
                viewModel.buildOpenProviderIntent()?.let { intent ->
                    runCatching { context.startActivity(intent) }
                }
            },
        )
    }

    if (showFindReplaceDialog) {
        FindReplaceDialog(
            onDismiss = { showFindReplaceDialog = false },
            onApply = { find, replace, ignoreCase ->
                viewModel.findAndReplaceAll(find, replace, ignoreCase)
                showFindReplaceDialog = false
            },
        )
    }

    val seekBy: (Long) -> Unit = remember(exoPlayer, totalDurationMs) {
        { delta ->
            val next = (playbackClock.positionMs + delta).coerceIn(0L, totalDurationMs)
            playbackClock.positionMs = next
            exoPlayer.seekTo(next)
        }
    }

    val togglePlayPause: () -> Unit = remember(exoPlayer) {
        {
            if (exoPlayer.isPlaying) {
                exoPlayer.pause()
            } else {
                if (exoPlayer.playbackState == Player.STATE_ENDED) {
                    exoPlayer.seekTo(0L)
                    playbackClock.positionMs = 0L
                }
                exoPlayer.play()
            }
        }
    }

    Scaffold(
        containerColor = StudioColors.Background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = project?.fileName ?: "Caption Editor",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.undo() },
                        enabled = state.canUndo,
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = "Undo last caption change")
                    }
                    Button(
                        onClick = {
                            exoPlayer.pause()
                            onExportClick(state.projectId)
                        },
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .defaultMinSize(minHeight = 48.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        Icon(Icons.Outlined.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Export")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = StudioColors.Background,
                    titleContentColor = StudioColors.TextPrimary,
                    navigationIconContentColor = StudioColors.TextPrimary,
                    actionIconContentColor = StudioColors.TextPrimary,
                ),
            )
        },
    ) { padding ->
        val videoPreviewBlock: @Composable (Modifier) -> Unit = { boxMod ->
            Box(
                modifier = boxMod
                    .background(Color.Black),
            ) {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            player = exoPlayer
                            useController = false
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            )
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
                EditorCaptionOverlayStage(
                    playbackClock = playbackClock,
                    cues = state.cues,
                    style = state.style,
                    videoWidthPx = project?.effectiveWidthPx ?: 1920,
                    videoHeightPx = project?.effectiveHeightPx ?: 1080,
                    visible = state.captionsVisible,
                    modifier = Modifier.fillMaxSize(),
                )
                if (!isLandscape) {
                    IconButton(
                        onClick = { isPreviewExpanded = !isPreviewExpanded },
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(6.dp)
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(12.dp)),
                    ) {
                        Icon(
                            imageVector = if (isPreviewExpanded) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen,
                            contentDescription = if (isPreviewExpanded) "Collapse preview" else "Expand preview",
                            tint = StudioColors.TextPrimary,
                        )
                    }
                }
                playerError?.let { errMsg ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.85f))
                            .padding(16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "Preview Unavailable",
                                style = MaterialTheme.typography.titleMedium,
                                color = StudioColors.Coral,
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "$errMsg Re-select the video from Home if its temporary permission expired.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = StudioColors.TextSecondary,
                            )
                        }
                    }
                }
            }
        }

        val transportBlock: @Composable () -> Unit = {
            Surface(color = StudioColors.Surface) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                    VideoTimelineScrubber(
                        positionProvider = { playbackClock.positionMs },
                        durationMs = totalDurationMs,
                        cues = state.cues,
                        onSeekTo = { target ->
                            playbackClock.positionMs = target
                            exoPlayer.seekTo(target)
                        },
                    )
                    PlaybackControlsRow(
                        playbackClock = playbackClock,
                        totalDurationMs = totalDurationMs,
                        captionsVisible = state.captionsVisible,
                        onTogglePlayPause = togglePlayPause,
                        onSeekBy = seekBy,
                        onReplay = {
                            exoPlayer.seekTo(0L)
                            playbackClock.positionMs = 0L
                            exoPlayer.play()
                        },
                        onToggleCaptions = { viewModel.toggleCaptionsVisible() },
                    )
                }
            }
        }

        val editorWorkspaceBlock: @Composable (Modifier) -> Unit = { mod ->
            Column(modifier = mod) {
                if (project?.refinementFallbackUsed == true || state.bannerMessage != null) {
                    Surface(
                        color = StudioColors.AmberContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.WarningAmber,
                                contentDescription = null,
                                tint = StudioColors.Amber,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = state.bannerMessage ?: project?.refinementWarning
                                    ?: "Gemma 4 contextual refinement skipped; raw ASR captions preserved.",
                                style = MaterialTheme.typography.labelMedium,
                                color = StudioColors.OnAmberContainer,
                                modifier = Modifier.weight(1f),
                            )
                            if (project?.refinementFallbackUsed == true && state.bannerMessage == null) {
                                TextButton(
                                    onClick = { viewModel.retryRefinement() },
                                    enabled = !state.isRetryingRefinement,
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                ) {
                                    if (state.isRetryingRefinement) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    } else {
                                        Text("Retry Gemma 4", color = StudioColors.Accent)
                                    }
                                }
                            } else {
                                TextButton(
                                    onClick = { viewModel.clearBanner() },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                ) {
                                    Text("OK", color = StudioColors.Accent)
                                }
                            }
                        }
                    }
                }

                TabRow(
                    selectedTabIndex = state.selectedTab.ordinal,
                    containerColor = StudioColors.Surface,
                    contentColor = StudioColors.Accent,
                ) {
                    Tab(
                        selected = state.selectedTab == EditorTab.CAPTIONS,
                        onClick = { viewModel.selectTab(EditorTab.CAPTIONS) },
                        text = { Text("Captions (${state.cues.size})", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                    Tab(
                        selected = state.selectedTab == EditorTab.TIMING,
                        onClick = { viewModel.selectTab(EditorTab.TIMING) },
                        text = { Text("Timing", maxLines = 1) },
                    )
                    Tab(
                        selected = state.selectedTab == EditorTab.STYLE,
                        onClick = { viewModel.selectTab(EditorTab.STYLE) },
                        text = { Text("Style", maxLines = 1) },
                    )
                }

                when (state.selectedTab) {
                    EditorTab.CAPTIONS -> CaptionsTabContent(
                        cues = state.cues,
                        selectedCueId = state.selectedCueId,
                        playbackClock = playbackClock,
                        followPlayback = state.followPlayback,
                        style = state.style,
                        aspectRatio = project?.aspectRatio ?: VideoAspectRatio.LANDSCAPE_16_9,
                        activeTargetLanguageCode = project?.targetLanguageCode,
                        onToggleFollowPlayback = { viewModel.toggleFollowPlayback() },
                        onOpenTranslate = { viewModel.openTranslateSheet() },
                        onCueTap = { cue ->
                            exoPlayer.seekTo(cue.startMs)
                            playbackClock.positionMs = cue.startMs
                            if (state.selectedCueId == cue.cueId) {
                                viewModel.openCueEditor(cue.cueId)
                            } else {
                                viewModel.selectCue(cue.cueId)
                            }
                        },
                        onEditClick = { cue ->
                            exoPlayer.seekTo(cue.startMs)
                            playbackClock.positionMs = cue.startMs
                            viewModel.openCueEditor(cue.cueId)
                        },
                        onToggleWordHighlight = { cueId, wordIdx ->
                            viewModel.toggleHighlightWord(cueId, wordIdx)
                        },
                        onAutoHighlightCue = { cueId ->
                            viewModel.autoHighlightKeywords(cueId)
                        },
                        onClearCueHighlights = { cueId ->
                            viewModel.clearHighlightedWords(cueId)
                        },
                        onAddManualCue = { viewModel.addCueAt(playbackClock.positionMs) },
                        modifier = Modifier.weight(1f),
                    )

                    EditorTab.TIMING -> TimingTabContent(
                        cues = state.cues,
                        selectedCueId = state.selectedCueId,
                        videoDurationMs = totalDurationMs,
                        onSelectCue = { cue ->
                            exoPlayer.seekTo(cue.startMs)
                            playbackClock.positionMs = cue.startMs
                            viewModel.selectCue(cue.cueId)
                        },
                        onNudgeStart = { id, delta -> viewModel.nudgeStart(id, delta) },
                        onNudgeEnd = { id, delta -> viewModel.nudgeEnd(id, delta) },
                        onBoundsChange = { id, s, e -> viewModel.setCueBounds(id, s, e) },
                        onSplit = { id -> viewModel.splitCue(id) },
                        onMergeNext = { id -> viewModel.mergeWithNext(id) },
                        onAddAtPlayhead = { viewModel.addCueAt(playbackClock.positionMs) },
                        onDelete = { id -> viewModel.deleteCue(id) },
                        onOpenFindReplace = { showFindReplaceDialog = true },
                        modifier = Modifier.weight(1f),
                    )

                    EditorTab.STYLE -> StyleTabContent(
                        style = state.style,
                        isPortrait = (project?.aspectRatio ?: VideoAspectRatio.LANDSCAPE_16_9) == VideoAspectRatio.PORTRAIT_9_16,
                        onApplyTemplate = { template -> viewModel.applyTemplate(template) },
                        onResetStyle = { viewModel.resetStyle() },
                        onUpdateStyle = { transform -> viewModel.updateStyle(transform) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        if (isLandscape) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            ) {
                Column(
                    modifier = Modifier
                        .weight(0.46f)
                        .fillMaxHeight(),
                ) {
                    videoPreviewBlock(Modifier.fillMaxWidth().weight(1f))
                    transportBlock()
                }
                editorWorkspaceBlock(
                    Modifier
                        .weight(0.54f)
                        .fillMaxHeight(),
                )
            }
        } else {
            val baseHeight = if (project?.aspectRatio == VideoAspectRatio.PORTRAIT_9_16) 268.dp else 224.dp
            val targetHeight = if (isPreviewExpanded) 356.dp else baseHeight
            val previewHeight by animateDpAsState(targetValue = targetHeight, label = "previewHeight")

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            ) {
                videoPreviewBlock(
                    Modifier
                        .fillMaxWidth()
                        .height(previewHeight),
                )
                transportBlock()
                editorWorkspaceBlock(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f),
                )
            }
        }
    }
}

@Composable
private fun EditorCaptionOverlayStage(
    playbackClock: PlaybackClockState,
    cues: List<CaptionCue>,
    style: CaptionStyle,
    videoWidthPx: Int,
    videoHeightPx: Int,
    visible: Boolean,
    modifier: Modifier = Modifier,
) {
    val activeCue by remember(cues, playbackClock) {
        derivedStateOf {
            val idx = CaptionTimelineEditor.findActiveCueIndex(cues, playbackClock.positionMs)
            if (idx >= 0) cues[idx] else null
        }
    }
    CaptionOverlayCanvas(
        captionText = activeCue?.text,
        style = style,
        videoWidthPx = videoWidthPx,
        videoHeightPx = videoHeightPx,
        visible = visible,
        highlightedWordIndices = activeCue?.highlightedWordIndices?.toSet().orEmpty(),
        showSafeZones = style.showSocialSafeZones,
        modifier = modifier,
    )
}

@Composable
private fun PlaybackControlsRow(
    playbackClock: PlaybackClockState,
    totalDurationMs: Long,
    captionsVisible: Boolean,
    onTogglePlayPause: () -> Unit,
    onSeekBy: (Long) -> Unit,
    onReplay: () -> Unit,
    onToggleCaptions: () -> Unit,
) {
    val playing = playbackClock.isPlaying
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = onTogglePlayPause,
                modifier = Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .semantics { contentDescription = if (playing) "Pause video" else "Play video" },
            ) {
                Icon(
                    imageVector = if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                    contentDescription = if (playing) "Pause" else "Play",
                    tint = StudioColors.Accent,
                )
            }
            IconButton(
                onClick = { onSeekBy(-5_000L) },
                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                Icon(Icons.Outlined.Replay5, contentDescription = "Rewind 5 seconds")
            }
            IconButton(
                onClick = { onSeekBy(5_000L) },
                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                Icon(Icons.Outlined.Forward5, contentDescription = "Forward 5 seconds")
            }
            IconButton(
                onClick = onReplay,
                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                Icon(Icons.Outlined.Replay, contentDescription = "Replay from start")
            }
            PlaybackTimestampText(
                playbackClock = playbackClock,
                totalDurationMs = totalDurationMs,
            )
        }

        IconButton(
            onClick = onToggleCaptions,
            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
        ) {
            Icon(
                imageVector = if (captionsVisible) Icons.Outlined.ClosedCaption else Icons.Outlined.ClosedCaptionDisabled,
                contentDescription = if (captionsVisible) "Hide captions preview" else "Show captions preview",
                tint = if (captionsVisible) StudioColors.Accent else StudioColors.TextSecondary,
            )
        }
    }
}

@Composable
private fun PlaybackTimestampText(
    playbackClock: PlaybackClockState,
    totalDurationMs: Long,
) {
    Text(
        text = "${SubtitleSerializer.formatShortTimestamp(playbackClock.positionMs)} / ${SubtitleSerializer.formatShortTimestamp(totalDurationMs)}",
        style = MaterialTheme.typography.labelMedium,
        color = StudioColors.TextSecondary,
    )
}

@kotlin.OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CaptionsTabContent(
    cues: List<CaptionCue>,
    selectedCueId: String?,
    playbackClock: PlaybackClockState,
    followPlayback: Boolean,
    style: CaptionStyle,
    aspectRatio: VideoAspectRatio,
    activeTargetLanguageCode: String?,
    onToggleFollowPlayback: () -> Unit,
    onOpenTranslate: () -> Unit,
    onCueTap: (CaptionCue) -> Unit,
    onEditClick: (CaptionCue) -> Unit,
    onToggleWordHighlight: (String, Int) -> Unit,
    onAutoHighlightCue: (String) -> Unit,
    onClearCueHighlights: (String) -> Unit,
    onAddManualCue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val activeCueIndex by remember(cues, playbackClock) {
        derivedStateOf { CaptionTimelineEditor.findActiveCueIndex(cues, playbackClock.positionMs) }
    }
    val isPlaying = playbackClock.isPlaying

    LaunchedEffect(activeCueIndex, isPlaying, followPlayback) {
        if (followPlayback && isPlaying && activeCueIndex in cues.indices) {
            listState.animateScrollToItem(activeCueIndex)
        }
    }

    if (cues.isEmpty()) {
        Box(modifier = modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("No captions yet", style = MaterialTheme.typography.titleMedium, color = StudioColors.TextPrimary)
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    "No speech was detected or all cues were removed. Add manual captions at any timestamp.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = StudioColors.TextSecondary,
                )
                Spacer(modifier = Modifier.height(14.dp))
                Button(onClick = onAddManualCue, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                    Icon(Icons.Outlined.Add, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Add Caption")
                }
            }
        }
        return
    }

    Column(modifier = modifier.fillMaxWidth()) {
        // Quick action bar inside Captions tab
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = followPlayback,
                    onClick = onToggleFollowPlayback,
                    label = { Text("Follow", maxLines = 1) },
                )
                OutlinedButton(
                    onClick = onOpenTranslate,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Outlined.Translate, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    val langBadge = activeTargetLanguageCode?.uppercase()?.let { " · $it" }.orEmpty()
                    Text("Translate$langBadge", maxLines = 1)
                }
            }
            TextButton(
                onClick = onAddManualCue,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Add Cue")
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(cues, key = { it.cueId }) { cue ->
                val isActive = activeCueIndex >= 0 && cues.getOrNull(activeCueIndex)?.cueId == cue.cueId
                val isSelected = cue.cueId == selectedCueId
                val overflowWarning = CaptionSegmenter.exceedsTwoLineLimit(cue.text, aspectRatio)
                val cps = if (cue.durationMs > 0L) {
                    cue.text.replace("\n", " ").length * 1000.0 / cue.durationMs.toDouble()
                } else {
                    0.0
                }
                val words = remember(cue.text) { CaptionTimelineEditor.tokenizeWords(cue.text) }

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onCueTap(cue) },
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isActive || isSelected) StudioColors.SurfaceElevated else StudioColors.Surface,
                    ),
                    border = BorderStroke(
                        width = if (isActive || isSelected) 1.5.dp else 1.dp,
                        color = when {
                            isActive -> StudioColors.Accent
                            isSelected -> StudioColors.Accent.copy(alpha = 0.65f)
                            else -> StudioColors.Border
                        },
                    ),
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${SubtitleSerializer.formatShortTimestamp(cue.startMs)} → ${SubtitleSerializer.formatShortTimestamp(cue.endMs)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = StudioColors.Accent,
                                )
                                Text(
                                    text = String.format(Locale.US, "%.1fs · %.0f chars/s", cue.durationMs / 1000.0, cps),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (cps > 22.0) StudioColors.Amber else StudioColors.TextSecondary,
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (cue.isUserEdited) {
                                    Text(
                                        text = "Edited",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = StudioColors.Emerald,
                                        modifier = Modifier.padding(end = 6.dp),
                                    )
                                }
                                if (overflowWarning) {
                                    Text(
                                        text = ">2 lines",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = StudioColors.Amber,
                                        modifier = Modifier.padding(end = 4.dp),
                                    )
                                }
                                IconButton(
                                    onClick = { onEditClick(cue) },
                                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Edit,
                                        contentDescription = "Edit text and highlights",
                                        tint = StudioColors.Accent,
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(4.dp))
                        // Display cue text with highlighted words rendered inline
                        val annotated = remember(cue.text, cue.highlightedWordIndices, style.highlightColorArgb) {
                            buildHighlightedDisplayString(
                                words = words,
                                highlightedIndices = cue.highlightedWordIndices.toSet(),
                                highlightColor = Color(style.highlightColorArgb.toInt()),
                            )
                        }
                        Text(
                            text = annotated,
                            style = MaterialTheme.typography.bodyLarge,
                            color = StudioColors.TextPrimary,
                        )

                        // Interactive Highlight Word Chips right on the selected cue card
                        if (isSelected && words.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Tap words to highlight:",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = StudioColors.TextSecondary,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    TextButton(
                                        onClick = { onAutoHighlightCue(cue.cueId) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    ) {
                                        Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Auto", style = MaterialTheme.typography.labelMedium)
                                    }
                                    if (cue.highlightedWordIndices.isNotEmpty()) {
                                        TextButton(
                                            onClick = { onClearCueHighlights(cue.cueId) },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        ) {
                                            Text("Clear", style = MaterialTheme.typography.labelMedium, color = StudioColors.TextSecondary)
                                        }
                                    }
                                }
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                words.forEachIndexed { idx, word ->
                                    val selectedWord = idx in cue.highlightedWordIndices
                                    FilterChip(
                                        selected = selectedWord,
                                        onClick = { onToggleWordHighlight(cue.cueId, idx) },
                                        label = { Text(word) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = Color(style.highlightColorArgb.toInt()).copy(alpha = 0.22f),
                                            selectedLabelColor = Color(style.highlightColorArgb.toInt()),
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun CueEditAndHighlightSheet(
    cue: CaptionCue,
    style: CaptionStyle,
    aspectRatio: VideoAspectRatio,
    onDismiss: () -> Unit,
    onSave: (String, List<Int>) -> Unit,
    onHighlightAcrossAll: (String) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var draft by remember(cue.cueId) { mutableStateOf(cue.text) }
    var draftHighlights by remember(cue.cueId) { mutableStateOf(cue.highlightedWordIndices) }
    var lastTappedWord by remember { mutableStateOf<String?>(null) }

    val draftTokens = remember(draft) { CaptionTimelineEditor.tokenizeWords(draft) }
    val draftOverflow = CaptionSegmenter.exceedsTwoLineLimit(draft, aspectRatio)
    val maxCueChars = CaptionSegmenter.run {
        com.uoai.captions.core.model.SegmentationPolicy().maxCharsPerLine(aspectRatio) * 2
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = StudioColors.Surface,
        contentColor = StudioColors.TextPrimary,
    ) {
        EnforceDarkSheetSystemBars()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Edit Caption",
                    style = MaterialTheme.typography.titleLarge,
                    color = StudioColors.TextPrimary,
                )
                Text(
                    text = "${SubtitleSerializer.formatShortTimestamp(cue.startMs)} → ${SubtitleSerializer.formatShortTimestamp(cue.endMs)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = StudioColors.Accent,
                )
            }

            OutlinedTextField(
                value = draft,
                onValueChange = { updated ->
                    draft = updated
                    val newCount = CaptionTimelineEditor.tokenizeWords(updated).size
                    draftHighlights = draftHighlights.filter { it in 0 until newCount }
                },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                maxLines = 4,
                label = { Text("Caption text") },
                isError = draft.isBlank(),
                supportingText = {
                    val len = draft.trim().length
                    when {
                        draft.isBlank() -> Text("Blank captions cannot be saved.", color = StudioColors.Coral)
                        draftOverflow -> Text("$len / ~$maxCueChars chars — exceeds 2-line display target.", color = StudioColors.Amber)
                        else -> Text("$len / ~$maxCueChars chars", color = StudioColors.TextSecondary)
                    }
                },
            )

            // Word Highlight Chips inside Edit Sheet
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Highlight Words",
                    style = MaterialTheme.typography.titleMedium,
                    color = StudioColors.TextPrimary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            val dummy = listOf(cue.copy(text = draft, highlightedWordIndices = draftHighlights))
                            val auto = CaptionTimelineEditor.autoHighlightKeywords(dummy, cue.cueId).first()
                            draftHighlights = auto.highlightedWordIndices
                        },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Auto Key Words")
                    }
                    if (draftHighlights.isNotEmpty()) {
                        TextButton(
                            onClick = { draftHighlights = emptyList() },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        ) {
                            Text("Clear")
                        }
                    }
                }
            }

            if (draftTokens.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    draftTokens.forEachIndexed { idx, word ->
                        val isHighlighted = idx in draftHighlights
                        FilterChip(
                            selected = isHighlighted,
                            onClick = {
                                lastTappedWord = word
                                draftHighlights = if (isHighlighted) {
                                    draftHighlights.filterNot { it == idx }
                                } else {
                                    (draftHighlights + idx).distinct().sorted()
                                }
                            },
                            label = { Text(word) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Color(style.highlightColorArgb.toInt()).copy(alpha = 0.24f),
                                selectedLabelColor = Color(style.highlightColorArgb.toInt()),
                            ),
                        )
                    }
                }
            }

            lastTappedWord?.let { tapped ->
                OutlinedButton(
                    onClick = { onHighlightAcrossAll(tapped) },
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp),
                ) {
                    Text("Highlight \"$tapped\" across all captions")
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp),
                ) {
                    Text("Cancel")
                }
                Button(
                    onClick = { onSave(draft, draftHighlights) },
                    enabled = draft.isNotBlank(),
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp),
                ) {
                    Text("Save Caption")
                }
            }
        }
    }
}

@Composable
private fun TimingTabContent(
    cues: List<CaptionCue>,
    selectedCueId: String?,
    videoDurationMs: Long,
    onSelectCue: (CaptionCue) -> Unit,
    onNudgeStart: (String, Long) -> Unit,
    onNudgeEnd: (String, Long) -> Unit,
    onBoundsChange: (String, Long, Long) -> Unit,
    onSplit: (String) -> Unit,
    onMergeNext: (String) -> Unit,
    onAddAtPlayhead: () -> Unit,
    onDelete: (String) -> Unit,
    onOpenFindReplace: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val selectedIdx = cues.indexOfFirst { it.cueId == selectedCueId }
    val selected = cues.getOrNull(selectedIdx)
    val listState = rememberLazyListState()

    LaunchedEffect(selectedIdx) {
        if (selectedIdx in cues.indices) {
            listState.animateScrollToItem(selectedIdx)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Pinned Quick Toolbar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = onAddAtPlayhead,
                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp),
            ) {
                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Add Cue")
            }
            OutlinedButton(
                onClick = onOpenFindReplace,
                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp),
            ) {
                Icon(Icons.Outlined.FindReplace, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Find & Replace")
            }
        }

        // Pinned Active Cue Controls Card (never scrolls off-screen while picking cues below!)
        if (selected != null) {
            val prevEnd = cues.getOrNull(selectedIdx - 1)?.endMs ?: 0L
            val nextStart = minOf(cues.getOrNull(selectedIdx + 1)?.startMs ?: videoDurationMs, videoDurationMs)
            val safeRangeEnd = maxOf(nextStart, prevEnd + CaptionTimelineEditor.MIN_EDITABLE_DURATION_MS)

            StudioCard {
                Text(
                    text = "Cue #${selectedIdx + 1}: \"${selected.text.replace('\n', ' ')}\"",
                    style = MaterialTheme.typography.titleMedium,
                    color = StudioColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "${SubtitleSerializer.formatShortTimestamp(selected.startMs)} → ${SubtitleSerializer.formatShortTimestamp(selected.endMs)} (${selected.durationMs} ms)",
                    style = MaterialTheme.typography.labelMedium,
                    color = StudioColors.Accent,
                )

                if (safeRangeEnd > prevEnd) {
                    RangeSlider(
                        value = selected.startMs.toFloat().coerceIn(prevEnd.toFloat(), safeRangeEnd.toFloat())..
                            selected.endMs.toFloat().coerceIn(prevEnd.toFloat(), safeRangeEnd.toFloat()),
                        onValueChange = { range ->
                            onBoundsChange(selected.cueId, range.start.toLong(), range.endInclusive.toLong())
                        },
                        valueRange = prevEnd.toFloat()..safeRangeEnd.toFloat(),
                        colors = studioSliderColors(),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Start", style = MaterialTheme.typography.bodyMedium, color = StudioColors.TextSecondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { onNudgeStart(selected.cueId, -100L) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        ) { Text("-100ms") }
                        OutlinedButton(
                            onClick = { onNudgeStart(selected.cueId, 100L) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        ) { Text("+100ms") }
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("End", style = MaterialTheme.typography.bodyMedium, color = StudioColors.TextSecondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { onNudgeEnd(selected.cueId, -100L) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        ) { Text("-100ms") }
                        OutlinedButton(
                            onClick = { onNudgeEnd(selected.cueId, 100L) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        ) { Text("+100ms") }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { onSplit(selected.cueId) },
                        enabled = selected.durationMs >= CaptionTimelineEditor.MIN_EDITABLE_DURATION_MS * 2,
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.CallSplit, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Split")
                    }
                    OutlinedButton(
                        onClick = { onMergeNext(selected.cueId) },
                        enabled = selectedIdx < cues.lastIndex,
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.MergeType, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Merge")
                    }
                    OutlinedButton(
                        onClick = { onDelete(selected.cueId) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete cue", tint = StudioColors.Coral)
                    }
                }
            }
        }

        // Virtualized LazyColumn cue selector below the pinned controls
        Text("Select Cue to Adjust", style = MaterialTheme.typography.labelLarge, color = StudioColors.TextSecondary)
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxWidth().weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 16.dp),
        ) {
            itemsIndexed(cues, key = { _, cue -> cue.cueId }) { idx, cue ->
                val isSel = cue.cueId == selectedCueId
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectCue(cue) },
                    shape = RoundedCornerShape(10.dp),
                    color = if (isSel) StudioColors.SurfaceElevated else StudioColors.Surface,
                    border = BorderStroke(1.dp, if (isSel) StudioColors.Accent else StudioColors.Border),
                ) {
                    Row(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "#${idx + 1} ${cue.text.replace('\n', ' ')}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = StudioColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = SubtitleSerializer.formatShortTimestamp(cue.startMs),
                            style = MaterialTheme.typography.labelMedium,
                            color = StudioColors.Accent,
                        )
                    }
                }
            }
        }
    }
}

@kotlin.OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StyleTabContent(
    style: CaptionStyle,
    isPortrait: Boolean,
    onApplyTemplate: (CaptionTemplate) -> Unit,
    onResetStyle: () -> Unit,
    onUpdateStyle: ((CaptionStyle) -> CaptionStyle) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Caption Templates Carousel
        StudioCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Caption Templates", style = MaterialTheme.typography.titleMedium)
                TextButton(
                    onClick = onResetStyle,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(Icons.Outlined.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Reset")
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(CaptionTemplate.entries, key = { it.name }) { template ->
                    val isSelected = style.templateId == template.name
                    val previewStyle = remember(template) { template.applyToStyle(CaptionStyle()) }
                    TemplatePreviewCard(
                        template = template,
                        previewStyle = previewStyle,
                        selected = isSelected,
                        onClick = { onApplyTemplate(template) },
                    )
                }
            }
        }

        // Highlight Words Styling
        StudioCard {
            Text("Highlight Word Styling", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Tap any word chips in the Captions tab to highlight them with this accent.",
                style = MaterialTheme.typography.labelMedium,
                color = StudioColors.TextSecondary,
            )
            Spacer(modifier = Modifier.height(10.dp))
            val highlightColors = listOf(
                CaptionStyle.COLOR_YELLOW to "Yellow",
                CaptionStyle.COLOR_CYAN to "Cyan",
                CaptionStyle.COLOR_EMERALD to "Emerald",
                CaptionStyle.COLOR_CORAL to "Coral",
                CaptionStyle.COLOR_ORANGE to "Orange",
                CaptionStyle.COLOR_WHITE to "White",
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                highlightColors.forEach { (argb, label) ->
                    FilterChip(
                        selected = style.highlightColorArgb == argb,
                        onClick = { onUpdateStyle { it.copy(highlightColorArgb = argb) } },
                        leadingIcon = { ColorSwatchCircle(colorArgb = argb) },
                        label = { Text(label) },
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Bold Highlighted Words", style = MaterialTheme.typography.bodyLarge)
                Switch(
                    checked = style.highlightBold,
                    onCheckedChange = { onUpdateStyle { s -> s.copy(highlightBold = it) } },
                )
            }
            Text("Highlight Pop Scale (${String.format(Locale.US, "%.2fx", style.highlightScale)})", style = MaterialTheme.typography.labelLarge, color = StudioColors.TextSecondary)
            Slider(
                value = style.highlightScale,
                onValueChange = { v -> onUpdateStyle { it.copy(highlightScale = v) } },
                valueRange = 1.0f..1.20f,
                colors = studioSliderColors(),
            )
        }

        // P0: Font Size, Color, Background, Vertical Position, Horizontal Alignment
        StudioCard {
            Text("Font Size (${(style.fontSizeScale * 100).toInt()}%)", style = MaterialTheme.typography.titleMedium)
            Slider(
                value = style.fontSizeScale,
                onValueChange = { v -> onUpdateStyle { it.copy(fontSizeScale = v) } },
                valueRange = 0.7f..1.6f,
                colors = studioSliderColors(),
            )

            Spacer(modifier = Modifier.height(10.dp))
            Text("Text Color", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(8.dp))
            val colorPresets = listOf(
                CaptionStyle.COLOR_WHITE to "White",
                CaptionStyle.COLOR_YELLOW to "Yellow",
                CaptionStyle.COLOR_BLACK to "Black",
                CaptionStyle.COLOR_CYAN to "Cyan",
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                colorPresets.forEach { (argb, label) ->
                    FilterChip(
                        selected = style.textColorArgb == argb,
                        onClick = { onUpdateStyle { it.copy(textColorArgb = argb) } },
                        leadingIcon = { ColorSwatchCircle(colorArgb = argb) },
                        label = { Text(label) },
                    )
                }
            }
            if (style.textColorArgb == CaptionStyle.COLOR_BLACK &&
                style.backgroundMode == CaptionBackgroundMode.NONE &&
                !style.strokeEnabled
            ) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Tip: Enable a background box or light stroke so black captions stay readable on dark video frames.",
                    style = MaterialTheme.typography.labelMedium,
                    color = StudioColors.Amber,
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            Text("Background Style", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    CaptionBackgroundMode.NONE to "None",
                    CaptionBackgroundMode.SEMI_TRANSPARENT_BOX to "Translucent Box",
                    CaptionBackgroundMode.SOLID_BOX to "Solid Box",
                    CaptionBackgroundMode.ROUNDED_PILL to "Rounded Pill",
                ).forEach { (mode, label) ->
                    FilterChip(
                        selected = style.backgroundMode == mode,
                        onClick = { onUpdateStyle { it.copy(backgroundMode = mode) } },
                        label = { Text(label) },
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Text("Vertical Position", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    CaptionVerticalPosition.BOTTOM to "Bottom",
                    CaptionVerticalPosition.CENTER to "Center",
                    CaptionVerticalPosition.TOP to "Top",
                ).forEach { (pos, label) ->
                    FilterChip(
                        selected = style.verticalPosition == pos,
                        onClick = { onUpdateStyle { it.copy(verticalPosition = pos) } },
                        label = { Text(label) },
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Text("Horizontal Alignment", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    CaptionHorizontalAlign.LEFT to "Left",
                    CaptionHorizontalAlign.CENTER to "Center",
                    CaptionHorizontalAlign.RIGHT to "Right",
                ).forEach { (align, label) ->
                    FilterChip(
                        selected = style.horizontalAlign == align,
                        onClick = { onUpdateStyle { it.copy(horizontalAlign = align) } },
                        label = { Text(label) },
                    )
                }
            }
        }

        // P1+: Creator Typography Showcase & Styling
        StudioCard {
            Text("Typography & Styling", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Tap any creator typeface to preview live across your captions and exported video.",
                style = MaterialTheme.typography.labelMedium,
                color = StudioColors.TextSecondary,
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text("Font Family", style = MaterialTheme.typography.labelLarge, color = StudioColors.TextSecondary)
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CaptionFontFamily.creatorShowcase.forEach { family ->
                    val composeFont = rememberCaptionComposeFontFamily(family)
                    FilterChip(
                        selected = style.fontFamily == family,
                        onClick = { onUpdateStyle { it.copy(fontFamily = family) } },
                        label = {
                            Text(
                                text = family.displayName,
                                fontFamily = composeFont,
                                maxLines = 1,
                            )
                        },
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Text Outline / Stroke", style = MaterialTheme.typography.bodyLarge)
                Switch(
                    checked = style.strokeEnabled,
                    onCheckedChange = { onUpdateStyle { s -> s.copy(strokeEnabled = it) } },
                )
            }
            if (style.strokeEnabled) {
                Slider(
                    value = style.strokeWidthFraction,
                    onValueChange = { v -> onUpdateStyle { it.copy(strokeWidthFraction = v) } },
                    valueRange = 0.02f..0.14f,
                    colors = studioSliderColors(),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        0xFF000000L to "Black",
                        0xFF1E293BL to "Navy",
                        0xFFFFFFFFL to "White",
                    ).forEach { (argb, label) ->
                        FilterChip(
                            selected = style.strokeColorArgb == argb,
                            onClick = { onUpdateStyle { it.copy(strokeColorArgb = argb) } },
                            leadingIcon = { ColorSwatchCircle(colorArgb = argb) },
                            label = { Text(label) },
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Drop Shadow", style = MaterialTheme.typography.bodyLarge)
                Switch(
                    checked = style.shadowEnabled,
                    onCheckedChange = { onUpdateStyle { s -> s.copy(shadowEnabled = it) } },
                )
            }

            if (isPortrait) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("9:16 Reels / Shorts Safe Zones", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Preview-only guide & safe margins avoiding social overlays.",
                            style = MaterialTheme.typography.labelMedium,
                            color = StudioColors.TextSecondary,
                        )
                    }
                    Switch(
                        checked = style.showSocialSafeZones,
                        onCheckedChange = { onUpdateStyle { s -> s.copy(showSocialSafeZones = it) } },
                    )
                }
            }
        }
    }
}

@Composable
private fun TemplatePreviewCard(
    template: CaptionTemplate,
    previewStyle: CaptionStyle,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val boxColor = when (previewStyle.backgroundMode) {
        CaptionBackgroundMode.NONE -> Color.Transparent
        CaptionBackgroundMode.SOLID_BOX,
        CaptionBackgroundMode.SEMI_TRANSPARENT_BOX,
        CaptionBackgroundMode.ROUNDED_PILL -> Color(previewStyle.backgroundColorArgb.toInt())
    }
    val boxShape = when (previewStyle.backgroundMode) {
        CaptionBackgroundMode.ROUNDED_PILL -> RoundedCornerShape(999.dp)
        else -> RoundedCornerShape(6.dp)
    }
    val fontFam = rememberCaptionComposeFontFamily(previewStyle.fontFamily)
    val weight = if (previewStyle.fontFamily == CaptionFontFamily.SANS_REGULAR) FontWeight.Normal else FontWeight.Bold

    Card(
        modifier = Modifier
            .width(140.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) StudioColors.SurfaceElevated else StudioColors.Background,
        ),
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) StudioColors.Accent else StudioColors.Border,
        ),
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF202938)),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .clip(boxShape)
                        .background(boxColor)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = buildAnnotatedString {
                            append("Cap ")
                            withStyle(
                                SpanStyle(
                                    color = Color(previewStyle.highlightColorArgb.toInt()),
                                    fontWeight = FontWeight.ExtraBold,
                                ),
                            ) {
                                append("Pop")
                            }
                        },
                        style = TextStyle(
                            color = Color(previewStyle.textColorArgb.toInt()),
                            fontFamily = fontFam,
                            fontWeight = weight,
                            fontSize = 13.sp,
                            shadow = if (previewStyle.shadowEnabled) {
                                Shadow(color = Color.Black, blurRadius = 4f)
                            } else {
                                null
                            },
                        ),
                        maxLines = 1,
                    )
                }
                if (selected) {
                    Icon(
                        imageVector = Icons.Outlined.Check,
                        contentDescription = "Selected template",
                        tint = StudioColors.Accent,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp)
                            .size(14.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = template.displayName,
                style = MaterialTheme.typography.labelLarge,
                color = StudioColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = template.subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = StudioColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun buildHighlightedDisplayString(
    words: List<String>,
    highlightedIndices: Set<Int>,
    highlightColor: Color,
) = buildAnnotatedString {
    words.forEachIndexed { idx, word ->
        if (idx > 0) append(' ')
        if (idx in highlightedIndices) {
            withStyle(SpanStyle(color = highlightColor, fontWeight = FontWeight.Bold)) {
                append(word)
            }
        } else {
            append(word)
        }
    }
}

@Composable
private fun FindReplaceDialog(
    onDismiss: () -> Unit,
    onApply: (String, String, Boolean) -> Unit,
) {
    var findText by remember { mutableStateOf("") }
    var replaceText by remember { mutableStateOf("") }
    var ignoreCase by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = StudioColors.Surface,
        title = { Text("Global Find & Replace") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = findText,
                    onValueChange = { findText = it },
                    label = { Text("Find") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = replaceText,
                    onValueChange = { replaceText = it },
                    label = { Text("Replace with") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = ignoreCase, onCheckedChange = { ignoreCase = it })
                    Text("Case-insensitive")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onApply(findText, replaceText, ignoreCase) },
                enabled = findText.isNotEmpty(),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text("Replace All")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) { Text("Cancel") }
        },
    )
}

@kotlin.OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun TranslateCaptionsSheet(
    initialLanguageCode: String?,
    initialMode: TranslationMode,
    cueCount: Int,
    isTranslating: Boolean,
    progress: Pair<Int, Int>?,
    errorMessage: String?,
    canOpenProvider: Boolean,
    onDismiss: () -> Unit,
    onCancelTranslation: () -> Unit,
    onTranslate: (TranslationLanguage, TranslationMode) -> Unit,
    onOpenProvider: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedLang by remember(initialLanguageCode) {
        mutableStateOf(TranslationLanguage.fromCode(initialLanguageCode) ?: TranslationLanguage.SPANISH)
    }
    var selectedMode by remember(initialMode) { mutableStateOf(initialMode) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = StudioColors.Surface,
        contentColor = StudioColors.TextPrimary,
    ) {
        EnforceDarkSheetSystemBars()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Outlined.Translate,
                    contentDescription = null,
                    tint = StudioColors.Accent,
                    modifier = Modifier.size(24.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Translate Captions Offline",
                        style = MaterialTheme.typography.titleLarge,
                        color = StudioColors.TextPrimary,
                    )
                    Text(
                        text = "Translates $cueCount cues locally via UOAI on 127.0.0.1:8765. Undo supported.",
                        style = MaterialTheme.typography.labelMedium,
                        color = StudioColors.TextSecondary,
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Target Language",
                    style = MaterialTheme.typography.titleMedium,
                    color = StudioColors.TextPrimary,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    TranslationLanguage.entries.forEach { lang ->
                        FilterChip(
                            selected = selectedLang == lang,
                            enabled = !isTranslating,
                            onClick = { selectedLang = lang },
                            label = {
                                val labelText = if (lang.displayName == lang.nativeLabel) {
                                    lang.displayName
                                } else {
                                    "${lang.displayName} (${lang.nativeLabel})"
                                }
                                Text(labelText, maxLines = 1)
                            },
                        )
                    }
                }

                Text(
                    text = "Subtitle Output Mode",
                    style = MaterialTheme.typography.titleMedium,
                    color = StudioColors.TextPrimary,
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TranslationMode.entries.forEach { mode ->
                        val isSel = selectedMode == mode
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !isTranslating) { selectedMode = mode },
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSel) StudioColors.SurfaceElevated else StudioColors.Background,
                            border = BorderStroke(1.dp, if (isSel) StudioColors.Accent else StudioColors.Border),
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = mode.displayName,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = if (isSel) StudioColors.Accent else StudioColors.TextPrimary,
                                )
                                Text(
                                    text = mode.description,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = StudioColors.TextSecondary,
                                )
                            }
                        }
                    }
                }
            }

            if (isTranslating) {
                val done = progress?.first ?: 0
                val total = (progress?.second ?: 1).coerceAtLeast(1)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Translating batch ${minOf(done + 1, total)} of $total locally...",
                        style = MaterialTheme.typography.labelLarge,
                        color = StudioColors.Accent,
                    )
                    if (done <= 0) {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp)),
                            color = StudioColors.Accent,
                            trackColor = StudioColors.SurfaceElevated,
                        )
                    } else {
                        LinearProgressIndicator(
                            progress = { (done.toFloat() / total.toFloat()).coerceIn(0.05f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp)),
                            color = StudioColors.Accent,
                            trackColor = StudioColors.SurfaceElevated,
                        )
                    }
                    Text(
                        text = "Runs locally on-device. Tap Stop anytime to cancel.",
                        style = MaterialTheme.typography.labelSmall,
                        color = StudioColors.TextSecondary,
                    )
                }
            }

            errorMessage?.let { err ->
                Surface(
                    color = StudioColors.CoralContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodyMedium,
                            color = StudioColors.OnCoralContainer,
                        )
                        if (canOpenProvider) {
                            OutlinedButton(
                                onClick = onOpenProvider,
                                enabled = !isTranslating,
                                border = BorderStroke(1.dp, StudioColors.OnCoralContainer.copy(alpha = 0.5f)),
                            ) {
                                Text("Open UOAI", color = StudioColors.OnCoralContainer)
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = if (isTranslating) onCancelTranslation else onDismiss,
                    enabled = true,
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp),
                ) {
                    Text(if (isTranslating) "Stop" else "Cancel")
                }
                Button(
                    onClick = { onTranslate(selectedLang, selectedMode) },
                    enabled = !isTranslating && cueCount > 0,
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp),
                ) {
                    if (isTranslating) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(if (isTranslating) "Translating..." else "Translate")
                }
            }
        }
    }
}
