package com.uoai.captions.feature.preflight

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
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
import com.uoai.captions.core.model.ProviderReadinessStatus
import com.uoai.captions.core.model.TranslationLanguage
import com.uoai.captions.core.model.TranslationMode
import com.uoai.captions.core.model.UoaiConstants

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PreflightScreen(
    onBack: () -> Unit,
    onStartProcessing: (String) -> Unit,
    viewModel: PreflightViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var showMoreLanguagesMenu by remember { mutableStateOf(false) }
    var showMoreTranslationMenu by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshProviderOnly()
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

    LaunchedEffect(state.createdProjectIdForNavigation) {
        val pid = state.createdProjectIdForNavigation ?: return@LaunchedEffect
        viewModel.consumeNavigation()
        onStartProcessing(pid)
    }

    if (state.showExternalAudioConsentDialog) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissExternalConsentDialog() },
            containerColor = StudioColors.Surface,
            icon = {
                Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = StudioColors.Amber)
            },
            title = { Text("External Audio Provider Active", color = StudioColors.TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = UoaiConstants.EXTERNAL_AUDIO_WARNING_TEXT,
                        style = MaterialTheme.typography.bodyMedium,
                        color = StudioColors.TextPrimary,
                    )
                    Text(
                        text = "Active route: ${state.activeExternalProviderName}",
                        style = MaterialTheme.typography.labelMedium,
                        color = StudioColors.Amber,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.confirmExternalConsentAndStart() },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Text("Continue Externally")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        onClick = { viewModel.dismissExternalConsentDialog() },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text("Cancel")
                    }
                    OutlinedButton(
                        onClick = {
                            viewModel.dismissExternalConsentDialog()
                            viewModel.buildOpenProviderIntent()?.let { runCatching { context.startActivity(it) } }
                        },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text("Open UOAI")
                    }
                }
            },
        )
    }

    Scaffold(
        containerColor = StudioColors.Background,
        topBar = {
            TopAppBar(
                title = { Text("Video Preflight") },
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
                        onClick = { viewModel.loadPreflight() },
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Re-check preflight")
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
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(StudioColors.Surface)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                state.disabledReason?.let { reason ->
                    Text(
                        text = reason,
                        style = MaterialTheme.typography.labelMedium,
                        color = StudioColors.Amber,
                    )
                }
                Button(
                    onClick = { viewModel.onGenerateClicked() },
                    enabled = state.canGenerate,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp),
                ) {
                    Icon(Icons.Outlined.AutoAwesome, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Generate Captions")
                }
            }
        },
    ) { padding ->
        if (state.isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = StudioColors.Accent)
                    Spacer(modifier = Modifier.height(12.dp))
                    Text("Inspecting video metadata & UOAI readiness...", color = StudioColors.TextSecondary)
                }
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            state.mediaError?.let { err ->
                ErrorRecoveryCard(
                    error = err,
                    onPrimaryAction = onBack,
                )
            }

            state.registrationError?.let { regErr ->
                ErrorRecoveryCard(
                    error = regErr,
                    onPrimaryAction = {
                        viewModel.buildRegistrationIntent().onSuccess { registerLauncher.launch(it) }
                    },
                )
            }

            state.metadata?.let { meta ->
                StudioCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(width = 96.dp, height = 72.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(StudioColors.SurfaceElevated),
                            contentAlignment = Alignment.Center,
                        ) {
                            AsyncThumbnailImage(
                                thumbnailPath = meta.thumbnailPath,
                                contentDescription = "Selected video thumbnail",
                            ) {
                                Icon(Icons.Outlined.GraphicEq, contentDescription = null, tint = StudioColors.Accent)
                            }
                        }
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = meta.fileName,
                                style = MaterialTheme.typography.titleMedium,
                                color = StudioColors.TextPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "${FormatUtils.formatDuration(meta.durationMs)} · ${meta.effectiveWidthPx}×${meta.effectiveHeightPx} (${meta.aspectRatio.displayLabel})",
                                style = MaterialTheme.typography.bodyMedium,
                                color = StudioColors.TextSecondary,
                            )
                            Text(
                                text = "${FormatUtils.formatFileSize(meta.fileSizeBytes)} · Audio: ${meta.audioCodec ?: "Detected"}",
                                style = MaterialTheme.typography.labelMedium,
                                color = StudioColors.TextSecondary,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusPill(
                            label = "Audio Track Ready",
                            dotColor = StudioColors.Emerald,
                            containerColor = StudioColors.EmeraldContainer,
                            contentColor = StudioColors.OnEmeraldContainer,
                        )
                        StatusPill(
                            label = "Free: ${FormatUtils.formatFileSize(meta.availableStorageBytes)}",
                            dotColor = if (meta.hasSufficientStorage) StudioColors.Emerald else StudioColors.Coral,
                            containerColor = if (meta.hasSufficientStorage) StudioColors.EmeraldContainer else StudioColors.CoralContainer,
                            contentColor = if (meta.hasSufficientStorage) StudioColors.OnEmeraldContainer else StudioColors.OnCoralContainer,
                        )
                    }
                }
            }

            state.providerSnapshot?.let { snap ->
                val isExternalSelected = snap.isProviderExternal(state.selectedProviderId)
                StudioCard(
                    containerColor = if (isExternalSelected) StudioColors.AmberContainer else StudioColors.Surface,
                    borderColor = if (isExternalSelected) StudioColors.Amber.copy(alpha = 0.6f) else StudioColors.Border,
                ) {
                    Text(
                        text = "AI Processing Route",
                        style = MaterialTheme.typography.titleMedium,
                        color = StudioColors.TextPrimary,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = if (isExternalSelected) UoaiConstants.EXTERNAL_AUDIO_WARNING_TEXT else snap.statusDetail,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (isExternalSelected) StudioColors.OnAmberContainer else StudioColors.TextSecondary,
                    )
                    if (!snap.canRunTranscription) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (snap.readinessStatus == ProviderReadinessStatus.REGISTRATION_REQUIRED) {
                                Button(
                                    onClick = {
                                        viewModel.buildRegistrationIntent().onSuccess { registerLauncher.launch(it) }
                                    },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                ) {
                                    Icon(Icons.Outlined.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Connect Local AI")
                                }
                            } else {
                                OutlinedButton(
                                    onClick = {
                                        viewModel.buildOpenProviderIntent()?.let { runCatching { context.startActivity(it) } }
                                    },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                ) {
                                    Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Open UOAI")
                                }
                            }
                            OutlinedButton(
                                onClick = { viewModel.refreshProviderOnly() },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            ) {
                                Text("Retry")
                            }
                        }
                    }
                }

                // P1: ASR Engine + Specific Installed Model Selector
                StudioCard {
                    Text(
                        text = "Speech Recognition Engine",
                        style = MaterialTheme.typography.titleMedium,
                        color = StudioColors.TextPrimary,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = state.selectedProviderId == "auto",
                            onClick = { viewModel.selectProvider("auto", "auto") },
                            label = { Text("Auto (${snap.activeAudioProviderName ?: "Preferred"})") },
                        )
                        snap.audioProviders.filter { it.enabled }.forEach { provider ->
                            val hasInstalledModel = snap.audioModels.any { it.provider == provider.id && it.installed }
                            if (provider.ready || hasInstalledModel) {
                                val tag = when {
                                    provider.isExternal -> " (External)"
                                    !provider.ready -> " (Unloaded)"
                                    else -> ""
                                }
                                FilterChip(
                                    selected = state.selectedProviderId == provider.id,
                                    onClick = { viewModel.selectProvider(provider.id, provider.defaultModel ?: "auto") },
                                    label = { Text("${provider.name}$tag") },
                                )
                            }
                        }
                    }

                    // Show specific installed models under the chosen provider (e.g. whisper-tiny/base/small, akshar-v4/shruti-hi)
                    val matchingInstalledModels = remember(snap.audioModels, state.selectedProviderId) {
                        if (state.selectedProviderId == "auto") {
                            emptyList()
                        } else {
                            snap.audioModels.filter { it.provider == state.selectedProviderId && it.installed }
                        }
                    }
                    if (matchingInstalledModels.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Installed Models",
                            style = MaterialTheme.typography.labelLarge,
                            color = StudioColors.TextSecondary,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            matchingInstalledModels.forEach { m ->
                                val statusSuffix = if (m.loaded) " · Loaded" else ""
                                FilterChip(
                                    selected = state.selectedModelId == m.id,
                                    onClick = { viewModel.selectModel(m.id) },
                                    label = { Text("${m.name}$statusSuffix") },
                                )
                            }
                        }
                        val selectedModelObj = matchingInstalledModels.firstOrNull { it.id == state.selectedModelId }
                        if (selectedModelObj != null && !selectedModelObj.loaded && state.selectedProviderId in setOf("whisper", "cactus")) {
                            Spacer(modifier = Modifier.height(6.dp))
                            OutlinedButton(
                                onClick = {
                                    viewModel.preloadSelectedAsrModel(selectedModelObj.profile.ifBlank { selectedModelObj.id })
                                },
                                enabled = !state.isLoadingModel,
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            ) {
                                if (state.isLoadingModel) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    Spacer(modifier = Modifier.width(8.dp))
                                }
                                Text("Load ${selectedModelObj.name} into RAM")
                            }
                        }
                    }

                    state.modelActionMessage?.let { msg ->
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(msg, style = MaterialTheme.typography.labelMedium, color = StudioColors.Accent)
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = "Spoken Language",
                        style = MaterialTheme.typography.titleMedium,
                        color = StudioColors.TextPrimary,
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    val isCactusSelected = state.selectedProviderId == "cactus"
                    val primaryLanguages = listOf(
                        "auto" to "Auto Detect",
                        "en" to "English",
                        "en,hi" to "Hinglish (en,hi)",
                        "hi" to "Hindi",
                    )
                    val extraLanguages = if (isCactusSelected) {
                        emptyList()
                    } else {
                        listOf(
                            "mr" to "Marathi",
                            "ta" to "Tamil",
                            "te" to "Telugu",
                            "bn" to "Bengali",
                            "es" to "Spanish",
                            "fr" to "French",
                        )
                    }
                    val selectedExtraLabel = extraLanguages.firstOrNull { it.first == state.selectedLanguage }?.second

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        primaryLanguages.forEach { (code, label) ->
                            FilterChip(
                                selected = state.selectedLanguage == code,
                                onClick = { viewModel.selectLanguage(code) },
                                label = { Text(label) },
                            )
                        }
                        if (extraLanguages.isNotEmpty()) {
                            Box {
                                FilterChip(
                                    selected = selectedExtraLabel != null,
                                    onClick = { showMoreLanguagesMenu = true },
                                    leadingIcon = {
                                        Icon(Icons.Outlined.Language, contentDescription = null, modifier = Modifier.size(16.dp))
                                    },
                                    label = { Text(selectedExtraLabel ?: "More") },
                                )
                                DropdownMenu(
                                    expanded = showMoreLanguagesMenu,
                                    onDismissRequest = { showMoreLanguagesMenu = false },
                                ) {
                                    extraLanguages.forEach { (code, label) ->
                                        DropdownMenuItem(
                                            text = { Text(label) },
                                            onClick = {
                                                viewModel.selectLanguage(code)
                                                showMoreLanguagesMenu = false
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (state.selectedLanguage in setOf("en,hi", "hi", "auto")) {
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = "Output Script",
                            style = MaterialTheme.typography.titleMedium,
                            color = StudioColors.TextPrimary,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        val scripts = listOf(
                            "canonical" to "Default",
                            "roman" to "Roman Hinglish",
                            "devanagari" to "Devanagari",
                            "both" to "Both",
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            scripts.forEach { (code, label) ->
                                FilterChip(
                                    selected = state.selectedScript == code,
                                    onClick = { viewModel.selectScript(code) },
                                    label = { Text(label) },
                                )
                            }
                        }
                    }
                }

                StudioCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Gemma 4 Context-Aware Refinement",
                                style = MaterialTheme.typography.titleMedium,
                                color = StudioColors.TextPrimary,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = if (snap.isLlmReady) {
                                    "Fixes brand names, people, technical vocabulary & punctuation while anchoring original ASR timestamps."
                                } else {
                                    "Load a Gemma 4 model in UOAI to enable contextual refinement. Raw ASR captions remain available."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = StudioColors.TextSecondary,
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Switch(
                            checked = state.llmRefinementEnabled && snap.isLlmReady,
                            enabled = snap.isLlmReady,
                            onCheckedChange = { viewModel.toggleLlmRefinement(it) },
                        )
                    }
                }

                // Optional AI Caption Translation pass (powered locally by Gemma 4)
                StudioCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Outlined.Translate,
                            contentDescription = null,
                            tint = StudioColors.Accent,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Translate Captions (Optional)",
                            style = MaterialTheme.typography.titleMedium,
                            color = StudioColors.TextPrimary,
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (snap.isLlmReady) {
                            "Transcribe speech cleanly first, then translate captions offline with Gemma 4."
                        } else {
                            "Load a Gemma 4 LLM in UOAI to enable automatic translation (you can also translate later in Editor)."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = StudioColors.TextSecondary,
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    val quickTargetLangs = listOf(
                        TranslationLanguage.ENGLISH,
                        TranslationLanguage.SPANISH,
                        TranslationLanguage.HINDI,
                        TranslationLanguage.HINGLISH,
                        TranslationLanguage.FRENCH,
                    )
                    val extraTargetLangs = TranslationLanguage.entries.filter { it !in quickTargetLangs }
                    val selectedExtraTrans = extraTargetLangs.firstOrNull { it.code == state.selectedTargetLanguageCode }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = state.selectedTargetLanguageCode == null,
                            onClick = { viewModel.selectTargetLanguage(null) },
                            label = { Text("Original Language") },
                        )
                        quickTargetLangs.forEach { lang ->
                            FilterChip(
                                selected = state.selectedTargetLanguageCode == lang.code,
                                enabled = snap.isLlmReady,
                                onClick = { viewModel.selectTargetLanguage(lang.code) },
                                label = { Text(lang.displayName) },
                            )
                        }
                        Box {
                            FilterChip(
                                selected = selectedExtraTrans != null,
                                enabled = snap.isLlmReady,
                                onClick = { showMoreTranslationMenu = true },
                                label = { Text(selectedExtraTrans?.displayName ?: "More Languages") },
                            )
                            DropdownMenu(
                                expanded = showMoreTranslationMenu,
                                onDismissRequest = { showMoreTranslationMenu = false },
                            ) {
                                extraTargetLangs.forEach { lang ->
                                    DropdownMenuItem(
                                        text = { Text("${lang.displayName} (${lang.nativeLabel})") },
                                        onClick = {
                                            viewModel.selectTargetLanguage(lang.code)
                                            showMoreTranslationMenu = false
                                        },
                                    )
                                }
                            }
                        }
                    }

                    if (state.selectedTargetLanguageCode != null && snap.isLlmReady) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TranslationMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = state.selectedTranslationMode == mode,
                                    onClick = { viewModel.selectTranslationMode(mode) },
                                    label = {
                                        Text(
                                            if (mode == TranslationMode.BILINGUAL_STACKED) "Bilingual" else "Translated Only",
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
