package com.example.ui.playground

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.domain.model.ChatSessionConfig
import com.example.domain.model.ModelSpec
import com.example.domain.model.SearchGroundingMode
import com.example.ui.i18n.PlaygroundStrings
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PlaygroundSettingsSheet(
    availableModels: List<ModelSpec>,
    activeModel: ModelSpec,
    config: ChatSessionConfig,
    strings: PlaygroundStrings,
    onSelectModel: (String) -> Unit,
    onUpdateConfig: (ChatSessionConfig) -> Unit,
    onResetDefaults: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val maxTokenLimit = activeModel.maxOutputTokens.takeIf { it >= 256 } ?: 8192

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = strings.settingsSheetTitle,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                OutlinedButton(
                    onClick = onResetDefaults,
                    modifier = Modifier.testTag("reset_chat_config_button")
                ) {
                    Text(strings.resetDefaultsAction, style = MaterialTheme.typography.labelMedium)
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Model selector
            Text(
                text = strings.modelSectionLabel,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                availableModels.forEach { model ->
                    FilterChip(
                        selected = model.id == activeModel.id,
                        onClick = { onSelectModel(model.id) },
                        label = { Text(model.localizedName(strings.isPersian)) },
                        modifier = Modifier.testTag("sheet_model_${model.id}")
                    )
                }
            }

            // Smart Google Search Grounding mode selector (AUTO / ON / OFF)
            val currentSearchMode = config.effectiveSearchMode()
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Public,
                            contentDescription = null,
                            tint = when (currentSearchMode) {
                                SearchGroundingMode.ON -> MaterialTheme.colorScheme.primary
                                SearchGroundingMode.AUTO -> MaterialTheme.colorScheme.secondary
                                SearchGroundingMode.OFF -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(22.dp)
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = strings.googleSearchLabel,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = strings.googleSearchSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            SearchGroundingMode.AUTO to strings.searchModeAutoLabel,
                            SearchGroundingMode.ON to strings.searchModeOnLabel,
                            SearchGroundingMode.OFF to strings.searchModeOffLabel
                        ).forEach { (mode, label) ->
                            FilterChip(
                                selected = currentSearchMode == mode,
                                onClick = { onUpdateConfig(config.withSearchMode(mode)) },
                                label = { Text(label) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("search_mode_${mode.name.lowercase()}")
                            )
                        }
                    }
                }
            }

            // Thinking Level (ONLY shown for levels supported by active model)
            Text(
                text = strings.thinkingLevelLabel,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (activeModel.thinkingLevels.isEmpty()) {
                Text(
                    text = strings.thinkingUnsupportedNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    activeModel.thinkingLevels.forEach { level ->
                        FilterChip(
                            selected = config.thinkingLevel == level,
                            onClick = { onUpdateConfig(config.copy(thinkingLevel = level)) },
                            label = { Text(level) },
                            modifier = Modifier.testTag("thinking_chip_${level.lowercase()}")
                        )
                    }
                }
            }

            // Temperature
            SliderParameterRow(
                label = strings.temperatureLabel,
                valueLabel = "%.2f".format(config.temperature),
                value = config.temperature,
                valueRange = 0f..2f,
                onValueChange = { next ->
                    val rounded = (next * 20f).roundToInt() / 20f
                    onUpdateConfig(config.copy(temperature = rounded))
                }
            )

            // Top P
            SliderParameterRow(
                label = strings.topPLabel,
                valueLabel = "%.2f".format(config.topP),
                value = config.topP,
                valueRange = 0.05f..1f,
                onValueChange = { next ->
                    val rounded = (next * 20f).roundToInt() / 20f
                    onUpdateConfig(config.copy(topP = rounded))
                }
            )

            // Top K
            SliderParameterRow(
                label = strings.topKLabel,
                valueLabel = config.topK.toString(),
                value = config.topK.toFloat(),
                valueRange = 1f..100f,
                onValueChange = { next ->
                    onUpdateConfig(config.copy(topK = next.roundToInt().coerceIn(1, 100)))
                }
            )

            // Max Output Tokens
            SliderParameterRow(
                label = strings.maxTokensLabel,
                valueLabel = config.maxOutputTokens.toString(),
                value = config.maxOutputTokens.coerceIn(256, maxTokenLimit).toFloat(),
                valueRange = 256f..maxTokenLimit.toFloat(),
                onValueChange = { next ->
                    val stepped = ((next / 256f).roundToInt() * 256).coerceIn(256, maxTokenLimit)
                    onUpdateConfig(config.copy(maxOutputTokens = stepped))
                }
            )

            // System Instruction
            Text(
                text = strings.systemInstructionLabel,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(
                value = config.systemInstruction,
                onValueChange = { next ->
                    onUpdateConfig(config.copy(systemInstruction = next.take(4000)))
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("system_instruction_input"),
                placeholder = { Text(strings.systemInstructionHint) },
                minLines = 3,
                maxLines = 6
            )

            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun SliderParameterRow(
    label: String,
    valueLabel: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = valueLabel,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange
        )
    }
}
