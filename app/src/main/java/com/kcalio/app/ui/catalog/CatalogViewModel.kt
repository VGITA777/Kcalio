package com.kcalio.app.ui.catalog

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.kcalio.app.data.local.isSqliteException
import com.kcalio.app.data.repository.CustomFoodRepository
import com.kcalio.app.data.repository.DiaryRepository
import com.kcalio.app.data.repository.FoodCatalogRepository
import com.kcalio.app.domain.model.CatalogFilter
import com.kcalio.app.domain.model.CatalogFoodItem
import com.kcalio.app.domain.model.CustomFoodItem
import com.kcalio.app.domain.model.FoodOriginType
import com.kcalio.app.domain.model.FoodPortion
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.PortionUnitNormalizer
import com.kcalio.app.domain.model.UnifiedFoodItem
import com.kcalio.app.domain.model.legacyServingToPortions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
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
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

data class CatalogSnackbarEvent(
    val id: Long,
    val message: String,
)

data class CatalogDisplayRow(
    val item: UnifiedFoodItem,
    val key: String,
    val kcalText: String,
    val unitText: String,
    val subtitleText: String?,
    val proteinText: String,
    val carbsText: String,
    val fatText: String,
    val isCustom: Boolean,
    val macroText: String = buildCatalogMacroPlainText(proteinText, carbsText, fatText),
    val carbsDotIndex: Int = macroText.indexOf('●', startIndex = 1),
    val fatDotIndex: Int = macroText.indexOf('●', startIndex = (carbsDotIndex + 1).coerceAtLeast(1)),
    val favoriteContentDescription: String = if (item.isFavorite) {
        "Remove ${item.name} from favorites"
    } else {
        "Add ${item.name} to favorites"
    },
)

internal fun buildCatalogMacroPlainText(
    proteinText: String,
    carbsText: String,
    fatText: String,
): String = buildString(32) {
    append("●\u00A0P\u00A0")
    append(proteinText)
    append("g  ●\u00A0C\u00A0")
    append(carbsText)
    append("g  ●\u00A0F\u00A0")
    append(fatText)
    append('g')
}

internal fun UnifiedFoodItem.toDisplayRow(): CatalogDisplayRow {
    val readout = formatCatalogRowReadout(this)
    val subtitle = formatCatalogRowSubtitle(this)
    val servingScale = (defaultServingGrams.takeIf { it > 0.0 } ?: 100.0) / 100.0
    val proteinText = formatCompactMacroGrams(proteinPer100g * servingScale)
    val carbsText = formatCompactMacroGrams(carbsPer100g * servingScale)
    val fatText = formatCompactMacroGrams(fatPer100g * servingScale)
    val macroText = buildCatalogMacroPlainText(proteinText, carbsText, fatText)
    val carbsDotIndex = macroText.indexOf('●', startIndex = 1)
    val fatDotIndex = macroText.indexOf('●', startIndex = (carbsDotIndex + 1).coerceAtLeast(1))
    return CatalogDisplayRow(
        item = this,
        key = "${sourceType.name}_$id",
        kcalText = readout.kcalText,
        unitText = readout.unitText,
        subtitleText = subtitle,
        proteinText = proteinText,
        carbsText = carbsText,
        fatText = fatText,
        isCustom = sourceType == FoodOriginType.CUSTOM,
        macroText = macroText,
        carbsDotIndex = carbsDotIndex,
        fatDotIndex = fatDotIndex,
        favoriteContentDescription = if (isFavorite) {
            "Remove $name from favorites"
        } else {
            "Add $name to favorites"
        },
    )
}

data class CatalogUiState(
    val query: String = "",
    val appliedQuery: String = query,
    val selectedFilter: CatalogFilter = CatalogFilter.ALL,
    val items: List<UnifiedFoodItem> = emptyList(),
    val displayRows: List<CatalogDisplayRow> = items.map { it.toDisplayRow() },
    val customRows: List<CatalogDisplayRow> = emptyList(),
    val catalogRows: List<CatalogDisplayRow> = emptyList(),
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
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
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
    private var portionHydrationJob: Job? = null
    private val snackbarEvent = MutableStateFlow<CatalogSnackbarEvent?>(null)
    private val snackbarIdGenerator = AtomicLong(0L)

    @OptIn(FlowPreview::class)
    private val debouncedQueryFlow: Flow<String> = merge(
        flowOf(queryFlow.value),
        queryFlow.drop(1).debounce(SEARCH_DEBOUNCE_MS),
    ).distinctUntilChanged()

    private data class SearchPayload(
        val appliedQuery: String,
        val appliedFilter: CatalogFilter,
        val items: List<UnifiedFoodItem>,
        val displayRows: List<CatalogDisplayRow>,
        val customRows: List<CatalogDisplayRow>,
        val catalogRows: List<CatalogDisplayRow>,
        val customFoods: List<CustomFoodItem>,
        val rowsByKey: Map<String, CatalogDisplayRow>,
    )

    @Volatile
    private var lastSearchPayload: SearchPayload? = null

    private fun buildSearchPayload(
        query: String,
        filter: CatalogFilter,
        items: List<UnifiedFoodItem>,
        customFoods: List<CustomFoodItem>,
        previous: SearchPayload? = null,
    ): SearchPayload {
        val previousByKey = previous?.rowsByKey
        val shouldSplit = filter == CatalogFilter.ALL && query.isBlank()
        val displayRows = ArrayList<CatalogDisplayRow>(items.size)
        val rowsByKey = HashMap<String, CatalogDisplayRow>(items.size * 2)
        val customRows = if (shouldSplit) ArrayList<CatalogDisplayRow>() else emptyList()
        val catalogRows = if (shouldSplit) ArrayList<CatalogDisplayRow>() else emptyList()
        var allReused = previous != null &&
            previous.appliedQuery == query &&
            previous.appliedFilter == filter &&
            previous.displayRows.size == items.size

        for (i in items.indices) {
            val candidate = items[i]
            val key = "${candidate.sourceType.name}_${candidate.id}"
            val cached = previousByKey?.get(key)
            val row = if (cached != null && cached.item == candidate) {
                cached
            } else {
                candidate.toDisplayRow()
            }
            if (allReused && previous!!.displayRows[i] !== row) {
                allReused = false
            }
            displayRows.add(row)
            rowsByKey[key] = row
            if (shouldSplit) {
                if (row.isCustom) {
                    (customRows as ArrayList<CatalogDisplayRow>).add(row)
                } else {
                    (catalogRows as ArrayList<CatalogDisplayRow>).add(row)
                }
            }
        }

        if (allReused && previous != null) {
            val sameCustomFoods = previous.customFoods == customFoods
            return if (sameCustomFoods) {
                previous
            } else {
                previous.copy(customFoods = customFoods)
            }
        }

        return SearchPayload(
            appliedQuery = query,
            appliedFilter = filter,
            items = items,
            displayRows = displayRows,
            customRows = customRows,
            catalogRows = catalogRows,
            customFoods = customFoods,
            rowsByKey = rowsByKey,
        )
    }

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
        .mapLatest { (query, filter, customFoods) ->
            val results = try {
                foodCatalogRepository.searchFoods(
                    query = query,
                    filter = filter,
                    limit = DEFAULT_SEARCH_LIMIT,
                )
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                if (t.isSqliteException()) emptyList() else throw t
            }
            withContext(computeDispatcher) {
                buildSearchPayload(
                    query = query,
                    filter = filter,
                    items = results,
                    customFoods = customFoods,
                    previous = lastSearchPayload,
                ).also { built ->
                    lastSearchPayload = built
                    if (query.isBlank() && filter == CatalogFilter.ALL) {
                        warmDefaultBrowseCache.set(
                            WarmDefaultBrowsePayload(
                                sourceItems = built.items,
                                displayRows = built.displayRows,
                                customRows = built.customRows,
                                catalogRows = built.catalogRows,
                                customFoods = built.customFoods,
                                rowsByKey = built.rowsByKey,
                            ),
                        )
                    }
                }
            }
        }

    private data class UiMeta(
        val query: String,
        val filter: CatalogFilter,
        val selectedItem: UnifiedFoodItem?,
        val snackbar: CatalogSnackbarEvent?,
    )

    private val uiMetaFlow = combine(
        queryFlow,
        filterFlow,
        selectedItemState,
        snackbarEvent,
    ) { query, filter, selectedItem, snackbar ->
        UiMeta(
            query = query,
            filter = filter,
            selectedItem = selectedItem,
            snackbar = snackbar,
        )
    }

    private val initialUiState: CatalogUiState = run {
        val initialQuery = queryFlow.value
        val initialFilter = filterFlow.value
        val cachedItems = if (initialQuery.isBlank() && initialFilter == CatalogFilter.ALL) {
            foodCatalogRepository.getCachedDefaultBrowse()
        } else {
            null
        }
        if (cachedItems != null) {
            val prewarmed = warmDefaultBrowseCache.get()
            val payload = if (
                prewarmed != null &&
                (prewarmed.sourceItems === cachedItems || prewarmed.sourceItems == cachedItems)
            ) {
                prewarmed.toSearchPayload()
            } else {
                buildSearchPayload(
                    query = initialQuery,
                    filter = initialFilter,
                    items = cachedItems,
                    customFoods = emptyList(),
                )
            }
            lastSearchPayload = payload
            CatalogUiState(
                query = initialQuery,
                appliedQuery = initialQuery,
                selectedFilter = initialFilter,
                items = payload.items,
                displayRows = payload.displayRows,
                customRows = payload.customRows,
                catalogRows = payload.catalogRows,
                customFoods = payload.customFoods,
                targetDate = targetDate,
                targetDateIso = targetDate.toString(),
                defaultMealSlot = defaultMealSlot,
                isLoading = false,
            )
        } else {
            CatalogUiState(
                query = initialQuery,
                appliedQuery = initialQuery,
                selectedFilter = initialFilter,
                targetDate = targetDate,
                targetDateIso = targetDate.toString(),
                defaultMealSlot = defaultMealSlot,
                isLoading = true,
            )
        }
    }

    val uiState: StateFlow<CatalogUiState> = combine(
        searchResultsFlow,
        uiMetaFlow,
    ) { payload, meta ->
        val syncedSelection = meta.selectedItem?.let { current ->
            val matchedFromSearch = payload.rowsByKey["${current.sourceType.name}_${current.id}"]?.item
            when (current.sourceType) {
                FoodOriginType.CUSTOM -> {
                    val matchedCustom = payload.customFoods.firstOrNull { it.id == current.id }
                    when {
                        matchedCustom != null -> {
                            (matchedFromSearch ?: current).copy(
                                name = matchedCustom.name,
                                brand = matchedCustom.brand,
                                kcalPer100g = matchedCustom.kcalPer100g,
                                proteinPer100g = matchedCustom.proteinPer100g,
                                carbsPer100g = matchedCustom.carbsPer100g,
                                fatPer100g = matchedCustom.fatPer100g,
                                portions = matchedCustom.portions,
                                isFavorite = matchedCustom.isFavorite,
                            )
                        }

                        matchedFromSearch != null -> {
                            val mergedPortions = if (current.portions.size > matchedFromSearch.portions.size) {
                                current.portions
                            } else {
                                matchedFromSearch.portions
                            }
                            matchedFromSearch.copy(portions = mergedPortions)
                        }

                        else -> null
                    }
                }

                FoodOriginType.CATALOG -> {
                    if (matchedFromSearch != null) {
                        val mergedPortions = if (current.portions.size > matchedFromSearch.portions.size) {
                            current.portions
                        } else {
                            matchedFromSearch.portions
                        }
                        matchedFromSearch.copy(portions = mergedPortions)
                    } else {
                        current
                    }
                }
            }
        }

        CatalogUiState(
            query = meta.query,
            appliedQuery = payload.appliedQuery,
            selectedFilter = meta.filter,
            items = payload.items,
            displayRows = payload.displayRows,
            customRows = payload.customRows,
            catalogRows = payload.catalogRows,
            customFoods = payload.customFoods,
            selectedItem = syncedSelection,
            targetDate = targetDate,
            targetDateIso = targetDate.toString(),
            defaultMealSlot = defaultMealSlot,
            isLoading = false,
            isSearching = false,
            snackbarEvent = meta.snackbar,
        )
    }.distinctUntilChanged().stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = initialUiState,
    )

    fun updateQuery(query: String) {
        savedStateHandle[QUERY_KEY] = query
    }

    fun selectFilter(filter: CatalogFilter) {
        savedStateHandle[FILTER_KEY] = filter
    }

    fun selectItem(item: UnifiedFoodItem?) {
        portionHydrationJob?.cancel()
        selectedItemState.value = item
        if (item == null) return
        portionHydrationJob = viewModelScope.launch {
            try {
                val fullPortions = foodCatalogRepository.getPortionsForFood(
                    sourceType = item.sourceType,
                    foodId = item.id,
                )
                if (fullPortions.isNotEmpty()) {
                    val current = selectedItemState.value
                    if (current != null &&
                        current.sourceType == item.sourceType &&
                        current.id == item.id
                    ) {
                        selectedItemState.value = current.copy(portions = fullPortions)
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                // Keep default portion from search item if full portion hydration fails.
            }
        }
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
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                emitSnackbar(e.message ?: "Could not update favorite")
            }
        }
    }

    fun logFood(
        item: UnifiedFoodItem,
        quantity: Double,
        unit: String,
        grams: Double,
        mealSlot: MealSlot,
        notes: String = "",
    ) {
        viewModelScope.launch {
            try {
                val trimmedNotes = notes.trim()
                val isGram = PortionUnitNormalizer.isGramUnit(unit)
                val portionQuantity = if (isGram) null else quantity
                val portionUnit = if (isGram) null else PortionUnitNormalizer.normalizeUnitLabel(unit)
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
                            portions = item.portions,
                            isFavorite = item.isFavorite,
                        ),
                        portionQuantity = portionQuantity,
                        portionUnit = portionUnit,
                    )

                    FoodOriginType.CUSTOM -> diaryRepository.logCustomFood(
                        date = targetDate,
                        mealSlot = mealSlot,
                        customFoodId = item.id,
                        grams = grams,
                        notes = trimmedNotes,
                        portionQuantity = portionQuantity,
                        portionUnit = portionUnit,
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

    @Deprecated("Use logFood with quantity and unit parameters")
    fun logFood(
        item: UnifiedFoodItem,
        mealSlot: MealSlot,
        grams: Double,
        notes: String = "",
    ) {
        logFood(
            item = item,
            quantity = grams,
            unit = "g",
            grams = grams,
            mealSlot = mealSlot,
            notes = notes,
        )
    }

    fun createCustomFood(
        name: String,
        brand: String = "",
        kcalPer100g: Double,
        proteinPer100g: Double,
        carbsPer100g: Double,
        fatPer100g: Double,
        portions: List<FoodPortion> = emptyList(),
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
                    portions = portions,
                    isFavorite = isFavorite,
                )
                emitSnackbar("Saved custom food $trimmedName")
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                emitSnackbar(e.message ?: "Could not save custom food")
            }
        }
    }

    @Deprecated("Use createCustomFood with portions: List<FoodPortion>")
    fun createCustomFood(
        name: String,
        brand: String = "",
        kcalPer100g: Double,
        proteinPer100g: Double,
        carbsPer100g: Double,
        fatPer100g: Double,
        defaultServingLabel: String,
        defaultServingGrams: Double,
        isFavorite: Boolean = false,
    ) {
        createCustomFood(
            name = name,
            brand = brand,
            kcalPer100g = kcalPer100g,
            proteinPer100g = proteinPer100g,
            carbsPer100g = carbsPer100g,
            fatPer100g = fatPer100g,
            portions = legacyServingToPortions(defaultServingLabel, defaultServingGrams),
            isFavorite = isFavorite,
        )
    }

    fun updateCustomFood(
        id: Long,
        name: String,
        brand: String = "",
        kcalPer100g: Double,
        proteinPer100g: Double,
        carbsPer100g: Double,
        fatPer100g: Double,
        portions: List<FoodPortion> = emptyList(),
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
                    portions = portions,
                )
                emitSnackbar("Updated $trimmedName")
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                emitSnackbar(e.message ?: "Could not update custom food")
            }
        }
    }

    @Deprecated("Use updateCustomFood with portions: List<FoodPortion>")
    fun updateCustomFood(
        id: Long,
        name: String,
        brand: String = "",
        kcalPer100g: Double,
        proteinPer100g: Double,
        carbsPer100g: Double,
        fatPer100g: Double,
        defaultServingLabel: String,
        defaultServingGrams: Double,
    ) {
        updateCustomFood(
            id = id,
            name = name,
            brand = brand,
            kcalPer100g = kcalPer100g,
            proteinPer100g = proteinPer100g,
            carbsPer100g = carbsPer100g,
            fatPer100g = fatPer100g,
            portions = legacyServingToPortions(defaultServingLabel, defaultServingGrams),
        )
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

    private class WarmDefaultBrowsePayload(
        val sourceItems: List<UnifiedFoodItem>,
        val displayRows: List<CatalogDisplayRow>,
        val customRows: List<CatalogDisplayRow>,
        val catalogRows: List<CatalogDisplayRow>,
        val customFoods: List<CustomFoodItem>,
        val rowsByKey: Map<String, CatalogDisplayRow>,
    ) {
        fun toSearchPayload(): SearchPayload = SearchPayload(
            appliedQuery = "",
            appliedFilter = CatalogFilter.ALL,
            items = sourceItems,
            displayRows = displayRows,
            customRows = customRows,
            catalogRows = catalogRows,
            customFoods = customFoods,
            rowsByKey = rowsByKey,
        )
    }

    companion object {
        const val QUERY_KEY = "catalog_search_query"
        const val FILTER_KEY = "catalog_filter"
        const val SEARCH_DEBOUNCE_MS = 200L
        const val DEFAULT_SEARCH_LIMIT = 60

        private val warmDefaultBrowseCache = AtomicReference<WarmDefaultBrowsePayload?>(null)

        /**
         * Precomputes formatted [CatalogDisplayRow]s off the main thread right after
         * `FoodCatalogRepository.warmUpDefaultBrowse()` so opening Food Catalog performs
         * zero row formatting on the UI thread on frame 1.
         */
        fun prewarmDefaultBrowsePayload(items: List<UnifiedFoodItem>?) {
            if (items == null) {
                warmDefaultBrowseCache.set(null)
                return
            }
            val displayRows = ArrayList<CatalogDisplayRow>(items.size)
            val customRows = ArrayList<CatalogDisplayRow>()
            val catalogRows = ArrayList<CatalogDisplayRow>(items.size)
            val rowsByKey = HashMap<String, CatalogDisplayRow>(items.size * 2)
            for (i in items.indices) {
                val row = items[i].toDisplayRow()
                displayRows.add(row)
                rowsByKey[row.key] = row
                if (row.isCustom) {
                    customRows.add(row)
                } else {
                    catalogRows.add(row)
                }
            }
            warmDefaultBrowseCache.set(
                WarmDefaultBrowsePayload(
                    sourceItems = items,
                    displayRows = displayRows,
                    customRows = customRows,
                    catalogRows = catalogRows,
                    customFoods = emptyList(),
                    rowsByKey = rowsByKey,
                ),
            )
        }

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
