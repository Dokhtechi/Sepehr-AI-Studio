package com.example.data.registry

import android.content.Context
import com.example.domain.model.ModelHubFilter
import com.example.domain.model.ModelRegistrySnapshot
import com.example.domain.model.ModelSpec
import com.example.domain.model.RegistrySource
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

sealed interface RegistryState {
    data object Loading : RegistryState
    data class Ready(val snapshot: ModelRegistrySnapshot) : RegistryState
    data class Error(val message: String) : RegistryState
}

class ModelRegistryRepository(
    private val context: Context,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .build()
) {
    private val cacheFile: File
        get() = File(context.filesDir, CACHE_FILE_NAME)

    private val _state = MutableStateFlow<RegistryState>(RegistryState.Loading)
    val state: StateFlow<RegistryState> = _state.asStateFlow()

    suspend fun loadInitial(): Result<ModelRegistrySnapshot> = withContext(Dispatchers.IO) {
        val cached = runCatching {
            if (cacheFile.exists()) {
                ModelRegistryParser.parse(cacheFile.readText(), RegistrySource.CACHED_REMOTE)
            } else {
                null
            }
        }.getOrNull()

        if (cached != null) {
            _state.value = RegistryState.Ready(cached)
            return@withContext Result.success(cached)
        }

        loadBundledSnapshot()
    }

    suspend fun refreshFromRemoteUrl(rawUrl: String): Result<ModelRegistrySnapshot> =
        withContext(Dispatchers.IO) {
            val trimmed = rawUrl.trim()
            if (!trimmed.startsWith("https://")) {
                return@withContext Result.failure(
                    IllegalArgumentException("Registry URL must use HTTPS.")
                )
            }

            runCatching {
                val request = Request.Builder()
                    .url(trimmed)
                    .header("Accept", "application/json")
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("HTTP ${response.code} while fetching model registry.")
                    }
                    val body = response.body?.string()
                        ?: throw IOException("Empty response body from registry URL.")
                    val parsed = ModelRegistryParser.parse(body, RegistrySource.LIVE_REMOTE)
                    val tempFile = File(context.filesDir, "$CACHE_FILE_NAME.tmp")
                    tempFile.writeText(body)
                    if (!tempFile.renameTo(cacheFile)) {
                        cacheFile.writeText(body)
                        tempFile.delete()
                    }
                    _state.value = RegistryState.Ready(parsed)
                    parsed
                }
            }
        }

    suspend fun resetToBundled(): Result<ModelRegistrySnapshot> = withContext(Dispatchers.IO) {
        runCatching { cacheFile.delete() }
        loadBundledSnapshot()
    }

    fun findModelById(modelId: String): ModelSpec? {
        val current = _state.value as? RegistryState.Ready ?: return null
        return current.snapshot.models.firstOrNull { it.id == modelId }
    }

    private fun loadBundledSnapshot(): Result<ModelRegistrySnapshot> {
        return runCatching {
            val json = context.assets.open(BUNDLED_ASSET_NAME)
                .bufferedReader()
                .use { it.readText() }
            val snapshot = ModelRegistryParser.parse(json, RegistrySource.BUNDLED_ASSET)
            _state.value = RegistryState.Ready(snapshot)
            snapshot
        }.onFailure { error ->
            _state.value = RegistryState.Error(error.message ?: "Failed to load Model Registry.")
        }
    }

    companion object {
        const val BUNDLED_ASSET_NAME = "model_registry.json"
        private const val CACHE_FILE_NAME = "cached_model_registry.json"

        fun filterModels(
            models: List<ModelSpec>,
            filter: ModelHubFilter,
            favoriteModelIds: Set<String>
        ): List<ModelSpec> {
            val query = filter.searchQuery.trim().lowercase()
            return models.filter { model ->
                val matchesCategory = filter.selectedCategory == null ||
                    model.category == filter.selectedCategory
                val matchesModality = filter.requiredModality == null ||
                    filter.requiredModality in model.inputModalities ||
                    filter.requiredModality in model.outputModalities
                val matchesAvailability = filter.availabilityFilter == null ||
                    model.availability == filter.availabilityFilter
                val matchesFavorites = !filter.favoritesOnly || model.id in favoriteModelIds
                val matchesQuery = query.isEmpty() ||
                    model.id.lowercase().contains(query) ||
                    model.apiModelId.lowercase().contains(query) ||
                    model.displayNameEn.lowercase().contains(query) ||
                    model.displayNameFa.lowercase().contains(query) ||
                    model.shortSummaryEn.lowercase().contains(query) ||
                    model.shortSummaryFa.lowercase().contains(query) ||
                    model.officialApi.lowercase().contains(query) ||
                    model.category.name.lowercase().contains(query)

                matchesCategory &&
                    matchesModality &&
                    matchesAvailability &&
                    matchesFavorites &&
                    matchesQuery
            }
        }
    }
}
