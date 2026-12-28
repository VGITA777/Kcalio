package com.kcalio.app.domain.usecase

import com.kcalio.app.data.local.Fts5QuerySanitizer
import com.kcalio.app.data.local.catalog.CatalogDao
import com.kcalio.app.data.local.catalog.CatalogFoodEntity
import com.kcalio.app.data.repository.ValidationGuards
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.CatalogMatchSnapshot
import com.kcalio.app.domain.model.ParsedFoodItem
import com.kcalio.app.domain.model.ParsedMealResult
import com.kcalio.app.domain.model.ReviewMealItem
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

        val candidates = catalogDao.searchFts(sanitizedQuery, limit = CANDIDATE_FETCH_LIMIT)
        if (candidates.isEmpty()) {
            return item.toUnlinkedReviewItem(localId, originEngine)
        }

        val bestMatch = selectBestCandidate(
            queryTokens = queryTokens,
            estimatedGrams = item.estimatedGrams,
            candidates = candidates,
        ) ?: return item.toUnlinkedReviewItem(localId, originEngine)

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
            ),
            isModifiedFromCatalog = false,
            saveToMyFoods = false,
        )
    }

    private fun selectBestCandidate(
        queryTokens: List<String>,
        estimatedGrams: Double,
        candidates: List<CatalogFoodEntity>,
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

    private fun isValidCatalogCandidate(candidate: CatalogFoodEntity): Boolean {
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
        )
    }

    private data class MatchedCandidate(
        val entity: CatalogFoodEntity,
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
