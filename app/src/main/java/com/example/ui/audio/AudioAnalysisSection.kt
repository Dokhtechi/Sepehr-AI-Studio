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
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.model.AudioAnalysisTask
import com.example.domain.model.OfficialAudioLanguages
import com.example.ui.i18n.AudioStudioStrings
import com.example.ui.i18n.PlaygroundStrings
import com.example.ui.playground.MarkdownContent
import androidx.compose.runtime.remember

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AudioAnalysisSection(
    uiState: AudioStudioUiState,
    strings: AudioStudioStrings,
    viewModel: AudioStudioViewModel
) {
    val clipboard = LocalClipboardManager.current
    val taskTitle = strings.taskLabel(uiState.selectedAnalysisTask)
    val exportTitle = "${taskTitle} - ${uiState.selectedAudioFile?.displayName ?: "Audio"}"

    val audioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.onAudioFilePicked(uri)
    }

    val saveTxtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            viewModel.exportTextToUri(
                uri = uri,
                title = exportTitle,
                modelId = uiState.selectedAnalysisModelId,
                body = uiState.analysisOutputText,
                asPdf = false,
                successMsg = strings.exportedSuccess
            )
        }
    }

    val savePdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        if (uri != null) {
            viewModel.exportTextToUri(
                uri = uri,
                title = exportTitle,
                modelId = uiState.selectedAnalysisModelId,
                body = uiState.analysisOutputText,
                asPdf = true,
                successMsg = strings.exportedSuccess
            )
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
            // Audio file picker card
            item(key = "audio_picker_card") {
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
                        val file = uiState.selectedAudioFile
                        if (file != null) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.AudioFile,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = file.displayName,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1
                                        )
                                        Text(
                                            text = "${file.mimeType} · ${formatFileSizeKb(file.sizeBytes)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        } else {
                            Text(
                                text = strings.supportedFormatsHint,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        FilledTonalButton(
                            onClick = { audioPickerLauncher.launch(arrayOf("audio/*")) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("pick_audio_file_button")
                        ) {
                            Icon(Icons.Rounded.AudioFile, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(8.dp))
                            Text(if (file == null) strings.pickAudioFile else strings.changeAudioFile)
                        }

                        SelectorDropdownRow(
                            label = strings.modelLabel,
                            selectedLabel = uiState.analysisModels.firstOrNull {
                                it.apiModelId == uiState.selectedAnalysisModelId
                            }?.let { "${it.localizedName(strings.isPersian)} (${it.apiModelId})" }
                                ?: uiState.selectedAnalysisModelId,
                            options = uiState.analysisModels.map {
                                it.apiModelId to "${it.localizedName(strings.isPersian)} · ${it.apiModelId}"
                            },
                            testTag = "audio_analysis_model_selector",
                            onSelect = viewModel::selectAnalysisModel
                        )
                    }
                }
            }

            // 10 Processing Modes selector
            item(key = "analysis_tasks_card") {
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
                        Text(
                            text = strings.selectTaskLabel,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AudioAnalysisTask.entries.forEach { task ->
                                FilterChip(
                                    selected = uiState.selectedAnalysisTask == task,
                                    onClick = { viewModel.selectAnalysisTask(task) },
                                    modifier = Modifier.testTag("audio_task_${task.id}"),
                                    label = { Text(strings.taskLabel(task)) }
                                )
                            }
                        }

                        if (uiState.selectedAnalysisTask.requiresQuestion) {
                            OutlinedTextField(
                                value = uiState.analysisQuestion,
                                onValueChange = viewModel::updateAnalysisQuestion,
                                placeholder = { Text(strings.qaQuestionHint) },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("audio_qa_input")
                            )
                        }

                        if (uiState.selectedAnalysisTask.requiresTargetLanguage) {
                            val currentLang = OfficialAudioLanguages.find(uiState.analysisTargetLanguageCode)
                            SelectorDropdownRow(
                                label = strings.targetLanguageLabel,
                                selectedLabel = if (strings.isPersian) currentLang.labelFa else currentLang.labelEn,
                                options = OfficialAudioLanguages.supported.map { lang ->
                                    lang.code to if (strings.isPersian) lang.labelFa else lang.labelEn
                                },
                                testTag = "audio_translate_lang_selector",
                                onSelect = viewModel::selectAnalysisTargetLanguage
                            )
                        }

                        Button(
                            onClick = {
                                if (uiState.analysisStreaming) {
                                    viewModel.stopAudioAnalysis()
                                } else {
                                    viewModel.runAudioAnalysis(isPersianUi = strings.isPersian)
                                }
                            },
                            enabled = uiState.selectedAudioFile != null || uiState.analysisStreaming,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("run_audio_analysis_button"),
                            colors = if (uiState.analysisStreaming) {
                                ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                            } else {
                                ButtonDefaults.buttonColors()
                            }
                        ) {
                            if (uiState.analysisStreaming) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onError
                                )
                                Spacer(Modifier.size(8.dp))
                                Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(6.dp))
                                Text(strings.stopAnalysis)
                            } else {
                                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(8.dp))
                                Text(strings.runAnalysis)
                            }
                        }

                        if (!uiState.analysisError.isNullOrBlank()) {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = uiState.analysisError,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Analysis Result + TXT/PDF Export & Share
            if (uiState.analysisOutputText.isNotBlank()) {
                item(key = "analysis_output_card") {
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = strings.analysisOutputTitle,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )

                            val playgroundStrings = remember(strings.isPersian) {
                                PlaygroundStrings.forLanguage(strings.isPersian)
                            }
                            MarkdownContent(
                                markdown = uiState.analysisOutputText,
                                strings = playgroundStrings,
                                onCopyCode = { code -> clipboard.setText(AnnotatedString(code)) }
                            )

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { clipboard.setText(AnnotatedString(uiState.analysisOutputText)) },
                                    modifier = Modifier.height(48.dp)
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.size(6.dp))
                                    Text(strings.copyResult)
                                }

                                OutlinedButton(
                                    onClick = { saveTxtLauncher.launch("audio_analysis_${System.currentTimeMillis()}.txt") },
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("export_analysis_txt_button")
                                ) {
                                    Icon(Icons.Rounded.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.size(6.dp))
                                    Text(strings.exportTxt)
                                }

                                OutlinedButton(
                                    onClick = { savePdfLauncher.launch("audio_analysis_${System.currentTimeMillis()}.pdf") },
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("export_analysis_pdf_button")
                                ) {
                                    Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.size(6.dp))
                                    Text(strings.exportPdf)
                                }

                                OutlinedButton(
                                    onClick = {
                                        viewModel.shareTextDocument(
                                            title = exportTitle,
                                            modelId = uiState.selectedAnalysisModelId,
                                            body = uiState.analysisOutputText,
                                            asPdf = true,
                                            chooserTitle = strings.shareResult
                                        )
                                    },
                                    modifier = Modifier.height(48.dp)
                                ) {
                                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.size(6.dp))
                                    Text(strings.shareResult)
                                }

                                FilledTonalButton(
                                    onClick = { viewModel.saveAnalysisToHistory(taskTitle, strings.savedSuccess) },
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("save_analysis_history_button")
                                ) {
                                    Icon(Icons.Rounded.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.size(6.dp))
                                    Text(strings.saveToHistory)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatFileSizeKb(bytes: Long): String = when {
    bytes <= 0L -> "—"
    bytes < 1024L * 1024L -> "${(bytes / 1024L).coerceAtLeast(1L)} KB"
    else -> String.format("%.2f MB", bytes / (1024.0 * 1024.0))
}
