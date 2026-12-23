package com.example.ui.audio

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.model.OfficialAudioLanguages
import com.example.domain.model.OfficialVoiceCatalog
import com.example.domain.model.TtsMode
import com.example.domain.model.TtsSpeedOption
import com.example.domain.model.TtsStyleOption
import com.example.domain.model.TtsToneOption
import com.example.ui.i18n.AudioStudioStrings
import com.example.ui.theme.JetBrainsMonoFontFamily

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TtsStudioSection(
    uiState: AudioStudioUiState,
    strings: AudioStudioStrings,
    viewModel: AudioStudioViewModel
) {
    val exportWavLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("audio/wav")
    ) { uri ->
        if (uri != null) {
            viewModel.exportTtsWavToUri(uri, strings.exportedSuccess)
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
            // Mode & Model & Voices card
            item(key = "tts_config_card") {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = uiState.ttsMode == TtsMode.SINGLE_SPEAKER,
                                onClick = { viewModel.selectTtsMode(TtsMode.SINGLE_SPEAKER) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("tts_mode_single"),
                                label = { Text(strings.ttsSingleMode) },
                                leadingIcon = {
                                    Icon(Icons.Rounded.Person, contentDescription = null, modifier = Modifier.size(18.dp))
                                }
                            )
                            FilterChip(
                                selected = uiState.ttsMode == TtsMode.DUAL_DIALOGUE,
                                onClick = { viewModel.selectTtsMode(TtsMode.DUAL_DIALOGUE) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("tts_mode_dialogue"),
                                label = { Text(strings.ttsDialogueMode) },
                                leadingIcon = {
                                    Icon(Icons.Rounded.Groups, contentDescription = null, modifier = Modifier.size(18.dp))
                                }
                            )
                        }

                        SelectorDropdownRow(
                            label = strings.modelLabel,
                            selectedLabel = uiState.ttsModels.firstOrNull {
                                it.apiModelId == uiState.selectedTtsModelId
                            }?.let { "${it.localizedName(strings.isPersian)} (${it.apiModelId})" }
                                ?: uiState.selectedTtsModelId,
                            options = uiState.ttsModels.map {
                                it.apiModelId to "${it.localizedName(strings.isPersian)} · ${it.apiModelId}"
                            },
                            testTag = "tts_model_selector",
                            onSelect = viewModel::selectTtsModel
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(modifier = Modifier.weight(1f)) {
                                SelectorDropdownRow(
                                    label = strings.voiceLabel,
                                    selectedLabel = uiState.ttsPrimaryVoice,
                                    options = OfficialVoiceCatalog.voices.map { v ->
                                        v.name to "${v.name} — ${if (strings.isPersian) v.traitFa else v.traitEn}"
                                    },
                                    testTag = "tts_primary_voice_selector",
                                    onSelect = viewModel::selectTtsPrimaryVoice
                                )
                            }

                            Box(modifier = Modifier.weight(1f)) {
                                val lang = OfficialAudioLanguages.find(uiState.ttsLanguageCode)
                                SelectorDropdownRow(
                                    label = strings.languageLabel,
                                    selectedLabel = if (strings.isPersian) lang.labelFa else lang.labelEn,
                                    options = OfficialAudioLanguages.supported.map { l ->
                                        l.code to if (strings.isPersian) l.labelFa else l.labelEn
                                    },
                                    testTag = "tts_language_selector",
                                    onSelect = viewModel::selectTtsLanguage
                                )
                            }
                        }

                        if (uiState.ttsMode == TtsMode.DUAL_DIALOGUE) {
                            SelectorDropdownRow(
                                label = strings.secondaryVoiceLabel,
                                selectedLabel = uiState.ttsSecondaryVoice,
                                options = OfficialVoiceCatalog.voices.map { v ->
                                    v.name to "${v.name} — ${if (strings.isPersian) v.traitFa else v.traitEn}"
                                },
                                testTag = "tts_secondary_voice_selector",
                                onSelect = viewModel::selectTtsSecondaryVoice
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedTextField(
                                    value = uiState.ttsSpeaker1Name,
                                    onValueChange = viewModel::updateTtsSpeaker1Name,
                                    label = { Text(strings.speaker1Label) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = uiState.ttsSpeaker2Name,
                                    onValueChange = viewModel::updateTtsSpeaker2Name,
                                    label = { Text(strings.speaker2Label) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }

            // Style, Tone, Speed & Script input card
            item(key = "tts_script_card") {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(strings.styleLabel, style = MaterialTheme.typography.labelLarge)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            TtsStyleOption.entries.forEach { style ->
                                FilterChip(
                                    selected = uiState.ttsStyle == style,
                                    onClick = { viewModel.selectTtsStyle(style) },
                                    label = { Text(strings.styleLabel(style)) }
                                )
                            }
                        }

                        Text(strings.toneLabel, style = MaterialTheme.typography.labelLarge)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            TtsToneOption.entries.forEach { tone ->
                                FilterChip(
                                    selected = uiState.ttsTone == tone,
                                    onClick = { viewModel.selectTtsTone(tone) },
                                    label = { Text(strings.toneLabel(tone)) }
                                )
                            }
                        }

                        Text(strings.speedLabel, style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TtsSpeedOption.entries.forEach { speed ->
                                FilterChip(
                                    selected = uiState.ttsSpeed == speed,
                                    onClick = { viewModel.selectTtsSpeed(speed) },
                                    label = { Text(strings.speedLabel(speed)) }
                                )
                            }
                        }

                        if (uiState.ttsMode == TtsMode.DUAL_DIALOGUE) {
                            TextButton(
                                onClick = { viewModel.loadSampleDialogueTemplate(strings.isPersian) },
                                modifier = Modifier.testTag("tts_load_dialogue_template")
                            ) {
                                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(6.dp))
                                Text(strings.insertSampleDialogue)
                            }
                        }

                        OutlinedTextField(
                            value = uiState.ttsText,
                            onValueChange = viewModel::updateTtsText,
                            placeholder = {
                                Text(
                                    if (uiState.ttsMode == TtsMode.DUAL_DIALOGUE) {
                                        strings.ttsScriptHintDialogue
                                    } else {
                                        strings.ttsScriptHintSingle
                                    }
                                )
                            },
                            minLines = 4,
                            maxLines = 8,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("tts_script_input")
                        )

                        SwitchRow(
                            title = strings.cloudBackupToggle,
                            subtitle = if (uiState.isCloudAudioStorageEnabled) {
                                strings.cloudBackupHint
                            } else {
                                strings.cloudBackupDisabledHint
                            },
                            checked = uiState.isCloudAudioStorageEnabled && uiState.ttsSaveAudioToCloud,
                            enabled = uiState.isCloudAudioStorageEnabled,
                            onCheckedChange = viewModel::setTtsSaveAudioToCloud
                        )

                        Button(
                            onClick = { viewModel.generateTtsAudio(strings.savedSuccess) },
                            enabled = uiState.ttsText.isNotBlank() && !uiState.ttsGenerating,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("tts_generate_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            if (uiState.ttsGenerating) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(Modifier.size(8.dp))
                                Text(strings.generatingSpeech)
                            } else {
                                Icon(Icons.Rounded.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.size(8.dp))
                                Text(strings.generateSpeech, fontWeight = FontWeight.SemiBold)
                            }
                        }

                        if (!uiState.ttsError.isNullOrBlank()) {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = uiState.ttsError,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Generated Audio Player + WAV Export & Share card
            val generated = uiState.ttsGeneratedAudio
            if (generated != null) {
                item(key = "tts_player_card") {
                    val pState = uiState.playbackState
                    val isThisSource = pState.activeSourceId == "tts_latest"
                    val isPlaying = isThisSource && pState.playing
                    val durationMs = if (isThisSource && pState.durationMs > 0) {
                        pState.durationMs
                    } else {
                        generated.durationSeconds * 1000
                    }
                    val positionMs = if (isThisSource) pState.positionMs else 0

                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = generated.voiceSummary,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "${generated.modelId} · WAV ${generated.sampleRateHz / 1000} kHz",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = "${formatSecondsTimer(positionMs / 1000)} / ${formatSecondsTimer(durationMs / 1000)}",
                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily)
                                )
                            }

                            if (durationMs > 0) {
                                Slider(
                                    value = positionMs.toFloat().coerceIn(0f, durationMs.toFloat()),
                                    onValueChange = { viewModel.seekPlayback(it.toInt()) },
                                    valueRange = 0f..durationMs.toFloat().coerceAtLeast(1f)
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        viewModel.togglePlayback("tts_latest", generated.localFilePath, null)
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("tts_play_pause_button")
                                ) {
                                    Icon(
                                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.size(6.dp))
                                    Text(if (isPlaying) strings.pauseAudio else strings.playAudio)
                                }

                                FilledTonalButton(
                                    onClick = { exportWavLauncher.launch("gemini_tts_${System.currentTimeMillis()}.wav") },
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("tts_export_wav_button")
                                ) {
                                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.size(6.dp))
                                    Text(strings.saveWav)
                                }

                                OutlinedButton(
                                    onClick = { viewModel.shareTtsWav(strings.shareWav) },
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("tts_share_wav_button")
                                ) {
                                    Icon(Icons.Rounded.Share, contentDescription = strings.shareWav, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
