package com.example.ui.audio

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Subject
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.audio.AudioHistoryState
import com.example.domain.model.AudioSessionDoc
import com.example.domain.model.AudioSessionType
import com.example.domain.model.OfficialVoiceCatalog
import com.example.ui.components.MetricPill
import com.example.ui.i18n.AudioStudioStrings
import com.example.ui.theme.JetBrainsMonoFontFamily
import java.io.File

@Composable
fun VoiceLibrarySection(
    uiState: AudioStudioUiState,
    strings: AudioStudioStrings,
    viewModel: AudioStudioViewModel
) {
    val voices = remember(uiState.voiceFavoritesOnly, uiState.voicePreferences) {
        if (uiState.voiceFavoritesOnly) {
            OfficialVoiceCatalog.voices.filter { uiState.voicePreferences[it.name]?.favorite == true }
        } else {
            OfficialVoiceCatalog.voices
        }
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "voices_header") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = strings.voicesSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FilterChip(
                        selected = uiState.voiceFavoritesOnly,
                        onClick = viewModel::toggleVoiceFavoritesFilter,
                        modifier = Modifier.testTag("voices_favorites_filter"),
                        label = { Text(strings.favoritesOnlyFilter) },
                        leadingIcon = {
                            Icon(
                                imageVector = if (uiState.voiceFavoritesOnly) Icons.Rounded.Star else Icons.Outlined.StarBorder,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    )
                }
            }

            items(voices, key = { it.name }) { voice ->
                val pref = uiState.voicePreferences[voice.name]
                val isFavorite = pref?.favorite == true
                val isDefault = uiState.defaultVoiceName.equals(voice.name, ignoreCase = true)
                val isPreviewing = uiState.previewingVoiceName == voice.name
                val isPlayingPreview = uiState.playbackState.activeSourceId == "voice_preview_${voice.name}" &&
                    uiState.playbackState.playing

                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(
                        width = if (isDefault) 1.5.dp else 1.dp,
                        color = if (isDefault) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = voice.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                MetricPill(
                                    label = if (strings.isPersian) voice.genderTagFa else voice.genderTagEn,
                                    accent = MaterialTheme.colorScheme.secondary
                                )
                                if (isDefault) {
                                    MetricPill(
                                        label = strings.defaultVoiceBadge,
                                        accent = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }

                            IconButton(
                                onClick = { viewModel.toggleFavoriteVoice(voice.name) },
                                modifier = Modifier.testTag("voice_fav_${voice.name.lowercase()}")
                            ) {
                                Icon(
                                    imageVector = if (isFavorite) Icons.Rounded.Star else Icons.Outlined.StarBorder,
                                    contentDescription = strings.favoriteVoice,
                                    tint = if (isFavorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Text(
                            text = if (strings.isPersian) voice.traitFa else voice.traitEn,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = { viewModel.previewOfficialVoice(voice.name, strings.isPersian) },
                                enabled = !isPreviewing,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("voice_preview_${voice.name.lowercase()}")
                            ) {
                                if (isPreviewing) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.size(6.dp))
                                    Text(strings.previewingVoice)
                                } else {
                                    Icon(
                                        imageVector = if (isPlayingPreview) Icons.Rounded.VolumeUp else Icons.Rounded.PlayArrow,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.size(6.dp))
                                    Text(strings.previewVoice)
                                }
                            }

                            OutlinedButton(
                                onClick = { viewModel.setDefaultVoice(voice.name) },
                                enabled = !isDefault,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("voice_default_${voice.name.lowercase()}")
                            ) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(6.dp))
                                Text(if (isDefault) strings.defaultVoiceBadge else strings.setAsDefaultVoice)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AudioHistorySection(
    uiState: AudioStudioUiState,
    strings: AudioStudioStrings,
    viewModel: AudioStudioViewModel
) {
    var viewingSession by remember { mutableStateOf<AudioSessionDoc?>(null) }
    var renamingSession by remember { mutableStateOf<AudioSessionDoc?>(null) }
    var deletingSession by remember { mutableStateOf<AudioSessionDoc?>(null) }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
        ) {
            OutlinedTextField(
                value = uiState.historySearchQuery,
                onValueChange = viewModel::updateHistorySearch,
                placeholder = { Text(strings.historySearchHint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (uiState.historySearchQuery.isNotEmpty()) {
                        IconButton(onClick = { viewModel.updateHistorySearch("") }) {
                            Icon(Icons.Rounded.Clear, contentDescription = null)
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .testTag("audio_history_search")
            )

            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item(key = "filter_all") {
                    FilterChip(
                        selected = uiState.historyTypeFilter == null,
                        onClick = { viewModel.selectHistoryTypeFilter(null) },
                        label = { Text(if (strings.isPersian) "همه" else "All") }
                    )
                }
                items(AudioSessionType.entries, key = { it.name }) { type ->
                    FilterChip(
                        selected = uiState.historyTypeFilter == type,
                        onClick = {
                            viewModel.selectHistoryTypeFilter(if (uiState.historyTypeFilter == type) null else type)
                        },
                        label = { Text(strings.sessionTypeLabel(type)) }
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            when (val hState = uiState.historyState) {
                AudioHistoryState.Loading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }

                is AudioHistoryState.Error -> {
                    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(text = hState.message, color = MaterialTheme.colorScheme.error)
                            OutlinedButton(
                                onClick = viewModel::retryHistorySync,
                                modifier = Modifier.testTag("audio_history_retry_button")
                            ) {
                                Text(if (strings.isPersian) "تلاش مجدد" else "Retry")
                            }
                        }
                    }
                }

                is AudioHistoryState.Ready -> {
                    val items = uiState.filteredHistory
                    if (items.isEmpty()) {
                        Box(Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(strings.historyEmptyTitle, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    strings.historyEmptySubtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(items, key = { it.id }) { session ->
                                val hasAudio = (!session.localFilePath.isNullOrBlank() && File(session.localFilePath).exists()) ||
                                    !session.downloadUrl.isNullOrBlank()
                                val isPlaying = uiState.playbackState.activeSourceId == session.id &&
                                    uiState.playbackState.playing

                                Card(
                                    shape = RoundedCornerShape(16.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                MetricPill(
                                                    label = strings.sessionTypeLabel(session.parsedType()),
                                                    accent = MaterialTheme.colorScheme.primary
                                                )
                                                MetricPill(
                                                    label = if (session.audioSavedToCloud) strings.cloudSavedBadge else strings.localOnlyBadge,
                                                    accent = MaterialTheme.colorScheme.secondary
                                                )
                                                if (session.durationSeconds > 0) {
                                                    MetricPill(
                                                        label = formatSecondsTimer(session.durationSeconds),
                                                        accent = MaterialTheme.colorScheme.tertiary
                                                    )
                                                }
                                            }
                                            IconButton(onClick = { renamingSession = session }) {
                                                Icon(Icons.Rounded.Edit, contentDescription = strings.renameAction)
                                            }
                                            IconButton(onClick = { deletingSession = session }) {
                                                Icon(
                                                    Icons.Rounded.Delete,
                                                    contentDescription = strings.deleteAction,
                                                    tint = MaterialTheme.colorScheme.error
                                                )
                                            }
                                        }

                                        Text(
                                            text = session.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )

                                        Text(
                                            text = buildString {
                                                append(session.modelId)
                                                if (!session.voiceName.isNullOrBlank()) {
                                                    append(" · ").append(session.voiceName)
                                                }
                                                if (!session.secondaryVoiceName.isNullOrBlank()) {
                                                    append(" & ").append(session.secondaryVoiceName)
                                                }
                                            },
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )

                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            if (hasAudio) {
                                                FilledTonalButton(
                                                    onClick = {
                                                        viewModel.togglePlayback(
                                                            sourceId = session.id,
                                                            localFilePath = session.localFilePath,
                                                            downloadUrl = session.downloadUrl
                                                        )
                                                    },
                                                    modifier = Modifier.height(48.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                    Spacer(Modifier.size(6.dp))
                                                    Text(if (isPlaying) strings.pauseAudio else strings.replayAction)
                                                }
                                            }

                                            if (!session.resultText.isNullOrBlank()) {
                                                OutlinedButton(
                                                    onClick = { viewingSession = session },
                                                    modifier = Modifier.height(48.dp)
                                                ) {
                                                    Icon(Icons.Rounded.Subject, contentDescription = null, modifier = Modifier.size(18.dp))
                                                    Spacer(Modifier.size(6.dp))
                                                    Text(strings.viewTranscriptAction)
                                                }

                                                OutlinedButton(
                                                    onClick = {
                                                        viewModel.shareTextDocument(
                                                            title = session.title,
                                                            modelId = session.modelId,
                                                            body = session.resultText,
                                                            asPdf = false,
                                                            chooserTitle = strings.shareResult
                                                        )
                                                    },
                                                    modifier = Modifier.height(48.dp)
                                                ) {
                                                    Icon(Icons.Rounded.Share, contentDescription = strings.shareResult, modifier = Modifier.size(18.dp))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Transcript / Result Viewer Dialog
    viewingSession?.let { session ->
        AlertDialog(
            onDismissRequest = { viewingSession = null },
            title = { Text(session.title) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text = session.resultText.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { viewingSession = null }) {
                    Text(strings.cancelAction)
                }
            }
        )
    }

    // Rename Dialog
    renamingSession?.let { session ->
        var editedTitle by remember(session.id) { mutableStateOf(session.title) }
        AlertDialog(
            onDismissRequest = { renamingSession = null },
            title = { Text(strings.renameAction) },
            text = {
                OutlinedTextField(
                    value = editedTitle,
                    onValueChange = { editedTitle = it },
                    placeholder = { Text(strings.newTitleHint) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.renameHistorySession(session.id, editedTitle)
                        renamingSession = null
                    },
                    enabled = editedTitle.isNotBlank()
                ) {
                    Text(strings.saveAction)
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingSession = null }) {
                    Text(strings.cancelAction)
                }
            }
        )
    }

    // Delete Confirmation Dialog
    deletingSession?.let { session ->
        AlertDialog(
            onDismissRequest = { deletingSession = null },
            title = { Text(strings.confirmDeleteTitle) },
            text = { Text(strings.confirmDeleteMessage) },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteHistorySession(session)
                        deletingSession = null
                    }
                ) {
                    Text(strings.deleteAction)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingSession = null }) {
                    Text(strings.cancelAction)
                }
            }
        )
    }
}
