package com.example.ui.audio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.SpatialAudio
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.model.AudioWorkspaceTab
import com.example.ui.i18n.AudioStudioStrings
import com.example.ui.i18n.LocalStudioStrings

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioHubScreen(
    viewModel: AudioStudioViewModel
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val studioStrings = LocalStudioStrings.current
    val strings = remember(studioStrings.isPersian) {
        AudioStudioStrings.forLanguage(studioStrings.isPersian)
    }
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is AudioStudioEvent.SnackbarMessage -> snackbarHostState.showSnackbar(event.text)
                is AudioStudioEvent.LaunchShareIntent -> runCatching { context.startActivity(event.intent) }
            }
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                ),
                title = {
                    Text(
                        text = strings.screenTitle,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1
                    )
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(AudioWorkspaceTab.entries, key = { it.name }) { tab ->
                    FilterChip(
                        selected = uiState.activeTab == tab,
                        onClick = { viewModel.selectTab(tab) },
                        modifier = Modifier.testTag("audio_tab_${tab.name.lowercase()}"),
                        label = { Text(strings.tabLabel(tab)) },
                        leadingIcon = {
                            Icon(
                                imageVector = tabIcon(tab),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                when (uiState.activeTab) {
                    AudioWorkspaceTab.LIVE -> LiveStudioSection(
                        uiState = uiState,
                        strings = strings,
                        viewModel = viewModel
                    )

                    AudioWorkspaceTab.AUDIO_STUDIO -> AudioAnalysisSection(
                        uiState = uiState,
                        strings = strings,
                        viewModel = viewModel
                    )

                    AudioWorkspaceTab.TTS -> TtsStudioSection(
                        uiState = uiState,
                        strings = strings,
                        viewModel = viewModel
                    )

                    AudioWorkspaceTab.VOICES -> VoiceLibrarySection(
                        uiState = uiState,
                        strings = strings,
                        viewModel = viewModel
                    )

                    AudioWorkspaceTab.HISTORY -> AudioHistorySection(
                        uiState = uiState,
                        strings = strings,
                        viewModel = viewModel
                    )
                }
            }
        }
    }
}

private fun tabIcon(tab: AudioWorkspaceTab): ImageVector = when (tab) {
    AudioWorkspaceTab.LIVE -> Icons.Rounded.SpatialAudio
    AudioWorkspaceTab.AUDIO_STUDIO -> Icons.Rounded.Hearing
    AudioWorkspaceTab.TTS -> Icons.Rounded.RecordVoiceOver
    AudioWorkspaceTab.VOICES -> Icons.Rounded.GraphicEq
    AudioWorkspaceTab.HISTORY -> Icons.Rounded.History
}
