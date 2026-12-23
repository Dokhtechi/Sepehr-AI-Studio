package com.example.ui.hub

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.google.firebase.auth.auth
import com.example.data.favorites.FavoritesRepository
import com.example.data.firebase.FirestoreErrorHandler
import com.example.data.firebase.FirestoreOperationType
import com.example.data.registry.ModelRegistryRepository
import com.example.data.registry.RegistryState
import com.example.domain.model.AiCategory
import com.example.domain.model.AvailabilityStatus
import com.example.domain.model.FavoriteModelDoc
import com.example.domain.model.Modality
import com.example.domain.model.ModelHubFilter
import com.example.domain.model.ModelSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ModelHubUiState(
    val registryState: RegistryState = RegistryState.Loading,
    val filter: ModelHubFilter = ModelHubFilter(),
    val allModels: List<ModelSpec> = emptyList(),
    val filteredModels: List<ModelSpec> = emptyList(),
    val categoryCounts: Map<AiCategory, Int> = emptyMap(),
    val favoriteModelIds: Set<String> = emptySet(),
    val favoritesByModelId: Map<String, FavoriteModelDoc> = emptyMap(),
    val selectedTabletModelId: String? = null,
    val isRefreshingRegistry: Boolean = false,
    val pendingFavoriteModelIds: Set<String> = emptySet(),
    val transientEvent: HubTransientEvent? = null,
    val firestoreErrorMessage: String? = null
)

sealed interface HubTransientEvent {
    data object FavoriteAdded : HubTransientEvent
    data object FavoriteRemoved : HubTransientEvent
    data class FavoriteFailed(val detail: String) : HubTransientEvent
    data object RegistryRefreshed : HubTransientEvent
    data object RegistryReset : HubTransientEvent
    data class RegistryRefreshFailed(val detail: String) : HubTransientEvent
}

private data class InternalTransientState(
    val selectedTabletModelId: String? = null,
    val isRefreshingRegistry: Boolean = false,
    val pendingFavoriteModelIds: Set<String> = emptySet(),
    val transientEvent: HubTransientEvent? = null,
    val firestoreErrorMessage: String? = null
)

class ModelHubViewModel(
    private val userId: String,
    private val registryRepository: ModelRegistryRepository,
    private val favoritesRepository: FavoritesRepository
) : ViewModel() {

    private val filterFlow = MutableStateFlow(ModelHubFilter())
    private val favoritesFlow = MutableStateFlow<List<FavoriteModelDoc>>(emptyList())
    private val transientFlow = MutableStateFlow(InternalTransientState())

    val uiState: StateFlow<ModelHubUiState> = combine(
        registryRepository.state,
        filterFlow,
        favoritesFlow,
        transientFlow
    ) { registryState, filter, favorites, transient ->
        val allModels = (registryState as? RegistryState.Ready)?.snapshot?.models.orEmpty()
        val favMap = favorites.associateBy { it.modelId }
        val favIds = favMap.keys
        val filtered = ModelRegistryRepository.filterModels(allModels, filter, favIds)
        val counts = AiCategory.entries.associateWith { cat ->
            allModels.count { it.category == cat }
        }
        val tabletSelection = transient.selectedTabletModelId
            ?.takeIf { id -> allModels.any { it.id == id } }
            ?: filtered.firstOrNull()?.id
            ?: allModels.firstOrNull()?.id

        ModelHubUiState(
            registryState = registryState,
            filter = filter,
            allModels = allModels,
            filteredModels = filtered,
            categoryCounts = counts,
            favoriteModelIds = favIds,
            favoritesByModelId = favMap,
            selectedTabletModelId = tabletSelection,
            isRefreshingRegistry = transient.isRefreshingRegistry,
            pendingFavoriteModelIds = transient.pendingFavoriteModelIds,
            transientEvent = transient.transientEvent,
            firestoreErrorMessage = transient.firestoreErrorMessage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = ModelHubUiState()
    )

    init {
        viewModelScope.launch {
            registryRepository.loadInitial()
        }
        observeUserFavorites()
    }

    private fun observeUserFavorites() {
        viewModelScope.launch {
            favoritesRepository.observeFavorites(userId)
                .catch { cause ->
                    if (FirestoreErrorHandler.isRealCancellation(cause)) throw cause
                    val activeUid = runCatching { com.google.firebase.Firebase.auth.currentUser?.uid }.getOrNull()
                    if (activeUid != userId) return@catch
                    val structured = FirestoreErrorHandler.handleFirestoreError(
                        exception = cause,
                        operation = FirestoreOperationType.LIST,
                        path = "users/$userId/favorites"
                    )
                    transientFlow.value = transientFlow.value.copy(
                        firestoreErrorMessage = "${structured.code}: ${structured.message}"
                    )
                }
                .collect { docs ->
                    favoritesFlow.value = docs
                    if (transientFlow.value.firestoreErrorMessage != null) {
                        transientFlow.value = transientFlow.value.copy(firestoreErrorMessage = null)
                    }
                }
        }
    }

    fun selectCategory(category: AiCategory?) {
        filterFlow.value = filterFlow.value.copy(selectedCategory = category)
    }

    fun updateSearchQuery(query: String) {
        filterFlow.value = filterFlow.value.copy(searchQuery = query)
    }

    fun selectModality(modality: Modality?) {
        filterFlow.value = filterFlow.value.copy(requiredModality = modality)
    }

    fun selectAvailability(status: AvailabilityStatus?) {
        filterFlow.value = filterFlow.value.copy(availabilityFilter = status)
    }

    fun toggleFavoritesOnly() {
        val current = filterFlow.value
        filterFlow.value = current.copy(favoritesOnly = !current.favoritesOnly)
    }

    fun clearFilters() {
        filterFlow.value = ModelHubFilter()
    }

    fun selectTabletModel(modelId: String) {
        transientFlow.value = transientFlow.value.copy(selectedTabletModelId = modelId)
    }

    fun toggleFavorite(model: ModelSpec) {
        if (model.id in transientFlow.value.pendingFavoriteModelIds) return
        val currentlyFavorited = model.id in uiState.value.favoriteModelIds

        transientFlow.value = transientFlow.value.copy(
            pendingFavoriteModelIds = transientFlow.value.pendingFavoriteModelIds + model.id
        )

        viewModelScope.launch {
            val result = favoritesRepository.toggleFavorite(model, currentlyFavorited)
            val updatedPending = transientFlow.value.pendingFavoriteModelIds - model.id
            transientFlow.value = result.fold(
                onSuccess = {
                    transientFlow.value.copy(
                        pendingFavoriteModelIds = updatedPending,
                        transientEvent = if (currentlyFavorited) {
                            HubTransientEvent.FavoriteRemoved
                        } else {
                            HubTransientEvent.FavoriteAdded
                        }
                    )
                },
                onFailure = { error ->
                    transientFlow.value.copy(
                        pendingFavoriteModelIds = updatedPending,
                        transientEvent = HubTransientEvent.FavoriteFailed(
                            error.message ?: "Unknown Firestore error"
                        )
                    )
                }
            )
        }
    }

    fun refreshRegistryFromUrl(url: String) {
        if (transientFlow.value.isRefreshingRegistry) return
        transientFlow.value = transientFlow.value.copy(isRefreshingRegistry = true)
        viewModelScope.launch {
            val result = registryRepository.refreshFromRemoteUrl(url)
            transientFlow.value = result.fold(
                onSuccess = {
                    transientFlow.value.copy(
                        isRefreshingRegistry = false,
                        transientEvent = HubTransientEvent.RegistryRefreshed
                    )
                },
                onFailure = { error ->
                    transientFlow.value.copy(
                        isRefreshingRegistry = false,
                        transientEvent = HubTransientEvent.RegistryRefreshFailed(
                            error.message ?: "Unable to fetch registry"
                        )
                    )
                }
            )
        }
    }

    fun resetRegistryToBundled() {
        viewModelScope.launch {
            registryRepository.resetToBundled()
            transientFlow.value = transientFlow.value.copy(
                transientEvent = HubTransientEvent.RegistryReset
            )
        }
    }

    fun retryLoadRegistry() {
        viewModelScope.launch {
            registryRepository.loadInitial()
        }
    }

    fun consumeTransientEvent() {
        transientFlow.value = transientFlow.value.copy(transientEvent = null)
    }

    fun dismissFirestoreError() {
        transientFlow.value = transientFlow.value.copy(firestoreErrorMessage = null)
    }

    fun findModelById(modelId: String): ModelSpec? =
        uiState.value.allModels.firstOrNull { it.id == modelId }
            ?: registryRepository.findModelById(modelId)

    class Factory(
        private val userId: String,
        private val registryRepository: ModelRegistryRepository,
        private val favoritesRepository: FavoritesRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ModelHubViewModel(userId, registryRepository, favoritesRepository) as T
        }
    }
}
