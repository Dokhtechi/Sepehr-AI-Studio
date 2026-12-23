package com.example.ui.hub

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.model.AiCategory
import com.example.domain.model.GemmaDeploymentMode
import com.example.domain.model.Modality
import com.example.domain.model.ModelSpec
import com.example.domain.model.RuntimeChannel
import com.example.domain.model.TargetPhase
import com.example.ui.components.AvailabilityBadge
import com.example.ui.components.CategoryHeaderChip
import com.example.ui.components.MetricPill
import com.example.ui.components.ModalityTag
import com.example.ui.components.formatContextTokens
import com.example.ui.i18n.AudioStudioStrings
import com.example.ui.i18n.LocalStudioStrings
import com.example.ui.i18n.PlaygroundStrings
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.categoryAccentColor
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelDetailScreen(
    modelId: String,
    viewModel: ModelHubViewModel,
    onOpenInPlayground: ((String) -> Unit)? = null,
    onOpenInAudioStudio: ((ModelSpec) -> Unit)? = null,
    onNavigateBack: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val strings = LocalStudioStrings.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val model = remember(modelId, uiState.allModels) { viewModel.findModelById(modelId) }

    LaunchedEffect(uiState.transientEvent) {
        val event = uiState.transientEvent ?: return@LaunchedEffect
        val message = when (event) {
            HubTransientEvent.FavoriteAdded -> strings.favoriteSaved
            HubTransientEvent.FavoriteRemoved -> strings.favoriteRemoved
            is HubTransientEvent.FavoriteFailed -> "${strings.favoriteErrorPrefix}${event.detail}"
            else -> null
        }
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            viewModel.consumeTransientEvent()
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("detail_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = strings.backContentDescription
                        )
                    }
                },
                title = {
                    Text(
                        text = model?.localizedName(strings.isPersian) ?: strings.modelDetailsTitle,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1
                    )
                }
            )
        }
    ) { innerPadding ->
        if (model == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = strings.noModelsTitle,
                    style = MaterialTheme.typography.titleMedium
                )
            }
        } else {
            ModelDetailContent(
                model = model,
                isFavorited = model.id in uiState.favoriteModelIds,
                isFavoriteBusy = model.id in uiState.pendingFavoriteModelIds,
                onToggleFavorite = { viewModel.toggleFavorite(model) },
                onCopiedMessage = { msg ->
                    scope.launch { snackbarHostState.showSnackbar(msg) }
                },
                onOpenInPlayground = onOpenInPlayground,
                onOpenInAudioStudio = onOpenInAudioStudio,
                modifier = Modifier.padding(innerPadding)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModelDetailContent(
    model: ModelSpec,
    isFavorited: Boolean,
    isFavoriteBusy: Boolean,
    onToggleFavorite: () -> Unit,
    onCopiedMessage: (String) -> Unit,
    onOpenInPlayground: ((String) -> Unit)? = null,
    onOpenInAudioStudio: ((ModelSpec) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val strings = LocalStudioStrings.current
    val clipboard = LocalClipboardManager.current
    val accent = categoryAccentColor(model.category)

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Hero specification header
            item(key = "hero") {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.45f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CategoryHeaderChip(category = model.category)
                            AvailabilityBadge(status = model.availability)
                            if (model.defaultInCategory) {
                                MetricPill(
                                    label = strings.defaultBadge,
                                    accent = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        Text(
                            text = model.localizedName(strings.isPersian),
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        Text(
                            text = model.localizedSummary(strings.isPersian),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = strings.apiModelIdLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = model.apiModelId,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontWeight = FontWeight.Medium
                                    ),
                                    color = MaterialTheme.colorScheme.primary
                                )
                                if (model.id != model.apiModelId) {
                                    Text(
                                        text = "${strings.modelIdLabel}: ${model.id}",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = JetBrainsMonoFontFamily
                                        ),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        if (model.targetPhase == TargetPhase.PHASE_2_GEMINI && onOpenInPlayground != null) {
                            val playgroundStrings = remember(strings.isPersian) {
                                PlaygroundStrings.forLanguage(strings.isPersian)
                            }
                            Button(
                                onClick = { onOpenInPlayground(model.id) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("open_in_playground_button"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.size(8.dp))
                                Text(playgroundStrings.openInPlayground)
                            }
                        }

                        if (model.targetPhase == TargetPhase.PHASE_3_LIVE_AUDIO && onOpenInAudioStudio != null) {
                            val audioStrings = remember(strings.isPersian) {
                                AudioStudioStrings.forLanguage(strings.isPersian)
                            }
                            val ctaLabel = when {
                                model.category == AiCategory.LIVE -> audioStrings.openInLiveStudio
                                Modality.AUDIO in model.outputModalities -> audioStrings.openInTtsStudio
                                else -> audioStrings.openInAudioStudio
                            }
                            Button(
                                onClick = { onOpenInAudioStudio(model) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("open_in_audio_studio_button"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.size(8.dp))
                                Text(ctaLabel)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            FilledTonalButton(
                                onClick = onToggleFavorite,
                                enabled = !isFavoriteBusy,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("detail_favorite_button")
                            ) {
                                Icon(
                                    imageVector = if (isFavorited) Icons.Rounded.Star else Icons.Outlined.StarBorder,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.size(6.dp))
                                Text(
                                    text = if (isFavorited) strings.favoriteRemove else strings.favoriteAdd,
                                    maxLines = 1
                                )
                            }

                            OutlinedButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(model.apiModelId))
                                    onCopiedMessage(strings.copiedToClipboard)
                                },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("copy_model_id_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.size(6.dp))
                                Text(strings.copyAction)
                            }
                        }
                    }
                }
            }

            // Capabilities & Modalities
            item(key = "capabilities") {
                DetailSectionCard(title = strings.sectionCapabilities) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MetricPill(
                            label = "${strings.contextLabel}: ${formatContextTokens(model.contextWindowTokens)}",
                            accent = accent
                        )
                        if (model.maxOutputTokens > 0) {
                            MetricPill(
                                label = "Max Output: ${formatContextTokens(model.maxOutputTokens)}",
                                accent = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (model.supportsStreaming) {
                            MetricPill(
                                label = strings.streamingLabel,
                                accent = MaterialTheme.colorScheme.secondary
                            )
                        }
                        if (model.supportsFunctionCalling) {
                            MetricPill(
                                label = strings.toolsLabel,
                                accent = MaterialTheme.colorScheme.tertiary
                            )
                        }
                        if (model.supportsStructuredOutput) {
                            MetricPill(
                                label = strings.structuredJsonLabel,
                                accent = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }

                    if (model.thinkingLevels.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        KeyValueRow(
                            label = strings.thinkingLevelsLabel,
                            value = "${model.thinkingLevels.joinToString(" · ")} (${strings.defaultBadge}: ${model.defaultThinkingLevel})"
                        )
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 10.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )

                    Text(
                        text = strings.inputModalities,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        model.inputModalities.forEach { ModalityTag(modality = it) }
                    }

                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = strings.outputModalities,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        model.outputModalities.forEach { ModalityTag(modality = it) }
                    }
                }
            }

            // Specialized Agents Capability Layer section
            if (model.agentSpec != null) {
                val agent = model.agentSpec
                item(key = "agents_arch") {
                    DetailSectionCard(title = strings.sectionAgentsArchitecture) {
                        Row(
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Hub,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(22.dp)
                            )
                            Text(
                                text = strings.agentsNotStandaloneNote,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        KeyValueRow(
                            label = strings.hostModelsLabel,
                            value = agent.hostModelIds.joinToString(", "),
                            monospace = true
                        )
                        Spacer(Modifier.height(6.dp))
                        KeyValueRow(
                            label = strings.orchestrationPatternLabel,
                            value = agent.orchestrationPattern
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = strings.supportedToolsLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(6.dp))
                        val tools = if (strings.isPersian) agent.supportedToolsFa else agent.supportedToolsEn
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            tools.forEach { toolName ->
                                MetricPill(label = toolName, accent = MaterialTheme.colorScheme.secondary)
                            }
                        }
                    }
                }
            }

            // Specialized Gemma Local vs Cloud section
            if (model.gemmaSpec != null) {
                val gemma = model.gemmaSpec
                item(key = "gemma_arch") {
                    DetailSectionCard(title = strings.sectionGemmaArchitecture) {
                        val isLocal = gemma.deploymentMode == GemmaDeploymentMode.LOCAL_ON_DEVICE
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (isLocal) Icons.Rounded.PhoneAndroid else Icons.Rounded.CloudQueue,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = strings.gemmaModeLabel(gemma.deploymentMode),
                                style = MaterialTheme.typography.titleSmall,
                                color = accent
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        KeyValueRow(label = strings.gemmaRuntimeStackLabel, value = gemma.runtimeStack)
                        Spacer(Modifier.height(6.dp))
                        KeyValueRow(label = strings.gemmaArtifactFormatLabel, value = gemma.artifactFormat)
                        if (isLocal) {
                            Spacer(Modifier.height(6.dp))
                            KeyValueRow(
                                label = strings.gemmaHardwareReqLabel,
                                value = "RAM >= ${gemma.minRamGb} GB · Storage ~${gemma.downloadSizeGb} GB"
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        KeyValueRow(
                            label = strings.gemmaPrivacyLabel,
                            value = if (strings.isPersian) gemma.privacyNoteFa else gemma.privacyNoteEn
                        )
                    }
                }
            }

            // Specialized Backend Media section (Veo 3.1 / Lyria 3)
            if (model.runtimeChannel == RuntimeChannel.BACKEND_REQUIRED) {
                item(key = "backend_arch") {
                    DetailSectionCard(title = strings.sectionBackendArchitecture) {
                        Row(
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Memory,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = strings.backendRequiredExplanation,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                MetricPill(
                                    label = strings.backendStatusNotConfigured,
                                    accent = MaterialTheme.colorScheme.tertiary
                                )
                            }
                        }
                    }
                }
            }

            // Access, Billing, Limits & Official API
            item(key = "billing_limits") {
                DetailSectionCard(title = strings.sectionAccessAndBilling) {
                    KeyValueRow(
                        label = strings.availabilityLabel,
                        value = strings.availabilityLabel(model.availability)
                    )
                    Spacer(Modifier.height(8.dp))
                    KeyValueRow(
                        label = strings.runtimeChannelLabel,
                        value = strings.runtimeChannelLabel(model.runtimeChannel)
                    )
                    Spacer(Modifier.height(8.dp))
                    KeyValueRow(
                        label = strings.billingTierLabel,
                        value = strings.billingTierLabel(model.billingTier)
                    )
                    Spacer(Modifier.height(8.dp))
                    KeyValueRow(
                        label = strings.costDetailsLabel,
                        value = model.localizedCost(strings.isPersian)
                    )
                    Spacer(Modifier.height(8.dp))
                    KeyValueRow(
                        label = strings.limitsLabel,
                        value = model.localizedLimits(strings.isPersian)
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = strings.officialApiLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = model.officialApi,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = JetBrainsMonoFontFamily
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            // Execution Readiness (transparent Phase 2-6 roadmap — zero dead buttons)
            item(key = "roadmap") {
                DetailSectionCard(title = strings.sectionExecutionRoadmap) {
                    Row(
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = if (model.runtimeChannel == RuntimeChannel.FIREBASE_AI_LOGIC) {
                                Icons.Rounded.CheckCircle
                            } else {
                                Icons.Rounded.Schedule
                            },
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = strings.phaseStatusNote,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            MetricPill(
                                label = strings.targetPhaseLabel(model.targetPhase),
                                accent = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun KeyValueRow(
    label: String,
    value: String,
    monospace: Boolean = false
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = if (monospace) {
                MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily)
            } else {
                MaterialTheme.typography.bodyMedium
            },
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
