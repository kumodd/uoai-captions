package com.uoai.captions.feature.diagnostics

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
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.uoai.captions.core.designsystem.FormatUtils
import com.uoai.captions.core.designsystem.StatusPill
import com.uoai.captions.core.designsystem.StudioCard
import com.uoai.captions.core.designsystem.StudioColors
import com.uoai.captions.core.model.UoaiConstants

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsScreen(
    onBack: () -> Unit,
    viewModel: DiagnosticsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snap = state.snapshot
    var showConfirmClearCreds by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refresh()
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

    if (showConfirmClearCreds) {
        AlertDialog(
            onDismissRequest = { showConfirmClearCreds = false },
            containerColor = StudioColors.Surface,
            title = { Text("Clear Local AI Credential?", color = StudioColors.TextPrimary) },
            text = {
                Text(
                    "This removes your cached Keystore authorization token. You will need to re-approve registration in UOAI before generating captions.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = StudioColors.TextSecondary,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.disconnectAndClearCredentials()
                        showConfirmClearCreds = false
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = StudioColors.Coral,
                        contentColor = Color(0xFF1F0607),
                    ),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Text("Clear Token")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showConfirmClearCreds = false },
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
                title = { Text("UOAI Diagnostics & Settings") },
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
                        onClick = { viewModel.refresh() },
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Refresh diagnostics")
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            state.statusMessage?.let { msg ->
                StudioCard(
                    containerColor = StudioColors.AccentContainer,
                    borderColor = StudioColors.Accent.copy(alpha = 0.6f),
                ) {
                    Text(msg, style = MaterialTheme.typography.bodyMedium, color = StudioColors.OnAccentContainer)
                }
            }

            StudioCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Authentication & Client Identity", style = MaterialTheme.typography.titleMedium)
                    if (state.isLoading) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                DiagnosticRow("Provider Package", UoaiConstants.PROVIDER_PACKAGE)
                DiagnosticRow("Endpoint", UoaiConstants.BASE_URL)
                DiagnosticRow("Registration State", if (snap?.isRegistered == true) "Registered (Keystore AES-256-GCM)" else "Not Registered")
                DiagnosticRow("Client ID", snap?.clientId ?: "Assigned on registration")
                DiagnosticRow("Bearer Token", "Protected in Android Keystore (never displayed)")

                Spacer(modifier = Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            viewModel.buildRegistrationIntent().onSuccess { registerLauncher.launch(it) }
                        },
                        enabled = snap?.providerInstalled == true,
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp),
                    ) {
                        Icon(Icons.Outlined.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (snap?.isRegistered == true) "Rotate Token" else "Register")
                    }
                    if (snap?.isRegistered == true) {
                        OutlinedButton(
                            onClick = { showConfirmClearCreds = true },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        ) {
                            Text("Clear")
                        }
                    }
                }
            }

            StudioCard {
                Text("Gemma 4 LLM & Capabilities", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(10.dp))
                DiagnosticRow("Health State", snap?.health?.modelState ?: "Unavailable")
                DiagnosticRow("Active LLM Model", snap?.activeLlmModel?.id ?: "None")
                DiagnosticRow(
                    "Installed Models",
                    snap?.llmModels?.joinToString(", ") { it.id }?.ifBlank { "None" } ?: "None",
                )
                DiagnosticRow("Model Loaded", if (snap?.isLlmReady == true) "Yes" else "No")
                DiagnosticRow(
                    "Context Window",
                    snap?.capabilities?.contextWindowTokens?.let { "$it tokens" } ?: "Unknown",
                )
                DiagnosticRow(
                    "Effective Output Cap",
                    snap?.let { "${it.effectiveMaxOutputTokens(null)} tokens" } ?: "Unknown",
                )
                DiagnosticRow(
                    "Max Chat Request",
                    snap?.capabilities?.maxRequestBytes?.let { FormatUtils.formatFileSize(it.toLong()) } ?: "2.0 MB",
                )
            }

            StudioCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Audio Engines & Routing", style = MaterialTheme.typography.titleMedium)
                    if (state.isMutatingModel) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                val isExternal = snap?.isExternalAudioActive == true
                StatusPill(
                    label = if (isExternal) "External Audio Provider Active" else "Local On-Device Audio Route",
                    dotColor = if (isExternal) StudioColors.Amber else StudioColors.Emerald,
                    containerColor = if (isExternal) StudioColors.AmberContainer else StudioColors.EmeraldContainer,
                    contentColor = if (isExternal) StudioColors.OnAmberContainer else StudioColors.OnEmeraldContainer,
                )
                Spacer(modifier = Modifier.height(10.dp))
                DiagnosticRow("Preferred Provider", snap?.activeAudioProviderName ?: "Unknown")
                DiagnosticRow("Gemma 4 Direct Audio", if (snap?.audioStatus?.gemma4AudioReady == true) "Ready" else "Not Ready")
                DiagnosticRow("Active ASR Model", snap?.audioStatus?.activeModelId?.ifBlank { "None" } ?: "Unknown")
                DiagnosticRow("Queue Depth", "${snap?.audioStatus?.queueDepth ?: 0}")
                DiagnosticRow(
                    "Max Audio Upload",
                    snap?.audioStatus?.maxUploadBytes?.let { FormatUtils.formatFileSize(it) } ?: "25.0 MB",
                )

                val localAsrModels = snap?.audioModels?.filter { it.installed && it.provider in setOf("whisper", "cactus") }.orEmpty()
                if (localAsrModels.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text("Installed Local ASR Engines", style = MaterialTheme.typography.labelLarge, color = StudioColors.TextSecondary)
                    Spacer(modifier = Modifier.height(8.dp))
                    localAsrModels.forEach { m ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(m.name, style = MaterialTheme.typography.bodyMedium, color = StudioColors.TextPrimary)
                                Text(
                                    "${m.provider} · ${if (m.loaded) "Loaded in RAM" else "On disk"}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = StudioColors.TextSecondary,
                                )
                            }
                            if (!m.loaded) {
                                OutlinedButton(
                                    onClick = { viewModel.loadAsrModel(m.profile.ifBlank { m.id }) },
                                    enabled = !state.isMutatingModel,
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                ) {
                                    Text("Load")
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { viewModel.unloadAsrModels() },
                        enabled = !state.isMutatingModel,
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text("Unload Local Whisper / Cactus Models")
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        viewModel.buildOpenProviderIntent()?.let { runCatching { context.startActivity(it) } }
                    },
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Open Universal Offline AI Provider")
                }
            }

            StudioCard {
                Text("Temporary Storage & Cache", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(8.dp))
                DiagnosticRow("Temporary Cache Used", FormatUtils.formatFileSize(state.cacheBytes))
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { viewModel.clearTemporaryCache() },
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(Icons.Outlined.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Clear Temporary Cache")
                }
            }

            StudioCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Lock, contentDescription = null, tint = StudioColors.Emerald)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Privacy Guarantee", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "UOAI Captions bundles zero AI models, zero analytics, zero ads, and makes zero external network requests. Its INTERNET permission is strictly restricted by Android network_security_config and transport checks to the local loopback interface (127.0.0.1:8765).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = StudioColors.TextSecondary,
                )
            }
        }
    }
}

@Composable
private fun DiagnosticRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = StudioColors.TextSecondary,
            modifier = Modifier.weight(0.44f),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = StudioColors.TextPrimary,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.56f),
        )
    }
}
