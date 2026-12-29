package com.kcalio.app.ui.diary

import com.kcalio.app.domain.model.CustomFoodItem
import com.kcalio.app.domain.model.FoodPortion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LogCustomFoodSheetTest {

    @Test
    fun formatServingChipLabel_avoidsDuplicateServingText() {
        assertEquals("1 serving · 15g", formatServingChipLabel("1 serving", 15.0))
        assertEquals("1 serving · 15g", formatServingChipLabel("serving", 15.0))
        assertEquals("1 serving · 100g", formatServingChipLabel("100g", 100.0))
        assertEquals("1 bowl · 220g", formatServingChipLabel("1 bowl", 220.0))
        assertEquals("4 pieces · 100g", formatServingChipLabel("4 pieces", 100.0))
    }

    @Test
    fun formatFoodSupportingLine_staysConciseAndShowsMultiUnitIndicator() {
        val sauce = CustomFoodItem(
            id = 1L,
            name = "Chili Garlic Sauce",
            kcalPer100g = 200.0,
            proteinPer100g = 3.3,
            carbsPer100g = 13.3,
            fatPer100g = 16.7,
            portions = listOf(
                FoodPortion(unitLabel = "serving", gramsPerUnit = 15.0, defaultQuantity = 1.0, sortOrder = 0),
            ),
        )
        assertEquals("200 kcal / 100g · 15g serving", formatFoodSupportingLine(sauce))

        val friedRice = sauce.copy(
            id = 2L,
            name = "Fried Rice",
            brand = "Chowking",
            kcalPer100g = 164.0,
            portions = listOf(
                FoodPortion(unitLabel = "bowl", gramsPerUnit = 220.0, defaultQuantity = 1.0, sortOrder = 0),
            ),
        )
        assertEquals("Chowking · 164 kcal / 100g · 1 bowl (220g)", formatFoodSupportingLine(friedRice))

        // Avoids repeating brand when already present in the food name
        val namedWithBrand = friedRice.copy(name = "Chowking Chinese Style Fried Rice")
        assertEquals("164 kcal / 100g · 1 bowl (220g)", formatFoodSupportingLine(namedWithBrand))

        // Shows extra unit count when multiple portions exist
        val multiUnit = namedWithBrand.copy(
            portions = listOf(
                FoodPortion(unitLabel = "bowl", gramsPerUnit = 220.0, defaultQuantity = 1.0, sortOrder = 0),
                FoodPortion(unitLabel = "cup", gramsPerUnit = 155.0, defaultQuantity = 1.0, sortOrder = 1),
            ),
        )
        assertEquals("164 kcal / 100g · 1 bowl (220g) · +1 more", formatFoodSupportingLine(multiUnit))

        val plain100g = sauce.copy(
            id = 3L,
            name = "Oats",
            brand = "",
            kcalPer100g = 380.0,
            portions = emptyList(),
        )
        assertEquals("380 kcal / 100g", formatFoodSupportingLine(plain100g))
    }

    @Test
    fun formatServingRatioBadge_showsCleanMultipliersWhenAligned() {
        assertEquals("15g · 1×", formatServingRatioBadge(15.0, 15.0))
        assertEquals("7.5g · ½×", formatServingRatioBadge(7.5, 15.0))
        assertEquals("30g · 2×", formatServingRatioBadge(30.0, 15.0))
        assertEquals("45g · 3×", formatServingRatioBadge(45.0, 15.0))
        assertEquals("23g", formatServingRatioBadge(23.0, 15.0))
    }

    @Test
    fun selectVisibleCustomFoods_capsCollapsedListWhileKeepingSelectedVisible() {
        val foods = (1L..8L).map { id ->
            CustomFoodItem(
                id = id,
                name = "Food $id",
                kcalPer100g = 100.0,
                proteinPer100g = 10.0,
                carbsPer100g = 10.0,
                fatPer100g = 2.0,
            )
        }

        val collapsedWithEarlySelection = selectVisibleCustomFoods(
            foods = foods,
            selectedFoodId = 2L,
            expanded = false,
            maxCollapsedCount = 4,
        )
        assertEquals(listOf(1L, 2L, 3L, 4L), collapsedWithEarlySelection.map { it.id })

        val collapsedWithLateSelection = selectVisibleCustomFoods(
            foods = foods,
            selectedFoodId = 7L,
            expanded = false,
            maxCollapsedCount = 4,
        )
        assertEquals(listOf(1L, 2L, 3L, 7L), collapsedWithLateSelection.map { it.id })
        assertTrue(collapsedWithLateSelection.any { it.id == 7L })

        val expanded = selectVisibleCustomFoods(
            foods = foods,
            selectedFoodId = 7L,
            expanded = true,
            maxCollapsedCount = 4,
        )
        assertEquals(8, expanded.size)
        assertFalse(expanded.isEmpty())
    }

    @Test
    fun customFoodSheet_perServingNormalizationAndMultiUnitValidation() {
        // 2 slices = 60g serving with 150 kcal -> 250 kcal / 100g
        val result = buildValidatedCustomFoodSavePayload(
            name = "Artisan Bread",
            brand = "Bakery",
            entryMode = CustomFoodEntryMode.PER_SERVING,
            kcalRaw = "150",
            proteinRaw = "6",
            carbsRaw = "30",
            fatRaw = "1.5",
            rawPrimaryUnit = "slices",
            defaultQtyRaw = "2",
            gramsPerUnitRaw = "30",
            additionalPortions = listOf(
                AdditionalPortionDraft(unitLabel = "whole", defaultQuantity = 1.0, gramsPerUnit = 480.0),
            ),
        )
        assertTrue(result is CustomFoodSaveValidationResult.Success)
        val success = result as CustomFoodSaveValidationResult.Success
        assertEquals(250.0, success.kcalPer100g, 1e-6)
        assertEquals(10.0, success.proteinPer100g, 1e-6)
        assertEquals(50.0, success.carbsPer100g, 1e-6)
        assertEquals(2.5, success.fatPer100g, 1e-6)
        assertEquals(2, success.portions.size)
        assertEquals("slice", success.portions[0].unitLabel)
        assertEquals(2.0, success.portions[0].defaultQuantity, 1e-6)
        assertEquals(30.0, success.portions[0].gramsPerUnit, 1e-6)
        assertEquals(0, success.portions[0].sortOrder)
        assertEquals("whole", success.portions[1].unitLabel)
        assertEquals(480.0, success.portions[1].gramsPerUnit, 1e-6)
        assertEquals(1, success.portions[1].sortOrder)

        // Primary unit 'g' omits gram row from portions while preserving additional non-gram units
        val gramPrimaryResult = buildValidatedCustomFoodSavePayload(
            name = "Granola",
            brand = "",
            entryMode = CustomFoodEntryMode.PER_100G,
            kcalRaw = "450",
            proteinRaw = "10",
            carbsRaw = "65",
            fatRaw = "15",
            rawPrimaryUnit = "g",
            defaultQtyRaw = "100",
            gramsPerUnitRaw = "1",
            additionalPortions = listOf(
                AdditionalPortionDraft(unitLabel = "cup", defaultQuantity = 1.0, gramsPerUnit = 80.0),
            ),
        ) as CustomFoodSaveValidationResult.Success
        assertEquals(1, gramPrimaryResult.portions.size)
        assertEquals("cup", gramPrimaryResult.portions.single().unitLabel)
        assertEquals(0, gramPrimaryResult.portions.single().sortOrder)

        // Additional unit rejects 'g' and duplicates
        assertTrue(
            validateAdditionalPortionDraft("g", "1", "10", "slice", emptyList())
                is AdditionalPortionValidationResult.Error,
        )
        assertTrue(
            validateAdditionalPortionDraft("slices", "1", "30", "slice", emptyList())
                is AdditionalPortionValidationResult.Error,
        )
    }

    @Test
    fun quickAddSheet_weightlessPortionAndWeightAutoFill() {
        assertEquals(150.0, computeQuickAddAutoGrams("150", "g")!!, 1e-6)
        assertEquals(56.699, computeQuickAddAutoGrams("2", "oz")!!, 1e-3)
        assertNull(computeQuickAddAutoGrams("2", "slice"))

        // Weightless non-gram portion (2 slices, grams left blank -> 0.0)
        val weightless = resolveQuickAddSubmission(
            foodNameRaw = "Sourdough Toast",
            kcalRaw = "220",
            proteinRaw = "8",
            carbsRaw = "42",
            fatRaw = "1.5",
            gramsRaw = "",
            portionQtyRaw = "2",
            portionUnitRaw = "slices",
            notesRaw = "",
        ) as QuickAddValidationResult.Success
        assertEquals(0.0, weightless.grams, 1e-6)
        assertEquals(2.0, weightless.portionQuantity!!, 1e-6)
        assertEquals("slice", weightless.portionUnit)

        // 'g' unit normalizes portionQuantity & portionUnit to null and fills grams
        val gramEntry = resolveQuickAddSubmission(
            foodNameRaw = "Chicken Breast",
            kcalRaw = "250",
            proteinRaw = "46",
            carbsRaw = "0",
            fatRaw = "5.5",
            gramsRaw = "",
            portionQtyRaw = "150",
            portionUnitRaw = "g",
            notesRaw = "",
        ) as QuickAddValidationResult.Success
        assertEquals(150.0, gramEntry.grams, 1e-6)
        assertNull(gramEntry.portionQuantity)
        assertNull(gramEntry.portionUnit)
    }

    @Test
    fun customFoodSheet_rejectsInvalidNamesNutritionServingsAndOverflow() {
        fun save(
            name: String = "Valid Food",
            entryMode: CustomFoodEntryMode = CustomFoodEntryMode.PER_100G,
            kcalRaw: String = "200",
            proteinRaw: String = "10",
            carbsRaw: String = "20",
            fatRaw: String = "5",
            rawPrimaryUnit: String = "g",
            defaultQtyRaw: String = "100",
            gramsPerUnitRaw: String = "1",
        ) = buildValidatedCustomFoodSavePayload(
            name = name,
            brand = "",
            entryMode = entryMode,
            kcalRaw = kcalRaw,
            proteinRaw = proteinRaw,
            carbsRaw = carbsRaw,
            fatRaw = fatRaw,
            rawPrimaryUnit = rawPrimaryUnit,
            defaultQtyRaw = defaultQtyRaw,
            gramsPerUnitRaw = gramsPerUnitRaw,
            additionalPortions = emptyList(),
        )

        // Blank name
        assertTrue(save(name = "   ") is CustomFoodSaveValidationResult.Error)
        // Negative / malformed kcal
        assertTrue(save(kcalRaw = "-10") is CustomFoodSaveValidationResult.Error)
        assertTrue(save(kcalRaw = "abc") is CustomFoodSaveValidationResult.Error)
        assertTrue(save(kcalRaw = "") is CustomFoodSaveValidationResult.Error)
        // Negative / malformed macros
        assertTrue(save(proteinRaw = "-1") is CustomFoodSaveValidationResult.Error)
        assertTrue(save(carbsRaw = "bad") is CustomFoodSaveValidationResult.Error)
        assertTrue(save(fatRaw = "-0.5") is CustomFoodSaveValidationResult.Error)
        // Blank unit / non-positive default quantity
        assertTrue(save(rawPrimaryUnit = "   ") is CustomFoodSaveValidationResult.Error)
        assertTrue(save(defaultQtyRaw = "0") is CustomFoodSaveValidationResult.Error)
        assertTrue(save(defaultQtyRaw = "-2") is CustomFoodSaveValidationResult.Error)
        // Non-gram unit with gramsPerUnit < 0.1g
        assertTrue(
            save(rawPrimaryUnit = "slice", defaultQtyRaw = "1", gramsPerUnitRaw = "0.09")
                is CustomFoodSaveValidationResult.Error,
        )
        // PER_SERVING with totalServingGrams < 0.1g
        assertTrue(
            save(
                entryMode = CustomFoodEntryMode.PER_SERVING,
                rawPrimaryUnit = "g",
                defaultQtyRaw = "0.05",
            ) is CustomFoodSaveValidationResult.Error,
        )
        // Exceeding MAX_DOMAIN_NUTRITION (1_000_000_000.0) directly and via PER_SERVING normalization
        assertTrue(
            save(kcalRaw = "1000000001") is CustomFoodSaveValidationResult.Error,
        )
        assertTrue(
            save(
                entryMode = CustomFoodEntryMode.PER_SERVING,
                kcalRaw = "50000000",
                rawPrimaryUnit = "g",
                defaultQtyRaw = "1",
            ) is CustomFoodSaveValidationResult.Error,
        )
    }

    @Test
    fun quickAddSheet_rejectsInvalidInputsAndParsesCommaDecimal() {
        fun submit(
            foodNameRaw: String = "Toast",
            kcalRaw: String = "150",
            proteinRaw: String = "5",
            carbsRaw: String = "25",
            fatRaw: String = "3",
            gramsRaw: String = "",
            portionQtyRaw: String = "",
            portionUnitRaw: String = "slice",
        ) = resolveQuickAddSubmission(
            foodNameRaw = foodNameRaw,
            kcalRaw = kcalRaw,
            proteinRaw = proteinRaw,
            carbsRaw = carbsRaw,
            fatRaw = fatRaw,
            gramsRaw = gramsRaw,
            portionQtyRaw = portionQtyRaw,
            portionUnitRaw = portionUnitRaw,
            notesRaw = "",
        )

        // Blank name
        assertTrue(submit(foodNameRaw = "   ") is QuickAddValidationResult.Error)
        // Invalid / negative kcal
        assertTrue(submit(kcalRaw = "-5") is QuickAddValidationResult.Error)
        assertTrue(submit(kcalRaw = "xyz") is QuickAddValidationResult.Error)
        // Invalid / negative macros
        assertTrue(submit(proteinRaw = "-1") is QuickAddValidationResult.Error)
        assertTrue(submit(carbsRaw = "oops") is QuickAddValidationResult.Error)
        assertTrue(submit(fatRaw = "-2") is QuickAddValidationResult.Error)
        // Invalid / negative grams
        assertTrue(submit(gramsRaw = "-10") is QuickAddValidationResult.Error)
        assertTrue(submit(gramsRaw = "bad") is QuickAddValidationResult.Error)
        // Portion qty <= 0 or invalid
        assertTrue(submit(portionQtyRaw = "0") is QuickAddValidationResult.Error)
        assertTrue(submit(portionQtyRaw = "-1.5") is QuickAddValidationResult.Error)
        assertTrue(submit(portionQtyRaw = "notnum") is QuickAddValidationResult.Error)
        // Blank unit with non-blank qty
        assertTrue(submit(portionQtyRaw = "2", portionUnitRaw = "   ") is QuickAddValidationResult.Error)

        // Comma-decimal parsing ("1,5")
        val commaParsed = submit(
            kcalRaw = "220,5",
            proteinRaw = "8,2",
            carbsRaw = "40,5",
            fatRaw = "1,5",
            portionQtyRaw = "1,5",
            portionUnitRaw = "slices",
        ) as QuickAddValidationResult.Success
        assertEquals(220.5, commaParsed.kcal, 1e-6)
        assertEquals(8.2, commaParsed.proteinG, 1e-6)
        assertEquals(40.5, commaParsed.carbsG, 1e-6)
        assertEquals(1.5, commaParsed.fatG, 1e-6)
        assertEquals(1.5, commaParsed.portionQuantity!!, 1e-6)
        assertEquals("slice", commaParsed.portionUnit)
    }
}
