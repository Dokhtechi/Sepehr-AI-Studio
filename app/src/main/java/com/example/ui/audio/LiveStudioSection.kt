package com.example.ui.audio

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.example.data.audio.LiveDiagEventType
import com.example.domain.model.AvailabilityStatus
import com.example.domain.model.LiveConnectionState
import com.example.domain.model.LiveInteractionMode
import com.example.domain.model.LiveLanguageMode
import com.example.domain.model.LiveTranscriptEntry
import com.example.domain.model.LiveTranscriptSpeaker
import com.example.domain.model.OfficialAudioLanguages
import com.example.domain.model.OfficialVoiceCatalog
import com.example.domain.model.VadState
import com.example.ui.components.MetricPill
import com.example.ui.i18n.AudioStudioStrings
import com.example.ui.theme.JetBrainsMonoFontFamily
import kotlin.math.roundToInt

@Composable
fun LiveStudioSection(
    uiState: AudioStudioUiState,
    strings: AudioStudioStrings,
    viewModel: AudioStudioViewModel
) {
    val context = LocalContext.current
    val snap = uiState.liveSnapshot
    val isConnected = snap.connectionState == LiveConnectionState.CONNECTED
    val isConnecting = snap.connectionState == LiveConnectionState.CONNECTING ||
        snap.connectionState == LiveConnectionState.RECONNECTING

    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var permissionDeniedOnce by rememberSaveable { mutableStateOf(false) }
    var showVadControls by rememberSaveable { mutableStateOf(false) }
    var showDiagnosticsPanel by rememberSaveable { mutableStateOf(false) }
    var liveFollowUpText by rememberSaveable { mutableStateOf("") }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission = granted
        if (granted) {
            permissionDeniedOnce = false
            viewModel.startLiveSession(resume = false)
        } else {
            permissionDeniedOnce = true
        }
    }

    fun requestOrStartLive(resume: Boolean) {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        hasMicPermission = granted
        if (granted) {
            viewModel.startLiveSession(resume = resume)
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    // Privacy & hardware safety: immediately stop microphone capture when app backgrounds or user leaves Live screen
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        viewModel.stopLiveSession()
    }
    DisposableEffect(Unit) {
        onDispose {
            viewModel.stopLiveSession()
        }
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Permission rationale banner if needed
            if (!hasMicPermission) {
                item(key = "mic_permission_card") {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = strings.micPermissionTitle,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (permissionDeniedOnce) {
                                    strings.micPermissionDeniedNotice
                                } else {
                                    strings.micPermissionRationale
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Button(
                                onClick = { micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("grant_mic_permission_button")
                            ) {
                                Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(8.dp))
                                Text(strings.micPermissionGrant)
                            }
                        }
                    }
                }
            }

            // Hero live console card (status, timer, dual waveforms, call/mute/barge-in buttons)
            item(key = "live_console") {
                val statusColor = when (snap.connectionState) {
                    LiveConnectionState.CONNECTED -> MaterialTheme.colorScheme.primary
                    LiveConnectionState.CONNECTING, LiveConnectionState.RECONNECTING -> MaterialTheme.colorScheme.tertiary
                    LiveConnectionState.ERROR -> MaterialTheme.colorScheme.error
                    LiveConnectionState.DISCONNECTED -> MaterialTheme.colorScheme.outline
                }

                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, statusColor.copy(alpha = 0.5f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // Connection status + Duration timer + VAD pill
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                MetricPill(
                                    label = strings.connectionLabel(snap.connectionState),
                                    accent = statusColor
                                )
                                if (isConnected) {
                                    val vadAccent = when (snap.vadState) {
                                        VadState.SPEAKING, VadState.SPEECH_STARTED -> MaterialTheme.colorScheme.secondary
                                        else -> MaterialTheme.colorScheme.outline
                                    }
                                    MetricPill(
                                        label = strings.vadStateLabel(snap.vadState),
                                        accent = vadAccent
                                    )
                                }
                            }

                            Text(
                                text = formatSecondsTimer(snap.durationSeconds),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.testTag("live_duration_timer")
                            )
                        }

                        // Hardware AEC / AudioMode / Half-Duplex TX status pills while connected
                        if (isConnected) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                MetricPill(
                                    label = "AEC: ${if (snap.aecActive) "ON" else "OFF"} · ${snap.audioModeLabel}",
                                    accent = if (snap.aecActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
                                )
                                if (snap.micTransmissionPausedForModel) {
                                    MetricPill(
                                        label = strings.liveMicPausedForModelBadge,
                                        accent = MaterialTheme.colorScheme.secondary
                                    )
                                }
                            }
                        }

                        // Dual live audio waveforms (Input mic + Output AI voice)
                        WaveformVisualizerCard(
                            label = strings.inputWaveformLabel,
                            bars = snap.inputWaveBars,
                            activeColor = MaterialTheme.colorScheme.primary,
                            active = isConnected && !snap.muted && !snap.micTransmissionPausedForModel
                        )
                        WaveformVisualizerCard(
                            label = strings.outputWaveformLabel,
                            bars = snap.outputWaveBars,
                            activeColor = MaterialTheme.colorScheme.tertiary,
                            active = isConnected && snap.modelSpeaking
                        )

                        // Primary Call / Mute / Interrupt action row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = {
                                    if (isConnected || isConnecting) {
                                        viewModel.stopLiveSession()
                                    } else {
                                        requestOrStartLive(resume = false)
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(54.dp)
                                    .testTag("live_start_stop_button"),
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isConnected || isConnecting) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    }
                                )
                            ) {
                                if (isConnecting) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onError
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (isConnected) Icons.Rounded.CallEnd else Icons.Rounded.Call,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Spacer(Modifier.size(8.dp))
                                Text(
                                    text = if (isConnected || isConnecting) strings.endLiveCall else strings.startLiveCall,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }

                            FilledTonalButton(
                                onClick = { viewModel.toggleLiveMute() },
                                enabled = isConnected,
                                modifier = Modifier
                                    .height(54.dp)
                                    .testTag("live_mute_button"),
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                Icon(
                                    imageVector = if (snap.muted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                                    contentDescription = if (snap.muted) strings.unmuteMic else strings.muteMic,
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            FilledTonalButton(
                                onClick = { viewModel.interruptLiveModel() },
                                enabled = isConnected && snap.interactionMode != LiveInteractionMode.SERVER_NO_INTERRUPT,
                                modifier = Modifier
                                    .height(54.dp)
                                    .testTag("live_interrupt_button"),
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PanTool,
                                    contentDescription = strings.interruptAi,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        // Reconnect with resumption handle if server sent GoAway or previous call ended
                        if (!isConnected && !isConnecting && snap.transcript.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { requestOrStartLive(resume = true) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("live_reconnect_button")
                                ) {
                                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.size(6.dp))
                                    Text(strings.reconnectLiveCall)
                                }

                                FilledTonalButton(
                                    onClick = { viewModel.saveLiveSessionToHistory(strings.savedSuccess) },
                                    enabled = !uiState.savingLiveSession,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("live_save_history_button")
                                ) {
                                    Icon(Icons.Rounded.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.size(6.dp))
                                    Text(strings.saveLiveSession)
                                }
                            }
                        }

                        if (!snap.serverNotice.isNullOrBlank()) {
                            Surface(
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = snap.serverNotice,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }

                        if (!snap.errorMessage.isNullOrBlank()) {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = snap.errorMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Model / Voice / Language configuration card
            item(key = "live_selectors") {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val selectedModelSpec = uiState.liveModels.firstOrNull {
                            it.apiModelId == uiState.selectedLiveModelId
                        }
                        SelectorDropdownRow(
                            label = strings.modelLabel,
                            selectedLabel = selectedModelSpec?.let {
                                "${it.localizedName(strings.isPersian)} (${it.apiModelId})"
                            } ?: uiState.selectedLiveModelId,
                            options = uiState.liveModels.map {
                                it.apiModelId to "${it.localizedName(strings.isPersian)} · ${it.apiModelId}"
                            },
                            enabled = !isConnected && !isConnecting,
                            testTag = "live_model_selector",
                            onSelect = viewModel::selectLiveModel
                        )

                        // Explicit separation between Model Stability (GA) and Firebase AI Logic Live SDK Preview
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val isModelStable = selectedModelSpec == null ||
                                    selectedModelSpec.availability == AvailabilityStatus.AVAILABLE_NOW
                                MetricPill(
                                    label = if (isModelStable) strings.liveModelStableBadge else strings.liveModelPreviewBadge,
                                    accent = if (isModelStable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
                                )
                                MetricPill(
                                    label = strings.liveSdkPreviewBadge,
                                    accent = MaterialTheme.colorScheme.secondary
                                )
                            }
                            Text(
                                text = strings.liveStatusSeparationHint,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(modifier = Modifier.weight(1f)) {
                                SelectorDropdownRow(
                                    label = strings.voiceLabel,
                                    selectedLabel = uiState.selectedLiveVoice,
                                    options = OfficialVoiceCatalog.voices.map { v ->
                                        v.name to "${v.name} — ${if (strings.isPersian) v.traitFa else v.traitEn}"
                                    },
                                    enabled = !isConnected && !isConnecting,
                                    testTag = "live_voice_selector",
                                    onSelect = viewModel::selectLiveVoice
                                )
                            }

                            Box(modifier = Modifier.weight(1f)) {
                                val currentLang = OfficialAudioLanguages.find(uiState.selectedLiveLanguage)
                                SelectorDropdownRow(
                                    label = strings.languageLabel,
                                    selectedLabel = if (strings.isPersian) currentLang.labelFa else currentLang.labelEn,
                                    options = OfficialAudioLanguages.supported.map { lang ->
                                        lang.code to if (strings.isPersian) lang.labelFa else lang.labelEn
                                    },
                                    enabled = !isConnected && !isConnecting,
                                    testTag = "live_language_selector",
                                    onSelect = viewModel::selectLiveLanguage
                                )
                            }
                        }

                        // Dedicated Live Language Mode selector (Auto Persian-First default / Persian / English)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = strings.liveLanguageModeLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(
                                    LiveLanguageMode.AUTO_PERSIAN_FIRST to strings.liveModeAutoPersianFirst,
                                    LiveLanguageMode.PERSIAN to strings.liveModePersian,
                                    LiveLanguageMode.ENGLISH to strings.liveModeEnglish
                                ).forEach { (mode, label) ->
                                    FilterChip(
                                        selected = uiState.selectedLiveLanguageMode == mode,
                                        enabled = !isConnected && !isConnecting,
                                        onClick = { viewModel.selectLiveLanguageMode(mode) },
                                        label = {
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelSmall,
                                                maxLines = 1
                                            )
                                        },
                                        modifier = Modifier
                                            .weight(if (mode == LiveLanguageMode.AUTO_PERSIAN_FIRST) 1.35f else 1f)
                                            .testTag("live_lang_mode_${mode.name.lowercase()}")
                                    )
                                }
                            }
                        }

                        // Independent Live Audio & Barge-In Diagnostic Mode selector (Phase 3.6 Stages 4 & 5)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = strings.liveInteractionModeLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(
                                    LiveInteractionMode.FULL_DUPLEX_AEC to strings.liveModeFullDuplexAec,
                                    LiveInteractionMode.HALF_DUPLEX_NO_BARGE_IN to strings.liveModeHalfDuplexNoBargeIn,
                                    LiveInteractionMode.SERVER_NO_INTERRUPT to strings.liveModeServerNoInterrupt
                                ).forEach { (mode, label) ->
                                    FilterChip(
                                        selected = uiState.selectedLiveInteractionMode == mode,
                                        enabled = !isConnected && !isConnecting,
                                        onClick = { viewModel.selectLiveInteractionMode(mode) },
                                        label = {
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelMedium,
                                                maxLines = 1
                                            )
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("live_interaction_mode_${mode.name.lowercase()}")
                                    )
                                }
                            }
                            val modeHint = when (uiState.selectedLiveInteractionMode) {
                                LiveInteractionMode.FULL_DUPLEX_AEC -> strings.liveModeFullDuplexHint
                                LiveInteractionMode.HALF_DUPLEX_NO_BARGE_IN -> strings.liveModeHalfDuplexHint
                                LiveInteractionMode.SERVER_NO_INTERRUPT -> strings.liveModeServerNoInterruptHint
                            }
                            Text(
                                text = modeHint,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        // Collapsible VAD controls + Cloud Audio Toggle
                        Surface(
                            onClick = { showVadControls = !showVadControls },
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("live_vad_toggle_panel")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Text(
                                        text = strings.vadSectionTitle,
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                }
                                Icon(
                                    imageVector = if (showVadControls) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = null
                                )
                            }
                        }

                        if (showVadControls) {
                            val vad = uiState.vadSettings
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                SwitchRow(
                                    title = strings.vadEnabledLabel,
                                    checked = vad.enabled,
                                    onCheckedChange = { enabled ->
                                        viewModel.updateVadSettings { it.copy(enabled = enabled) }
                                    }
                                )
                                Text(
                                    text = "${strings.vadSensitivityLabel}: ${(vad.sensitivity * 100).roundToInt()}%",
                                    style = MaterialTheme.typography.labelMedium
                                )
                                Slider(
                                    value = vad.sensitivity,
                                    onValueChange = { v ->
                                        viewModel.updateVadSettings { it.copy(sensitivity = v) }
                                    },
                                    valueRange = 0.1f..0.95f,
                                    modifier = Modifier.testTag("vad_sensitivity_slider")
                                )
                                Text(
                                    text = "${strings.vadHangoverLabel}: ${vad.silenceHangoverMs} ms",
                                    style = MaterialTheme.typography.labelMedium
                                )
                                Slider(
                                    value = vad.silenceHangoverMs.toFloat().coerceIn(600f, 3000f),
                                    onValueChange = { ms ->
                                        viewModel.updateVadSettings { it.copy(silenceHangoverMs = ms.toLong()) }
                                    },
                                    valueRange = 600f..3000f
                                )
                                SwitchRow(
                                    title = strings.vadBargeInLabel,
                                    checked = vad.bargeInEnabled,
                                    onCheckedChange = { barge ->
                                        viewModel.updateVadSettings { it.copy(bargeInEnabled = barge) }
                                    }
                                )
                                SwitchRow(
                                    title = strings.cloudBackupToggle,
                                    subtitle = if (uiState.isCloudAudioStorageEnabled) {
                                        strings.cloudBackupHint
                                    } else {
                                        strings.cloudBackupDisabledHint
                                    },
                                    checked = uiState.isCloudAudioStorageEnabled && uiState.liveSaveAudioToCloud,
                                    enabled = uiState.isCloudAudioStorageEnabled,
                                    onCheckedChange = viewModel::setLiveSaveAudioToCloud
                                )
                            }
                        }

                        // Collapsible Live Diagnostic Log panel (Phase 3.6 Stage 2)
                        val diagEvents = uiState.liveDiagnosticEvents
                        val interruptCount = diagEvents.count {
                            it.eventType == LiveDiagEventType.INTERRUPTED ||
                                it.eventType == LiveDiagEventType.SERVER_BARGE_IN ||
                                it.eventType == LiveDiagEventType.LOCAL_BARGE_IN
                        }
                        Surface(
                            onClick = { showDiagnosticsPanel = !showDiagnosticsPanel },
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("live_diag_toggle_panel")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Rounded.BugReport, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Text(
                                        text = "${strings.liveDiagPanelTitle} (${diagEvents.size} · Int:$interruptCount)",
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                }
                                Icon(
                                    imageVector = if (showDiagnosticsPanel) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = null
                                )
                            }
                        }

                        if (showDiagnosticsPanel) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            val report = viewModel.exportLiveDiagnosticReport()
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                            cm?.setPrimaryClip(ClipData.newPlainText("Gemini Live Diagnostics", report))
                                            Toast.makeText(context, strings.liveDiagCopied, Toast.LENGTH_SHORT).show()
                                        },
                                        enabled = diagEvents.isNotEmpty(),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("live_diag_copy_button")
                                    ) {
                                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.size(6.dp))
                                        Text(strings.liveDiagCopyLog)
                                    }
                                    OutlinedButton(
                                        onClick = viewModel::clearLiveDiagnosticLogs,
                                        enabled = diagEvents.isNotEmpty(),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("live_diag_clear_button")
                                    ) {
                                        Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.size(6.dp))
                                        Text(strings.liveDiagClearLog)
                                    }
                                }

                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    if (diagEvents.isEmpty()) {
                                        Text(
                                            text = strings.liveDiagEmpty,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(10.dp)
                                        )
                                    } else {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            diagEvents.takeLast(25).reversed().forEach { ev ->
                                                val lineColor = when (ev.eventType) {
                                                    LiveDiagEventType.INTERRUPTED,
                                                    LiveDiagEventType.SERVER_BARGE_IN,
                                                    LiveDiagEventType.LOCAL_BARGE_IN,
                                                    LiveDiagEventType.EXCEPTION -> MaterialTheme.colorScheme.error
                                                    LiveDiagEventType.AUDIO_QUEUE_CLEARED,
                                                    LiveDiagEventType.AUDIO_TRACK_STOPPED -> MaterialTheme.colorScheme.tertiary
                                                    else -> MaterialTheme.colorScheme.onSurface
                                                }
                                                Text(
                                                    text = ev.toCompactLine(),
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontFamily = JetBrainsMonoFontFamily
                                                    ),
                                                    color = lineColor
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

            // Text nudge during active Live call
            if (isConnected) {
                item(key = "live_text_nudge") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = liveFollowUpText,
                            onValueChange = { liveFollowUpText = it },
                            placeholder = { Text(strings.liveTextPromptHint) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = {
                                if (liveFollowUpText.isNotBlank()) {
                                    viewModel.sendLiveTextPrompt(liveFollowUpText)
                                    liveFollowUpText = ""
                                }
                            },
                            modifier = Modifier.testTag("live_send_text_button")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = strings.liveSendPrompt)
                        }
                    }
                }
            }

            // Bidirectional Live Transcript header
            item(key = "transcript_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = strings.liveTranscriptTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (snap.transcript.isNotEmpty()) {
                        IconButton(
                            onClick = viewModel::clearLiveTranscript,
                            modifier = Modifier.testTag("live_clear_transcript_button")
                        ) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = strings.clearTranscript)
                        }
                    }
                }
            }

            if (snap.transcript.isEmpty()) {
                item(key = "transcript_empty") {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = strings.liveTranscriptEmpty,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                items(snap.transcript, key = { it.id }) { turn ->
                    LiveTranscriptBubble(entry = turn, strings = strings)
                }
            }
        }
    }
}

@Composable
private fun WaveformVisualizerCard(
    label: String,
    bars: List<Float>,
    activeColor: Color,
    active: Boolean
) {
    val idleColor = MaterialTheme.colorScheme.outlineVariant
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Surface(
                    shape = CircleShape,
                    color = if (active) activeColor else idleColor,
                    modifier = Modifier.size(8.dp)
                ) {}
            }

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp)
            ) {
                val count = bars.size.coerceAtLeast(1)
                val slotWidth = size.width / count
                val barWidth = (slotWidth * 0.58f).coerceAtLeast(3f)
                val centerY = size.height / 2f

                bars.forEachIndexed { idx, level ->
                    val normalized = if (active) level.coerceIn(0.06f, 1f) else 0.08f
                    val barHeight = (size.height * normalized).coerceAtLeast(4f)
                    val x = idx * slotWidth + (slotWidth - barWidth) / 2f
                    drawRoundRect(
                        color = if (active) activeColor else idleColor,
                        topLeft = Offset(x, centerY - barHeight / 2f),
                        size = Size(barWidth, barHeight),
                        cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveTranscriptBubble(
    entry: LiveTranscriptEntry,
    strings: AudioStudioStrings
) {
    val isUser = entry.speaker == LiveTranscriptSpeaker.USER
    val bgColor = if (isUser) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val fgColor = if (isUser) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = if (isUser) strings.speakerYou else strings.speakerAi,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = fgColor.copy(alpha = 0.8f)
            )
            Text(
                text = entry.text,
                style = MaterialTheme.typography.bodyMedium,
                color = fgColor
            )
        }
    }
}

@Composable
internal fun SelectorDropdownRow(
    label: String,
    selectedLabel: String,
    options: List<Pair<String, String>>,
    enabled: Boolean = true,
    testTag: String,
    onSelect: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Box {
            OutlinedButton(
                onClick = { expanded = true },
                enabled = enabled && options.isNotEmpty(),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag(testTag)
            ) {
                Text(
                    text = selectedLabel,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
                Icon(Icons.Rounded.ExpandMore, contentDescription = null, modifier = Modifier.size(18.dp))
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false }
            ) {
                options.forEach { (id, display) ->
                    DropdownMenuItem(
                        text = { Text(display) },
                        onClick = {
                            onSelect(id)
                            expanded = false
                        }
                    )
                }
            }
        }
    }
}

@Composable
internal fun SwitchRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Switch(checked = checked, enabled = enabled, onCheckedChange = onCheckedChange)
    }
}

internal fun formatSecondsTimer(totalSeconds: Int): String {
    val safe = totalSeconds.coerceAtLeast(0)
    val mins = safe / 60
    val secs = safe % 60
    return "%02d:%02d".format(mins, secs)
}
