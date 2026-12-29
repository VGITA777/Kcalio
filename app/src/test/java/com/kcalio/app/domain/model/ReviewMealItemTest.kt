package com.kcalio.app.domain.model

import com.kcalio.app.data.repository.ValidationGuards
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewMealItemTest {

    @Test
    fun stagingTransitions_preserveAndBreakCatalogProvenanceAndEnforceBounds() {
        val catalogMatch = CatalogMatchSnapshot(
            catalogFoodId = 4001L,
            originalName = "Rolled Oats",
            kcalPer100g = 380.0,
            proteinPer100g = 13.0,
            carbsPer100g = 68.0,
            fatPer100g = 7.0,
        )
        val initial = ReviewMealItem(
            localId = "oats-1",
            included = true,
            name = "Rolled Oats",
            estimatedGrams = 50.0,
            kcal = 190.0,
            proteinG = 6.5,
            carbsG = 34.0,
            fatG = 3.5,
            originEngine = AiSource.CLOUD_BYOK,
            catalogMatch = catalogMatch,
            isModifiedFromCatalog = false,
            saveToMyFoods = false,
        )

        // Include/exclude toggle
        assertFalse(initial.withIncluded(false).included)
        assertTrue(initial.withIncluded(false).withIncluded(true).included)

        // Updating grams on unmodified catalog match rescales macros and preserves CATALOG provenance
        val rescaled = initial.withUpdatedGrams(100.0)
        assertTrue(rescaled.isUnmodifiedCatalogMatch)
        assertEquals(AiSource.CATALOG, rescaled.effectiveAiSource)
        assertEquals(380.0, rescaled.kcal, 1e-9)
        assertEquals(13.0, rescaled.proteinG, 1e-9)
        assertEquals(68.0, rescaled.carbsG, 1e-9)
        assertEquals(7.0, rescaled.fatG, 1e-9)
        assertFalse(rescaled.canSaveToMyFoods)
        assertFalse(rescaled.withSaveToMyFoods(true).saveToMyFoods)

        // Updating assumptions or confidence preserves CATALOG provenance
        val annotated = rescaled.withEditedField(
            assumptions = "Dry weight",
            confidence = ConfidenceLevel.HIGH,
        )
        assertTrue(annotated.isUnmodifiedCatalogMatch)
        assertEquals(AiSource.CATALOG, annotated.effectiveAiSource)
        assertEquals("Dry weight", annotated.assumptions)
        assertEquals(ConfidenceLevel.HIGH, annotated.confidence)

        // Editing nutrition breaks catalog link -> CLOUD_BYOK & saveable
        val editedKcal = annotated.withEditedField(kcal = 405.0)
        assertFalse(editedKcal.isUnmodifiedCatalogMatch)
        assertTrue(editedKcal.isModifiedFromCatalog)
        assertEquals(AiSource.CLOUD_BYOK, editedKcal.effectiveAiSource)
        assertTrue(editedKcal.canSaveToMyFoods)

        // Editing name also breaks catalog link
        val editedName = annotated.withEditedField(name = "Protein Oats")
        assertFalse(editedName.isUnmodifiedCatalogMatch)
        assertTrue(editedName.isModifiedFromCatalog)
        assertEquals(AiSource.CLOUD_BYOK, editedName.effectiveAiSource)
        assertTrue(editedName.canSaveToMyFoods)

        // Editing protein/carbs/fat individually breaks catalog link
        assertTrue(annotated.withEditedField(proteinG = 15.0).isModifiedFromCatalog)
        assertTrue(annotated.withEditedField(carbsG = 60.0).isModifiedFromCatalog)
        assertTrue(annotated.withEditedField(fatG = 9.0).isModifiedFromCatalog)

        // ON_DEVICE_NANO originEngine is preserved when catalog link breaks
        val nanoEdited = annotated.copy(originEngine = AiSource.ON_DEVICE_NANO)
            .withEditedField(kcal = 400.0)
        assertEquals(AiSource.ON_DEVICE_NANO, nanoEdited.effectiveAiSource)

        val savedFlagOn = editedKcal.withSaveToMyFoods(true)
        assertTrue(savedFlagOn.saveToMyFoods)

        // Dropping grams below 0.1 forces saveToMyFoods = false
        val tinyGrams = savedFlagOn.withUpdatedGrams(0.05)
        assertFalse(tinyGrams.canSaveToMyFoods)
        assertFalse(tinyGrams.saveToMyFoods)

        // Large-grams scale overflow on unmodified catalog match returns item unchanged (no stale macros)
        val overflowRescale = rescaled.withUpdatedGrams(500_000_000.0)
        assertEquals(rescaled, overflowRescale)
        assertEquals(100.0, overflowRescale.estimatedGrams, 1e-9)
        assertEquals(380.0, overflowRescale.kcal, 1e-9)

        // Out-of-bounds, non-positive, or non-finite grams return item unchanged
        assertEquals(rescaled, rescaled.withUpdatedGrams(ValidationGuards.MAX_DOMAIN_REAL + 1.0))
        assertEquals(rescaled, rescaled.withUpdatedGrams(0.0))
        assertEquals(rescaled, rescaled.withUpdatedGrams(-10.0))
        assertEquals(rescaled, rescaled.withUpdatedGrams(Double.NaN))
        assertEquals(rescaled, rescaled.withUpdatedGrams(Double.POSITIVE_INFINITY))
        assertEquals(savedFlagOn, savedFlagOn.withUpdatedGrams(ValidationGuards.MAX_DOMAIN_REAL + 1.0))
    }

    @Test
    fun unlinkedItem_editsKeepUnmodifiedFlagFalseAndHandleZeroCurrentGrams() {
        val unlinked = ReviewMealItem(
            localId = "ai-1",
            name = "Mystery Stew",
            estimatedGrams = 0.0,
            kcal = 200.0,
            proteinG = 12.0,
            carbsG = 20.0,
            fatG = 8.0,
            originEngine = AiSource.ON_DEVICE_NANO,
        )
        assertFalse(unlinked.canSaveToMyFoods)
        assertEquals(AiSource.ON_DEVICE_NANO, unlinked.effectiveAiSource)

        val edited = unlinked.withEditedField(name = "Beef Stew", kcal = 250.0)
        assertFalse(edited.isModifiedFromCatalog)
        assertEquals(AiSource.ON_DEVICE_NANO, edited.effectiveAiSource)

        // Updating grams when current estimatedGrams == 0 avoids division by zero and preserves macros
        val updatedGrams = edited.withUpdatedGrams(150.0)
        assertEquals(150.0, updatedGrams.estimatedGrams, 1e-9)
        assertEquals(250.0, updatedGrams.kcal, 1e-9)
        assertTrue(updatedGrams.canSaveToMyFoods)
    }

    @Test
    fun jsonSerialization_roundTripsCatalogMatchPortionsAndProvenanceState() {
        val catalogItem = ReviewMealItem(
            localId = "cat-1",
            included = true,
            name = "Rolled Oats",
            estimatedGrams = 100.0,
            kcal = 380.0,
            proteinG = 13.0,
            carbsG = 68.0,
            fatG = 7.0,
            assumptions = "Dry weight",
            confidence = ConfidenceLevel.HIGH,
            originEngine = AiSource.CLOUD_BYOK,
            catalogMatch = CatalogMatchSnapshot(
                catalogFoodId = 4001L,
                originalName = "Rolled Oats",
                kcalPer100g = 380.0,
                proteinPer100g = 13.0,
                carbsPer100g = 68.0,
                fatPer100g = 7.0,
                portions = listOf(
                    FoodPortion(id = 1L, unitLabel = "cup", gramsPerUnit = 80.0, defaultQuantity = 1.0, sortOrder = 0)
                ),
            ),
            servingQuantity = 1.25,
            servingUnit = "cup",
            availablePortions = PortionUnitNormalizer.buildAvailablePortions(
                listOf(FoodPortion(id = 1L, unitLabel = "cup", gramsPerUnit = 80.0, defaultQuantity = 1.0, sortOrder = 0))
            ),
        )
        val modifiedSaved = catalogItem
            .copy(originEngine = AiSource.ON_DEVICE_NANO)
            .withEditedField(kcal = 405.0)
            .withSaveToMyFoods(true)

        val json = Json.encodeToString(listOf(catalogItem, modifiedSaved))
        val decoded = Json.decodeFromString<List<ReviewMealItem>>(json)
        assertEquals(listOf(catalogItem, modifiedSaved), decoded)
    }

    @Test
    fun withUpdatedPortion_rejectsPureNumericFractionAndNulUnitsToMatchPersistenceGuards() {
        val item = ReviewMealItem(
            localId = "portion-1",
            name = "Sourdough Bread",
            estimatedGrams = 60.0,
            kcal = 160.0,
            proteinG = 6.0,
            carbsG = 32.0,
            fatG = 1.0,
            servingQuantity = 2.0,
            servingUnit = "slice",
        )

        listOf(
            "",
            "   ",
            "123",
            "1.5",
            "1/2",
            "1 / 2",
            "2 1/2",
            "1e3",
            "cup\u0000",
            "g\u0000",
        ).forEach { invalidUnit ->
            assertEquals(
                "Expected unchanged item for invalid unit '$invalidUnit'",
                item,
                item.withUpdatedPortion(quantity = 1.0, unit = invalidUnit, newGrams = 30.0),
            )
        }

        val updated = item.withUpdatedPortion(quantity = 3.0, unit = "slices", newGrams = 90.0)
        assertEquals(3.0, updated.servingQuantity!!, 1e-9)
        assertEquals("slice", updated.servingUnit)
        assertEquals(90.0, updated.estimatedGrams, 1e-9)
    }
}
