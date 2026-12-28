package com.kcalio.app.ui.diary

import com.kcalio.app.domain.model.CustomFoodItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun formatFoodSupportingLine_staysConciseAndClean() {
        val sauce = CustomFoodItem(
            id = 1L,
            name = "Chili Garlic Sauce",
            kcalPer100g = 200.0,
            proteinPer100g = 3.3,
            carbsPer100g = 13.3,
            fatPer100g = 16.7,
            defaultServingLabel = "1 serving",
            defaultServingGrams = 15.0,
        )
        assertEquals("200 kcal / 100g · 15g serving", formatFoodSupportingLine(sauce))

        val friedRice = sauce.copy(
            id = 2L,
            name = "Fried Rice",
            brand = "Chowking",
            kcalPer100g = 164.0,
            defaultServingLabel = "1 bowl",
            defaultServingGrams = 220.0,
        )
        assertEquals("Chowking · 164 kcal / 100g · 1 bowl (220g)", formatFoodSupportingLine(friedRice))

        // Avoids repeating brand when already present in the food name
        val namedWithBrand = friedRice.copy(name = "Chowking Chinese Style Fried Rice")
        assertEquals("164 kcal / 100g · 1 bowl (220g)", formatFoodSupportingLine(namedWithBrand))

        val plain100g = sauce.copy(
            id = 3L,
            name = "Oats",
            brand = "",
            kcalPer100g = 380.0,
            defaultServingLabel = "100g",
            defaultServingGrams = 100.0,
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
    fun buildPortionPresets_deduplicatesAndGeneratesUsefulDefaults() {
        val sauce = CustomFoodItem(
            id = 1L,
            name = "Chili Garlic Sauce",
            kcalPer100g = 200.0,
            proteinPer100g = 3.3,
            carbsPer100g = 13.3,
            fatPer100g = 16.7,
            defaultServingLabel = "1 serving",
            defaultServingGrams = 15.0,
        )
        val presets = buildPortionPresets(sauce)
        assertEquals(
            listOf("1 serving · 15g", "½× · 7.5g", "2× · 30g", "100g", "+50g", "+100g"),
            presets.map { it.label },
        )

        // When default serving is already 100g, "100g" is not duplicated
        val oats = sauce.copy(defaultServingLabel = "100g", defaultServingGrams = 100.0)
        val oatsPresets = buildPortionPresets(oats)
        assertEquals(1, oatsPresets.count { it.action == PortionPresetAction.SetGrams(100.0) })
        assertTrue(oatsPresets.any { it.label == "½× · 50g" })
        assertTrue(oatsPresets.any { it.label == "2× · 200g" })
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
}
