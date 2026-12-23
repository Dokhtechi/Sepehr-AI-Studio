package com.example.ui.hub

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.data.registry.RegistryState
import com.example.domain.model.AiCategory
import com.example.domain.model.AvailabilityStatus
import com.example.domain.model.Modality
import com.example.domain.model.ModelSpec
import com.example.ui.components.AvailabilityBadge
import com.example.ui.components.CategoryHeaderChip
import com.example.ui.components.MetricPill
import com.example.ui.components.ModalityTag
import com.example.ui.components.categoryIcon
import com.example.ui.components.formatContextTokens
import com.example.ui.i18n.LocalStudioStrings
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.categoryAccentColor
import com.google.firebase.auth.FirebaseUser

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelHubScreen(
    viewModel: ModelHubViewModel,
    currentUser: FirebaseUser,
    onOpenModelDetail: (String) -> Unit,
    onOpenInPlayground: (String) -> Unit,
    onOpenInAudioStudio: (ModelSpec) -> Unit = {},
    onOpenSettings: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val strings = LocalStudioStrings.current
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.transientEvent) {
        val event = uiState.transientEvent ?: return@LaunchedEffect
        val message = when (event) {
            HubTransientEvent.FavoriteAdded -> strings.favoriteSaved
            HubTransientEvent.FavoriteRemoved -> strings.favoriteRemoved
            is HubTransientEvent.FavoriteFailed -> "${strings.favoriteErrorPrefix}${event.detail}"
            HubTransientEvent.RegistryRefreshed -> strings.registryRefreshSuccess
            HubTransientEvent.RegistryReset -> strings.registryResetSuccess
            is HubTransientEvent.RegistryRefreshFailed -> event.detail
        }
        snackbarHostState.showSnackbar(message)
        viewModel.consumeTransientEvent()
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
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = strings.appName,
                                style = MaterialTheme.typography.titleLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val version = (uiState.registryState as? RegistryState.Ready)
                                ?.snapshot?.catalogVersion
                            if (version != null) {
                                MetricPill(
                                    label = "v$version",
                                    accent = MaterialTheme.colorScheme.secondary
                                )
                            }
                        }
                        Text(
                            text = strings.modelsCountFormat(uiState.filteredModels.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    UserAvatarChip(user = currentUser)
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.testTag("settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = strings.settingsContentDescription
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            val isExpanded = maxWidth >= 840.dp

            when (val regState = uiState.registryState) {
                RegistryState.Loading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }

                is RegistryState.Error -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(40.dp)
                            )
                            Text(
                                text = regState.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Button(onClick = viewModel::retryLoadRegistry) {
                                Text(strings.retryAction)
                            }
                        }
                    }
                }

                is RegistryState.Ready -> {
                    if (isExpanded) {
                        Row(modifier = Modifier.fillMaxSize()) {
                            Column(
                                modifier = Modifier
                                    .weight(0.48f)
                                    .fillMaxHeight()
                            ) {
                                HubFilterAndListPane(
                                    uiState = uiState,
                                    selectedModelId = uiState.selectedTabletModelId,
                                    onSelectCategory = viewModel::selectCategory,
                                    onSearchChange = viewModel::updateSearchQuery,
                                    onSelectModality = viewModel::selectModality,
                                    onSelectAvailability = viewModel::selectAvailability,
                                    onToggleFavoritesOnly = viewModel::toggleFavoritesOnly,
                                    onClearFilters = viewModel::clearFilters,
                                    onDismissError = viewModel::dismissFirestoreError,
                                    onSelectModel = { model -> viewModel.selectTabletModel(model.id) },
                                    onToggleFavorite = viewModel::toggleFavorite
                                )
                            }
                            VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Box(
                                modifier = Modifier
                                    .weight(0.52f)
                                    .fillMaxHeight()
                            ) {
                                val selectedModel = uiState.allModels.firstOrNull {
                                    it.id == uiState.selectedTabletModelId
                                }
                                if (selectedModel != null) {
                                    ModelDetailContent(
                                        model = selectedModel,
                                        isFavorited = selectedModel.id in uiState.favoriteModelIds,
                                        isFavoriteBusy = selectedModel.id in uiState.pendingFavoriteModelIds,
                                        onToggleFavorite = { viewModel.toggleFavorite(selectedModel) },
                                        onCopiedMessage = {},
                                        onOpenInPlayground = onOpenInPlayground,
                                        onOpenInAudioStudio = onOpenInAudioStudio
                                    )
                                }
                            }
                        }
                    } else {
                        HubFilterAndListPane(
                            uiState = uiState,
                            selectedModelId = null,
                            onSelectCategory = viewModel::selectCategory,
                            onSearchChange = viewModel::updateSearchQuery,
                            onSelectModality = viewModel::selectModality,
                            onSelectAvailability = viewModel::selectAvailability,
                            onToggleFavoritesOnly = viewModel::toggleFavoritesOnly,
                            onClearFilters = viewModel::clearFilters,
                            onDismissError = viewModel::dismissFirestoreError,
                            onSelectModel = { model -> onOpenModelDetail(model.id) },
                            onToggleFavorite = viewModel::toggleFavorite
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HubFilterAndListPane(
    uiState: ModelHubUiState,
    selectedModelId: String?,
    onSelectCategory: (AiCategory?) -> Unit,
    onSearchChange: (String) -> Unit,
    onSelectModality: (Modality?) -> Unit,
    onSelectAvailability: (AvailabilityStatus?) -> Unit,
    onToggleFavoritesOnly: () -> Unit,
    onClearFilters: () -> Unit,
    onDismissError: () -> Unit,
    onSelectModel: (ModelSpec) -> Unit,
    onToggleFavorite: (ModelSpec) -> Unit
) {
    val strings = LocalStudioStrings.current
    val filter = uiState.filter
    val hasActiveFilters = filter.selectedCategory != null ||
        filter.searchQuery.isNotBlank() ||
        filter.requiredModality != null ||
        filter.availabilityFilter != null ||
        filter.favoritesOnly

    Column(modifier = Modifier.fillMaxSize()) {
        if (!uiState.firestoreErrorMessage.isNullOrBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = uiState.firestoreErrorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onDismissError) {
                        Text(strings.dismissError)
                    }
                }
            }
        }

        // Search bar
        OutlinedTextField(
            value = filter.searchQuery,
            onValueChange = onSearchChange,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .testTag("model_search_input"),
            placeholder = {
                Text(
                    text = strings.searchPlaceholder,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null
                )
            },
            trailingIcon = {
                if (filter.searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchChange("") }) {
                        Icon(
                            imageVector = Icons.Rounded.Clear,
                            contentDescription = strings.clearFilters
                        )
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surface,
                unfocusedContainerColor = MaterialTheme.colorScheme.surface
            )
        )

        // 8-Category horizontal selector
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item(key = "cat_all") {
                FilterChip(
                    selected = filter.selectedCategory == null,
                    onClick = { onSelectCategory(null) },
                    modifier = Modifier.testTag("category_chip_all"),
                    label = {
                        Text("${strings.allCategories} (${uiState.allModels.size})")
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                )
            }
            items(AiCategory.entries, key = { it.name }) { category ->
                val count = uiState.categoryCounts[category] ?: 0
                val accent = categoryAccentColor(category)
                FilterChip(
                    selected = filter.selectedCategory == category,
                    onClick = {
                        onSelectCategory(if (filter.selectedCategory == category) null else category)
                    },
                    modifier = Modifier.testTag("category_chip_${category.name.lowercase()}"),
                    label = {
                        Text("${strings.categoryLabel(category)} ($count)")
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = categoryIcon(category),
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                )
            }
        }

        // Secondary filter row (Favorites, Modality, Availability)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            item(key = "filter_fav") {
                FilterChip(
                    selected = filter.favoritesOnly,
                    onClick = onToggleFavoritesOnly,
                    modifier = Modifier.testTag("filter_favorites_chip"),
                    label = {
                        Text("${strings.favoritesOnly} (${uiState.favoriteModelIds.size})")
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = if (filter.favoritesOnly) Icons.Rounded.Star else Icons.Outlined.StarBorder,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                )
            }

            item(key = "filter_modality") {
                var expanded by remember { mutableStateOf(false) }
                Box {
                    FilterChip(
                        selected = filter.requiredModality != null,
                        onClick = { expanded = true },
                        modifier = Modifier.testTag("filter_modality_chip"),
                        label = {
                            val selectedText = filter.requiredModality?.let(strings::modalityLabel)
                                ?: strings.filterModality
                            Text(selectedText)
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )
                    DropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(strings.allFilter) },
                            onClick = {
                                onSelectModality(null)
                                expanded = false
                            }
                        )
                        Modality.entries.forEach { mod ->
                            DropdownMenuItem(
                                text = { Text(strings.modalityLabel(mod)) },
                                onClick = {
                                    onSelectModality(mod)
                                    expanded = false
                                }
                            )
                        }
                    }
                }
            }

            item(key = "filter_availability") {
                var expanded by remember { mutableStateOf(false) }
                Box {
                    FilterChip(
                        selected = filter.availabilityFilter != null,
                        onClick = { expanded = true },
                        modifier = Modifier.testTag("filter_availability_chip"),
                        label = {
                            val selectedText = filter.availabilityFilter?.let(strings::availabilityLabel)
                                ?: strings.filterAvailability
                            Text(selectedText)
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.FilterList,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )
                    DropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(strings.allFilter) },
                            onClick = {
                                onSelectAvailability(null)
                                expanded = false
                            }
                        )
                        AvailabilityStatus.entries.forEach { status ->
                            DropdownMenuItem(
                                text = { Text(strings.availabilityLabel(status)) },
                                onClick = {
                                    onSelectAvailability(status)
                                    expanded = false
                                }
                            )
                        }
                    }
                }
            }

            if (hasActiveFilters) {
                item(key = "filter_clear") {
                    TextButton(
                        onClick = onClearFilters,
                        modifier = Modifier.testTag("clear_filters_button")
                    ) {
                        Text(strings.clearFilters)
                    }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        if (uiState.filteredModels.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = strings.noModelsTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = strings.noModelsSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (hasActiveFilters) {
                        Spacer(Modifier.height(4.dp))
                        Button(onClick = onClearFilters) {
                            Text(strings.clearFilters)
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(uiState.filteredModels, key = { it.id }) { model ->
                    ModelCatalogCard(
                        model = model,
                        isFavorited = model.id in uiState.favoriteModelIds,
                        isFavoriteBusy = model.id in uiState.pendingFavoriteModelIds,
                        isSelected = selectedModelId == model.id,
                        onClick = { onSelectModel(model) },
                        onToggleFavorite = { onToggleFavorite(model) }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelCatalogCard(
    model: ModelSpec,
    isFavorited: Boolean,
    isFavoriteBusy: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    val strings = LocalStudioStrings.current
    val accent = categoryAccentColor(model.category)

    Card(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("model_card_${model.id}"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) accent else MaterialTheme.colorScheme.outlineVariant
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
                verticalAlignment = Alignment.Top
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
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

                IconButton(
                    onClick = onToggleFavorite,
                    enabled = !isFavoriteBusy,
                    modifier = Modifier.testTag("favorite_toggle_${model.id}")
                ) {
                    Icon(
                        imageVector = if (isFavorited) Icons.Rounded.Star else Icons.Outlined.StarBorder,
                        contentDescription = if (isFavorited) {
                            strings.favoriteRemove
                        } else {
                            strings.favoriteAdd
                        },
                        tint = if (isFavorited) {
                            MaterialTheme.colorScheme.tertiary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = model.localizedName(strings.isPersian),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = model.apiModelId,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Text(
                text = model.localizedSummary(strings.isPersian),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (model.contextWindowTokens > 0) {
                    MetricPill(
                        label = "${strings.contextLabel}: ${formatContextTokens(model.contextWindowTokens)}",
                        accent = accent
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
                model.inputModalities.take(4).forEach { modality ->
                    ModalityTag(modality = modality)
                }
            }

            Text(
                text = strings.billingTierLabel(model.billingTier),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun UserAvatarChip(user: FirebaseUser) {
    val photoUri = user.photoUrl
    val initial = (user.displayName ?: user.email ?: "U").first().uppercase()
    Box(
        modifier = Modifier
            .padding(end = 4.dp)
            .size(34.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center
    ) {
        if (photoUri != null) {
            AsyncImage(
                model = photoUri,
                contentDescription = user.displayName ?: user.email,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(
                text = initial,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
    }
}
