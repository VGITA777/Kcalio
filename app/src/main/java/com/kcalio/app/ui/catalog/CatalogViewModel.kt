package com.kcalio.app.ui.catalog

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.kcalio.app.data.repository.CustomFoodRepository
import com.kcalio.app.data.repository.DiaryRepository
import com.kcalio.app.data.repository.FoodCatalogRepository
import com.kcalio.app.domain.model.CatalogFilter
import com.kcalio.app.domain.model.CatalogFoodItem
import com.kcalio.app.domain.model.CustomFoodItem
import com.kcalio.app.domain.model.FoodOriginType
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.UnifiedFoodItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicLong

data class CatalogSnackbarEvent(
    val id: Long,
    val message: String,
)

data class CatalogUiState(
    val query: String = "",
    val selectedFilter: CatalogFilter = CatalogFilter.ALL,
    val items: List<UnifiedFoodItem> = emptyList(),
    val customFoods: List<CustomFoodItem> = emptyList(),
    val selectedItem: UnifiedFoodItem? = null,
    val targetDate: LocalDate = LocalDate.now(),
    val targetDateIso: String = targetDate.toString(),
    val defaultMealSlot: MealSlot = MealSlot.BREAKFAST,
    val isLoading: Boolean = true,
    val isSearching: Boolean = false,
    val snackbarEvent: CatalogSnackbarEvent? = null,
)

class CatalogViewModel(
    private val savedStateHandle: SavedStateHandle,
    private val foodCatalogRepository: FoodCatalogRepository,
    private val customFoodRepository: CustomFoodRepository,
    private val diaryRepository: DiaryRepository,
    targetDateIso: String? = null,
    initialMealSlotName: String? = null,
    private val todayProvider: () -> LocalDate = LocalDate::now,
) : ViewModel() {

    val targetDate: LocalDate = targetDateIso?.let(LocalDate::parse) ?: todayProvider()
    val defaultMealSlot: MealSlot = initialMealSlotName?.let { name ->
        runCatching { MealSlot.valueOf(name) }.getOrNull()
    } ?: MealSlot.BREAKFAST

    private val queryFlow: StateFlow<String> = savedStateHandle.getStateFlow(QUERY_KEY, "")
    private val filterFlow: StateFlow<CatalogFilter> = savedStateHandle.getStateFlow(
        FILTER_KEY,
        CatalogFilter.ALL,
    )
    private val refreshTrigger = MutableStateFlow(0L)
    private val selectedItemState = MutableStateFlow<UnifiedFoodItem?>(null)
    private val isSearchingFlow = MutableStateFlow(false)
    private val snackbarEvent = MutableStateFlow<CatalogSnackbarEvent?>(null)
    private val snackbarIdGenerator = AtomicLong(0L)

    @OptIn(FlowPreview::class)
    private val debouncedQueryFlow: Flow<String> = merge(
        flowOf(queryFlow.value),
        queryFlow.drop(1).debounce(SEARCH_DEBOUNCE_MS),
    ).distinctUntilChanged()

    private data class SearchPayload(
        val items: List<UnifiedFoodItem>,
        val customFoods: List<CustomFoodItem>,
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    private val searchResultsFlow: Flow<SearchPayload> = combine(
        debouncedQueryFlow,
        filterFlow,
        customFoodRepository.observeActiveCustomFoods(),
        foodCatalogRepository.observeCatalogFavoriteIds(),
        refreshTrigger,
    ) { query, filter, customFoods, _, _ ->
        Triple(query, filter, customFoods)
    }
        .onEach { isSearchingFlow.value = true }
        .mapLatest { (query, filter, customFoods) ->
            try {
                val results = foodCatalogRepository.searchFoods(
                    query = query,
                    filter = filter,
                    limit = DEFAULT_SEARCH_LIMIT,
                )
                SearchPayload(items = results, customFoods = customFoods)
            } finally {
                isSearchingFlow.value = false
            }
        }

    private data class UiMeta(
        val query: String,
        val filter: CatalogFilter,
        val selectedItem: UnifiedFoodItem?,
        val isSearching: Boolean,
        val snackbar: CatalogSnackbarEvent?,
    )

    private val uiMetaFlow = combine(
        queryFlow,
        filterFlow,
        selectedItemState,
        isSearchingFlow,
        snackbarEvent,
    ) { query, filter, selectedItem, isSearching, snackbar ->
        UiMeta(
            query = query,
            filter = filter,
            selectedItem = selectedItem,
            isSearching = isSearching,
            snackbar = snackbar,
        )
    }

    val uiState: StateFlow<CatalogUiState> = combine(
        searchResultsFlow,
        uiMetaFlow,
    ) { payload, meta ->
        val syncedSelection = meta.selectedItem?.let { current ->
            payload.items.firstOrNull {
                it.sourceType == current.sourceType && it.id == current.id
            } ?: when (current.sourceType) {
                FoodOriginType.CUSTOM -> {
                    val active = payload.customFoods.firstOrNull { it.id == current.id }
                    active?.let {
                        UnifiedFoodItem(
                            sourceType = FoodOriginType.CUSTOM,
                            id = it.id,
                            name = it.name,
                            brand = it.brand,
                            kcalPer100g = it.kcalPer100g,
                            proteinPer100g = it.proteinPer100g,
                            carbsPer100g = it.carbsPer100g,
                            fatPer100g = it.fatPer100g,
                            defaultServingLabel = it.defaultServingLabel,
                            defaultServingGrams = it.defaultServingGrams,
                            isFavorite = it.isFavorite,
                            lastLoggedAt = current.lastLoggedAt,
                        )
                    }
                }

                FoodOriginType.CATALOG -> current
            }
        }

        CatalogUiState(
            query = meta.query,
            selectedFilter = meta.filter,
            items = payload.items,
            customFoods = payload.customFoods,
            selectedItem = syncedSelection,
            targetDate = targetDate,
            targetDateIso = targetDate.toString(),
            defaultMealSlot = defaultMealSlot,
            isLoading = false,
            isSearching = meta.isSearching,
            snackbarEvent = meta.snackbar,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = CatalogUiState(
            query = queryFlow.value,
            selectedFilter = filterFlow.value,
            targetDate = targetDate,
            targetDateIso = targetDate.toString(),
            defaultMealSlot = defaultMealSlot,
            isLoading = true,
        ),
    )

    fun updateQuery(query: String) {
        savedStateHandle[QUERY_KEY] = query
    }

    fun selectFilter(filter: CatalogFilter) {
        savedStateHandle[FILTER_KEY] = filter
    }

    fun selectItem(item: UnifiedFoodItem?) {
        selectedItemState.value = item
    }

    fun toggleFavorite(item: UnifiedFoodItem) {
        val nextFavorite = !item.isFavorite
        viewModelScope.launch {
            try {
                when (item.sourceType) {
                    FoodOriginType.CATALOG -> foodCatalogRepository.setCatalogFavorite(
                        catalogFoodId = item.id,
                        isFavorite = nextFavorite,
                    )

                    FoodOriginType.CUSTOM -> foodCatalogRepository.setCustomFoodFavorite(
                        customFoodId = item.id,
                        isFavorite = nextFavorite,
                    )
                }
                if (selectedItemState.value?.let {
                        it.sourceType == item.sourceType && it.id == item.id
                    } == true
                ) {
                    selectedItemState.value = item.copy(isFavorite = nextFavorite)
                }
                refreshTrigger.value += 1L
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                emitSnackbar(e.message ?: "Could not update favorite")
            }
        }
    }

    fun logFood(
        item: UnifiedFoodItem,
        mealSlot: MealSlot,
        grams: Double,
        notes: String = "",
    ) {
        viewModelScope.launch {
            try {
                val trimmedNotes = notes.trim()
                when (item.sourceType) {
                    FoodOriginType.CATALOG -> diaryRepository.logCatalogFood(
                        date = targetDate,
                        mealSlot = mealSlot,
                        catalogFoodId = item.id,
                        grams = grams,
                        notes = trimmedNotes,
                        catalogFoodOverride = CatalogFoodItem(
                            id = item.id,
                            name = item.name,
                            brand = item.brand,
                            kcalPer100g = item.kcalPer100g,
                            proteinPer100g = item.proteinPer100g,
                            carbsPer100g = item.carbsPer100g,
                            fatPer100g = item.fatPer100g,
                            defaultServingLabel = item.defaultServingLabel,
                            defaultServingGrams = item.defaultServingGrams,
                            isFavorite = item.isFavorite,
                        ),
                    )

                    FoodOriginType.CUSTOM -> diaryRepository.logCustomFood(
                        date = targetDate,
                        mealSlot = mealSlot,
                        customFoodId = item.id,
                        grams = grams,
                        notes = trimmedNotes,
                    )
                }
                refreshTrigger.value += 1L
                emitSnackbar("Logged ${item.name} to ${mealSlot.displayName}")
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                emitSnackbar(e.message ?: "Could not log food")
            }
        }
    }

    fun createCustomFood(
        name: String,
        brand: String = "",
        kcalPer100g: Double,
        proteinPer100g: Double,
        carbsPer100g: Double,
        fatPer100g: Double,
        defaultServingLabel: String = "100g",
        defaultServingGrams: Double = 100.0,
        isFavorite: Boolean = false,
    ) {
        viewModelScope.launch {
            try {
                val trimmedName = name.trim()
                customFoodRepository.createCustomFood(
                    name = trimmedName,
                    brand = brand.trim(),
                    kcalPer100g = kcalPer100g,
                    proteinPer100g = proteinPer100g,
                    carbsPer100g = carbsPer100g,
                    fatPer100g = fatPer100g,
                    defaultServingLabel = defaultServingLabel.trim().ifEmpty { "100g" },
                    defaultServingGrams = defaultServingGrams,
                    isFavorite = isFavorite,
                )
                refreshTrigger.value += 1L
                emitSnackbar("Saved custom food $trimmedName")
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                emitSnackbar(e.message ?: "Could not save custom food")
            }
        }
    }

    fun updateCustomFood(
        id: Long,
        name: String,
        brand: String = "",
        kcalPer100g: Double,
        proteinPer100g: Double,
        carbsPer100g: Double,
        fatPer100g: Double,
        defaultServingLabel: String = "100g",
        defaultServingGrams: Double = 100.0,
    ) {
        viewModelScope.launch {
            try {
                val trimmedName = name.trim()
                customFoodRepository.updateCustomFood(
                    id = id,
                    name = trimmedName,
                    brand = brand.trim(),
                    kcalPer100g = kcalPer100g,
                    proteinPer100g = proteinPer100g,
                    carbsPer100g = carbsPer100g,
                    fatPer100g = fatPer100g,
                    defaultServingLabel = defaultServingLabel.trim().ifEmpty { "100g" },
                    defaultServingGrams = defaultServingGrams,
                )
                refreshTrigger.value += 1L
                emitSnackbar("Updated $trimmedName")
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                emitSnackbar(e.message ?: "Could not update custom food")
            }
        }
    }

    fun softDeleteCustomFood(id: Long) {
        viewModelScope.launch {
            try {
                customFoodRepository.softDeleteCustomFood(id)
                if (selectedItemState.value?.let {
                        it.sourceType == FoodOriginType.CUSTOM && it.id == id
                    } == true
                ) {
                    selectedItemState.value = null
                }
                refreshTrigger.value += 1L
                emitSnackbar("Custom food archived")
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                emitSnackbar(e.message ?: "Could not archive custom food")
            }
        }
    }

    fun hardDeleteCustomFood(id: Long) {
        viewModelScope.launch {
            try {
                customFoodRepository.hardDeleteCustomFood(id)
                if (selectedItemState.value?.let {
                        it.sourceType == FoodOriginType.CUSTOM && it.id == id
                    } == true
                ) {
                    selectedItemState.value = null
                }
                refreshTrigger.value += 1L
                emitSnackbar("Custom food deleted")
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                emitSnackbar(e.message ?: "Could not delete custom food")
            }
        }
    }

    fun consumeSnackbarEvent(eventId: Long) {
        if (snackbarEvent.value?.id == eventId) {
            snackbarEvent.value = null
        }
    }

    private fun emitSnackbar(message: String) {
        snackbarEvent.value = CatalogSnackbarEvent(
            id = snackbarIdGenerator.incrementAndGet(),
            message = message,
        )
    }

    companion object {
        const val QUERY_KEY = "catalog_search_query"
        const val FILTER_KEY = "catalog_filter"
        const val SEARCH_DEBOUNCE_MS = 200L
        const val DEFAULT_SEARCH_LIMIT = 60

        fun factory(
            foodCatalogRepository: FoodCatalogRepository,
            customFoodRepository: CustomFoodRepository,
            diaryRepository: DiaryRepository,
            targetDateIso: String? = null,
            initialMealSlotName: String? = null,
            todayProvider: () -> LocalDate = LocalDate::now,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(
                modelClass: Class<T>,
                extras: CreationExtras,
            ): T {
                require(modelClass.isAssignableFrom(CatalogViewModel::class.java)) {
                    "Unknown ViewModel class: ${modelClass.name}"
                }
                val savedStateHandle = extras.createSavedStateHandle()
                return CatalogViewModel(
                    savedStateHandle = savedStateHandle,
                    foodCatalogRepository = foodCatalogRepository,
                    customFoodRepository = customFoodRepository,
                    diaryRepository = diaryRepository,
                    targetDateIso = targetDateIso,
                    initialMealSlotName = initialMealSlotName,
                    todayProvider = todayProvider,
                ) as T
            }
        }
    }
}
