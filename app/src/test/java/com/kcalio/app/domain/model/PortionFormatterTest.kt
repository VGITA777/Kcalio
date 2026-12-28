package com.kcalio.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PortionFormatterTest {

    @Test
    fun formatQuantity_stripsTrailingZerosAndAvoidsScientificNotation() {
        assertEquals("1", PortionFormatter.formatQuantity(1.0))
        assertEquals("1.5", PortionFormatter.formatQuantity(1.5))
        assertEquals("0.5", PortionFormatter.formatQuantity(0.5))
        assertEquals("2.25", PortionFormatter.formatQuantity(2.25))
        assertEquals("100", PortionFormatter.formatQuantity(100.0))
        assertEquals("1000", PortionFormatter.formatQuantity(1000.0))
        assertEquals("0", PortionFormatter.formatQuantity(0.0))
        assertEquals("0", PortionFormatter.formatQuantity(-0.0))
        assertEquals("0", PortionFormatter.formatQuantity(Double.NaN))
    }

    @Test
    fun formatQuantityWithUnit_handlesGramsSingularPluralAndInvariants() {
        assertEquals("100g", PortionFormatter.formatQuantityWithUnit(100.0, "g"))
        assertEquals("50g", PortionFormatter.formatQuantityWithUnit(50.0, "grams"))
        assertEquals("1 slice", PortionFormatter.formatQuantityWithUnit(1.0, "slice"))
        assertEquals("1 slice", PortionFormatter.formatQuantityWithUnit(1.001, "slice"))
        assertEquals("1.01 slices", PortionFormatter.formatQuantityWithUnit(1.006, "slice"))
        assertEquals("2 slices", PortionFormatter.formatQuantityWithUnit(2.0, "slice"))
        assertEquals("1.5 cups", PortionFormatter.formatQuantityWithUnit(1.5, "cup"))
        assertEquals("4 pieces", PortionFormatter.formatQuantityWithUnit(4.0, "pcs"))
        assertEquals("2 tbsp", PortionFormatter.formatQuantityWithUnit(2.0, "tbsp"))
        assertEquals("1.5 oz", PortionFormatter.formatQuantityWithUnit(1.5, "oz"))
        assertEquals("1 sandwich", PortionFormatter.formatQuantityWithUnit(1.0, "sandwich"))
        assertEquals("2 sandwiches", PortionFormatter.formatQuantityWithUnit(2.0, "sandwich"))
    }

    @Test
    fun formatDiaryPortion_handlesAllCombinationsIncludingWeightlessQuickAdd() {
        assertEquals(
            "2 slices · 190g",
            PortionFormatter.formatDiaryPortion(grams = 190.0, portionQuantity = 2.0, portionUnit = "slice"),
        )
        assertEquals(
            "1 bowl · 270g",
            PortionFormatter.formatDiaryPortion(grams = 270.0, portionQuantity = 1.0, portionUnit = "bowl"),
        )
        // Weightless non-gram Quick Add
        assertEquals(
            "2 slices",
            PortionFormatter.formatDiaryPortion(grams = 0.0, portionQuantity = 2.0, portionUnit = "slice"),
        )
        assertEquals(
            "1 cup",
            PortionFormatter.formatDiaryPortion(grams = 0.0, portionQuantity = 1.0, portionUnit = "cup"),
        )
        // Gram-only entry
        assertEquals(
            "150g",
            PortionFormatter.formatDiaryPortion(grams = 150.0, portionQuantity = null, portionUnit = null),
        )
        // Gram unit passed redundantly still renders grams cleanly
        assertEquals(
            "150g",
            PortionFormatter.formatDiaryPortion(grams = 150.0, portionQuantity = 150.0, portionUnit = "g"),
        )
        // Weightless with no portion
        assertNull(
            PortionFormatter.formatDiaryPortion(grams = 0.0, portionQuantity = null, portionUnit = null),
        )
    }

    @Test
    fun formatHeroEquivalenceBadge_formatsGramsWhenNonGramAndUnitWhenGram() {
        val slicePortion = FoodPortion(unitLabel = "slice", gramsPerUnit = 95.0, defaultQuantity = 1.0, sortOrder = 0)
        val piecePortion = FoodPortion(unitLabel = "piece", gramsPerUnit = 120.0, defaultQuantity = 1.0, sortOrder = 0)

        // Active non-gram unit shows total grams
        assertEquals(
            "190g",
            PortionFormatter.formatHeroEquivalenceBadge(
                quantity = 2.0,
                unitLabel = "slice",
                totalGrams = 190.0,
                defaultPortion = slicePortion,
            ),
        )
        assertEquals(
            "56.7g",
            PortionFormatter.formatHeroEquivalenceBadge(
                quantity = 2.0,
                unitLabel = "oz",
                totalGrams = 56.699,
                defaultPortion = slicePortion,
            ),
        )

        // Active gram unit shows equivalence to defaultPortion
        assertEquals(
            "2 slices",
            PortionFormatter.formatHeroEquivalenceBadge(
                quantity = 190.0,
                unitLabel = "g",
                totalGrams = 190.0,
                defaultPortion = slicePortion,
            ),
        )
        assertEquals(
            "1.6 pieces",
            PortionFormatter.formatHeroEquivalenceBadge(
                quantity = 192.0,
                unitLabel = "g",
                totalGrams = 192.0,
                defaultPortion = piecePortion,
            ),
        )

        // Active gram unit with no default portion falls back to grams
        assertEquals(
            "150g",
            PortionFormatter.formatHeroEquivalenceBadge(
                quantity = 150.0,
                unitLabel = "g",
                totalGrams = 150.0,
                defaultPortion = null,
            ),
        )
    }

    @Test
    fun formatServingChipLabel_formatsPortionAndTotalGrams() {
        val slice = FoodPortion(unitLabel = "slice", gramsPerUnit = 95.0, defaultQuantity = 1.0)
        val siomai = FoodPortion(unitLabel = "piece", gramsPerUnit = 25.0, defaultQuantity = 4.0)
        val universalGram = FoodPortion(unitLabel = "g", gramsPerUnit = 1.0, defaultQuantity = 100.0, isUniversal = true)

        assertEquals("1 slice · 95g", PortionFormatter.formatServingChipLabel(slice))
        assertEquals("4 pieces · 100g", PortionFormatter.formatServingChipLabel(siomai))
        assertEquals("100g", PortionFormatter.formatServingChipLabel(universalGram))
    }
}
