package com.kcalio.app.domain.usecase

import com.kcalio.app.data.local.Fts5QuerySanitizer
import com.kcalio.app.data.local.isSqliteException
import com.kcalio.app.data.local.catalog.CatalogDao
import com.kcalio.app.data.local.catalog.CatalogFoodWithDefaultPortionRow
import com.kcalio.app.data.repository.ValidationGuards
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.CatalogMatchSnapshot
import com.kcalio.app.domain.model.FoodPortion
import com.kcalio.app.domain.model.ParsedFoodItem
import com.kcalio.app.domain.model.ParsedMealResult
import com.kcalio.app.domain.model.PortionUnitNormalizer
import com.kcalio.app.domain.model.ReviewMealItem
import kotlinx.coroutines.CancellationException
import java.text.Normalizer
import java.util.Locale
import java.util.UUID

class ReconcileAiItemsWithCatalogUseCase(
    private val catalogDao: CatalogDao,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
) {

    suspend operator fun invoke(
        result: ParsedMealResult,
        originEngine: AiSource = AiSource.CLOUD_BYOK,
    ): List<ReviewMealItem> = invoke(result.items, originEngine)

    suspend operator fun invoke(
        items: List<ParsedFoodItem>,
        originEngine: AiSource = AiSource.CLOUD_BYOK,
    ): List<ReviewMealItem> {
        return items.map { item -> reconcileItem(item, originEngine) }
    }

    private suspend fun reconcileItem(
        item: ParsedFoodItem,
        originEngine: AiSource,
    ): ReviewMealItem {
        val localId = idGenerator()
        if (!item.estimatedGrams.isFinite() ||
            item.estimatedGrams <= 0.0 ||
            item.estimatedGrams > ValidationGuards.MAX_DOMAIN_REAL
        ) {
            return item.toUnlinkedReviewItem(localId, originEngine)
        }

        val queryTokens = extractNormalizedTokens(item.name)
        if (queryTokens.size !in MIN_QUERY_TOKENS..MAX_QUERY_TOKENS) {
            return item.toUnlinkedReviewItem(localId, originEngine)
        }

        val sanitizedQuery = Fts5QuerySanitizer.sanitize(item.name)
            ?: return item.toUnlinkedReviewItem(localId, originEngine)

        val candidates = try {
            catalogDao.searchFts(sanitizedQuery, limit = CANDIDATE_FETCH_LIMIT)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            if (t.isSqliteException()) emptyList() else throw t
        }
        if (candidates.isEmpty()) {
            return item.toUnlinkedReviewItem(localId, originEngine)
        }

        val bestMatch = selectBestCandidate(
            queryTokens = queryTokens,
            estimatedGrams = item.estimatedGrams,
            candidates = candidates,
        ) ?: return item.toUnlinkedReviewItem(localId, originEngine)

        val catalogPortions = catalogDao.getPortionsForFood(bestMatch.entity.id)
            .sortedBy { it.sortOrder }
            .map { entity ->
                FoodPortion(
                    id = entity.id,
                    unitLabel = entity.unitLabel,
                    gramsPerUnit = entity.gramsPerUnit,
                    defaultQuantity = entity.defaultQuantity,
                    sortOrder = entity.sortOrder,
                    isUniversal = false,
                )
            }
        val resolution = resolveCatalogPortionSelection(
            item = item,
            catalogPortions = catalogPortions,
        )

        return ReviewMealItem(
            localId = localId,
            included = true,
            name = bestMatch.entity.name,
            estimatedGrams = item.estimatedGrams,
            kcal = bestMatch.scaledKcal,
            proteinG = bestMatch.scaledProtein,
            carbsG = bestMatch.scaledCarbs,
            fatG = bestMatch.scaledFat,
            assumptions = item.assumptions,
            confidence = item.confidence,
            originEngine = originEngine,
            catalogMatch = CatalogMatchSnapshot(
                catalogFoodId = bestMatch.entity.id,
                originalName = bestMatch.entity.name,
                kcalPer100g = bestMatch.entity.kcalPer100g,
                proteinPer100g = bestMatch.entity.proteinPer100g,
                carbsPer100g = bestMatch.entity.carbsPer100g,
                fatPer100g = bestMatch.entity.fatPer100g,
                portions = catalogPortions,
            ),
            isModifiedFromCatalog = false,
            saveToMyFoods = false,
            servingQuantity = resolution.servingQuantity,
            servingUnit = resolution.servingUnit,
            availablePortions = resolution.availablePortions,
        )
    }

    private fun resolveCatalogPortionSelection(
        item: ParsedFoodItem,
        catalogPortions: List<FoodPortion>,
    ): CatalogPortionResolution {
        val baseAvailablePortions = PortionUnitNormalizer.buildAvailablePortions(catalogPortions)
        val normalizedAiUnit = item.servingUnit
            ?.let { PortionUnitNormalizer.normalizeUnitLabel(it) }
            ?.takeIf { it.isNotEmpty() && !ValidationGuards.isPureNumericOrFraction(it) }
        val aiQuantity = item.servingQuantity?.takeIf {
            it.isFinite() && it > 0.0 && it <= ValidationGuards.MAX_DOMAIN_REAL
        }

        if (normalizedAiUnit != null && PortionUnitNormalizer.isGramUnit(normalizedAiUnit)) {
            return CatalogPortionResolution(
                servingQuantity = null,
                servingUnit = null,
                availablePortions = baseAvailablePortions,
            )
        }

        if (normalizedAiUnit != null && aiQuantity != null) {
            val matchedAvailable = baseAvailablePortions.firstOrNull {
                it.unitLabel.equals(normalizedAiUnit, ignoreCase = true)
            }
            if (matchedAvailable != null) {
                return CatalogPortionResolution(
                    servingQuantity = aiQuantity,
                    servingUnit = matchedAvailable.unitLabel,
                    availablePortions = baseAvailablePortions,
                )
            }

            val gramsPerUnit = item.estimatedGrams / aiQuantity
            if (gramsPerUnit.isFinite() &&
                gramsPerUnit >= ValidationGuards.MIN_SERVING_GRAMS &&
                gramsPerUnit <= ValidationGuards.MAX_DOMAIN_REAL
            ) {
                val nextSort = (catalogPortions.maxOfOrNull { it.sortOrder } ?: -1) + 1
                val detectedPortion = FoodPortion(
                    id = 0L,
                    unitLabel = normalizedAiUnit,
                    gramsPerUnit = gramsPerUnit,
                    defaultQuantity = aiQuantity,
                    sortOrder = nextSort,
                    isUniversal = false,
                )
                return CatalogPortionResolution(
                    servingQuantity = aiQuantity,
                    servingUnit = normalizedAiUnit,
                    availablePortions = PortionUnitNormalizer.buildAvailablePortions(
                        catalogPortions + detectedPortion
                    ),
                )
            }
        }

        if (normalizedAiUnit != null && aiQuantity == null) {
            val matchedCatalog = catalogPortions.firstOrNull {
                it.unitLabel.equals(normalizedAiUnit, ignoreCase = true)
            }
            if (matchedCatalog != null) {
                val computedQty = computeQuantityForPortion(item.estimatedGrams, matchedCatalog)
                if (computedQty != null) {
                    return CatalogPortionResolution(
                        servingQuantity = computedQty,
                        servingUnit = matchedCatalog.unitLabel,
                        availablePortions = baseAvailablePortions,
                    )
                }
            }
        }

        val defaultPortion = catalogPortions.firstOrNull()
        if (defaultPortion != null) {
            val computedQty = computeQuantityForPortion(item.estimatedGrams, defaultPortion)
            if (computedQty != null) {
                return CatalogPortionResolution(
                    servingQuantity = computedQty,
                    servingUnit = defaultPortion.unitLabel,
                    availablePortions = baseAvailablePortions,
                )
            }
        }

        return CatalogPortionResolution(
            servingQuantity = null,
            servingUnit = null,
            availablePortions = baseAvailablePortions,
        )
    }

    private fun computeQuantityForPortion(
        estimatedGrams: Double,
        portion: FoodPortion,
    ): Double? {
        if (!portion.gramsPerUnit.isFinite() || portion.gramsPerUnit < ValidationGuards.MIN_SERVING_GRAMS) {
            return null
        }
        val qty = estimatedGrams / portion.gramsPerUnit
        return qty.takeIf { it.isFinite() && it > 0.0 && it <= ValidationGuards.MAX_DOMAIN_REAL }
    }

    private fun selectBestCandidate(
        queryTokens: List<String>,
        estimatedGrams: Double,
        candidates: List<CatalogFoodWithDefaultPortionRow>,
    ): MatchedCandidate? {
        val scale = estimatedGrams / 100.0
        var best: MatchedCandidate? = null

        candidates.forEachIndexed { index, candidate ->
            if (!isValidCatalogCandidate(candidate)) return@forEachIndexed

            val candidateTokens = extractNormalizedTokens(candidate.name)
            if (candidateTokens.isEmpty()) return@forEachIndexed
            if (candidateTokens.size > queryTokens.size + MAX_EXTRA_CANDIDATE_TOKENS) {
                return@forEachIndexed
            }

            var exactMatches = 0
            for (qToken in queryTokens) {
                var matched = false
                var exact = false
                for (cToken in candidateTokens) {
                    if (cToken == qToken) {
                        matched = true
                        exact = true
                        break
                    } else if (cToken.startsWith(qToken)) {
                        matched = true
                    }
                }
                if (!matched) return@forEachIndexed
                if (exact) exactMatches++
            }

            val scaledKcal = candidate.kcalPer100g * scale
            val scaledProtein = candidate.proteinPer100g * scale
            val scaledCarbs = candidate.carbsPer100g * scale
            val scaledFat = candidate.fatPer100g * scale
            if (!areValidNutritionValues(scaledKcal, scaledProtein, scaledCarbs, scaledFat)) {
                return@forEachIndexed
            }

            val matched = MatchedCandidate(
                entity = candidate,
                extraTokens = candidateTokens.size - queryTokens.size,
                exactMatchCount = exactMatches,
                ftsOrder = index,
                scaledKcal = scaledKcal,
                scaledProtein = scaledProtein,
                scaledCarbs = scaledCarbs,
                scaledFat = scaledFat,
            )

            if (best == null || isBetterCandidate(matched, best)) {
                best = matched
            }
        }

        return best
    }

    private fun isBetterCandidate(candidate: MatchedCandidate, currentBest: MatchedCandidate): Boolean {
        if (candidate.extraTokens != currentBest.extraTokens) {
            return candidate.extraTokens < currentBest.extraTokens
        }
        if (candidate.exactMatchCount != currentBest.exactMatchCount) {
            return candidate.exactMatchCount > currentBest.exactMatchCount
        }
        return candidate.ftsOrder < currentBest.ftsOrder
    }

    private fun isValidCatalogCandidate(candidate: CatalogFoodWithDefaultPortionRow): Boolean {
        return candidate.id > 0L &&
            candidate.name.isNotBlank() &&
            areValidNutritionValues(
                candidate.kcalPer100g,
                candidate.proteinPer100g,
                candidate.carbsPer100g,
                candidate.fatPer100g,
            )
    }

    private fun areValidNutritionValues(
        kcal: Double,
        protein: Double,
        carbs: Double,
        fat: Double,
    ): Boolean {
        return isValidDomainReal(kcal) &&
            isValidDomainReal(protein) &&
            isValidDomainReal(carbs) &&
            isValidDomainReal(fat)
    }

    private fun isValidDomainReal(value: Double): Boolean {
        return value.isFinite() && value >= 0.0 && value <= ValidationGuards.MAX_DOMAIN_REAL
    }

    private fun ParsedFoodItem.toUnlinkedReviewItem(
        localId: String,
        originEngine: AiSource,
    ): ReviewMealItem {
        val validGrams = estimatedGrams.isFinite() &&
            estimatedGrams > 0.0 &&
            estimatedGrams <= ValidationGuards.MAX_DOMAIN_REAL
        val normalizedAiUnit = servingUnit
            ?.let { PortionUnitNormalizer.normalizeUnitLabel(it) }
            ?.takeIf { it.isNotEmpty() && !ValidationGuards.isPureNumericOrFraction(it) }
        val validAiQty = servingQuantity?.takeIf {
            it.isFinite() && it > 0.0 && it <= ValidationGuards.MAX_DOMAIN_REAL
        }

        var resolvedQty: Double? = null
        var resolvedUnit: String? = null
        var detectedPortions: List<FoodPortion> = emptyList()

        if (validGrams && validAiQty != null && normalizedAiUnit != null && !PortionUnitNormalizer.isGramUnit(normalizedAiUnit)) {
            val detectedGramsPerUnit = estimatedGrams / validAiQty
            if (detectedGramsPerUnit.isFinite() &&
                detectedGramsPerUnit >= ValidationGuards.MIN_SERVING_GRAMS &&
                detectedGramsPerUnit <= ValidationGuards.MAX_DOMAIN_REAL
            ) {
                resolvedQty = validAiQty
                resolvedUnit = normalizedAiUnit
                detectedPortions = listOf(
                    FoodPortion(
                        id = 0L,
                        unitLabel = normalizedAiUnit,
                        gramsPerUnit = detectedGramsPerUnit,
                        defaultQuantity = validAiQty,
                        sortOrder = 0,
                        isUniversal = false,
                    )
                )
            }
        }

        return ReviewMealItem(
            localId = localId,
            included = true,
            name = name,
            estimatedGrams = estimatedGrams,
            kcal = kcal,
            proteinG = proteinG,
            carbsG = carbsG,
            fatG = fatG,
            assumptions = assumptions,
            confidence = confidence,
            originEngine = originEngine,
            catalogMatch = null,
            isModifiedFromCatalog = false,
            saveToMyFoods = false,
            servingQuantity = resolvedQty,
            servingUnit = resolvedUnit,
            availablePortions = PortionUnitNormalizer.buildAvailablePortions(detectedPortions),
        )
    }

    private data class CatalogPortionResolution(
        val servingQuantity: Double?,
        val servingUnit: String?,
        val availablePortions: List<FoodPortion>,
    )

    private data class MatchedCandidate(
        val entity: CatalogFoodWithDefaultPortionRow,
        val extraTokens: Int,
        val exactMatchCount: Int,
        val ftsOrder: Int,
        val scaledKcal: Double,
        val scaledProtein: Double,
        val scaledCarbs: Double,
        val scaledFat: Double,
    )

    private companion object {
        const val CANDIDATE_FETCH_LIMIT = 10
        const val MIN_QUERY_TOKENS = 1
        const val MAX_QUERY_TOKENS = 4
        const val MAX_EXTRA_CANDIDATE_TOKENS = 3

        val COMBINING_MARKS_REGEX = Regex("\\p{Mn}+")
        val TOKEN_REGEX = Regex("[\\p{L}\\p{N}]+")

        fun extractNormalizedTokens(text: String): List<String> {
            if (text.isBlank()) return emptyList()
            val nfd = Normalizer.normalize(text, Normalizer.Form.NFD)
            val stripped = COMBINING_MARKS_REGEX.replace(nfd, "").lowercase(Locale.ROOT)
            return TOKEN_REGEX.findAll(stripped).map { it.value }.toList()
        }
    }
}
