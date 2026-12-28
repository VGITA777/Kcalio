package com.kcalio.app.ui.catalog

import com.kcalio.app.domain.model.FoodOriginType
import com.kcalio.app.domain.model.FoodPortion
import com.kcalio.app.domain.model.UnifiedFoodItem
import com.kcalio.app.ui.components.computeTotalGramsForPortion
import com.kcalio.app.ui.components.convertQuantityForPortionSwitch
import com.kcalio.app.ui.components.snapConvertedQuantity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CatalogSearchFormattingTest {

    @Test
    fun formatCatalogRowReadout_scalesServingCaloriesAndFormatsUnitCleanly() {
        val chickenjoy = UnifiedFoodItem(
            sourceType = FoodOriginType.CATALOG,
            id = 90000001L,
            name = "Jollibee Chickenjoy Original",
            brand = "Jollibee",
            kcalPer100g = 268.0,
            proteinPer100g = 20.5,
            carbsPer100g = 10.2,
            fatPer100g = 16.2,
            portions = listOf(
                FoodPortion(unitLabel = "piece", gramsPerUnit = 120.0, defaultQuantity = 1.0, sortOrder = 0),
            ),
        )
        assertEquals(
            CatalogRowReadout(kcalText = "322", unitText = "kcal · 1 piece"),
            formatCatalogRowReadout(chickenjoy),
        )

        val plain100g = chickenjoy.copy(portions = emptyList())
        assertEquals(
            CatalogRowReadout(kcalText = "268", unitText = "kcal / 100g"),
            formatCatalogRowReadout(plain100g),
        )

        val genericServing = chickenjoy.copy(
            kcalPer100g = 200.0,
            portions = listOf(
                FoodPortion(unitLabel = "serving", gramsPerUnit = 15.0, defaultQuantity = 1.0, sortOrder = 0),
            ),
        )
        assertEquals(
            CatalogRowReadout(kcalText = "30", unitText = "kcal · 15g"),
            formatCatalogRowReadout(genericServing),
        )
    }

    @Test
    fun formatCatalogRowSubtitle_deduplicatesBrandAndFormatsServingChipWithKcalPer100g() {
        val jollibee = UnifiedFoodItem(
            sourceType = FoodOriginType.CATALOG,
            id = 90000001L,
            name = "Jollibee Chickenjoy Original",
            brand = "Jollibee",
            kcalPer100g = 268.0,
            proteinPer100g = 20.5,
            carbsPer100g = 10.2,
            fatPer100g = 16.2,
            portions = listOf(
                FoodPortion(unitLabel = "piece", gramsPerUnit = 120.0, defaultQuantity = 1.0, sortOrder = 0),
            ),
        )
        // Brand already present in title -> omitted from subtitle
        assertEquals("1 piece · 120g · 268 kcal/100g", formatCatalogRowSubtitle(jollibee))

        val adobo = jollibee.copy(
            name = "Pork Adobo",
            brand = "Filipino Home-Cooked",
            kcalPer100g = 248.0,
            portions = listOf(
                FoodPortion(unitLabel = "cup", gramsPerUnit = 160.0, defaultQuantity = 1.0, sortOrder = 0),
            ),
        )
        assertEquals("Filipino Home-Cooked · 1 cup · 160g · 248 kcal/100g", formatCatalogRowSubtitle(adobo))

        val plainUsda = jollibee.copy(
            name = "Brown Rice, Cooked",
            brand = "USDA",
            portions = emptyList(),
        )
        assertEquals("USDA · Per 100g", formatCatalogRowSubtitle(plainUsda))
    }

    @Test
    fun formatCompactMacroGrams_keepsSub10DecimalsAndWholeGramsAbove10() {
        assertEquals("0", formatCompactMacroGrams(0.0))
        assertEquals("0.5", formatCompactMacroGrams(0.5))
        assertEquals("2", formatCompactMacroGrams(2.0))
        assertEquals("6.1", formatCompactMacroGrams(6.1))
        assertEquals("9.9", formatCompactMacroGrams(9.94))
        assertEquals("10", formatCompactMacroGrams(9.96))
        assertEquals("25", formatCompactMacroGrams(24.6))
        assertEquals("65", formatCompactMacroGrams(64.8))
    }

    @Test
    fun toDisplayRow_precomputesMacroTextDotIndicesAndFavoriteDescription() {
        val item = UnifiedFoodItem(
            sourceType = FoodOriginType.CATALOG,
            id = 90000001L,
            name = "Jollibee Chickenjoy Original",
            brand = "Jollibee",
            kcalPer100g = 268.0,
            proteinPer100g = 20.5,
            carbsPer100g = 10.2,
            fatPer100g = 16.2,
            portions = listOf(
                FoodPortion(unitLabel = "piece", gramsPerUnit = 120.0, defaultQuantity = 1.0, sortOrder = 0),
            ),
            isFavorite = false,
        )
        val row = item.toDisplayRow()
        assertEquals("●\u00A0P\u00A025g  ●\u00A0C\u00A012g  ●\u00A0F\u00A019g", row.macroText)
        assertEquals('●', row.macroText[0])
        assertEquals('●', row.macroText[row.carbsDotIndex])
        assertEquals('●', row.macroText[row.fatDotIndex])
        assertEquals("Add Jollibee Chickenjoy Original to favorites", row.favoriteContentDescription)

        val favRow = item.copy(isFavorite = true).toDisplayRow()
        assertEquals("Remove Jollibee Chickenjoy Original from favorites", favRow.favoriteContentDescription)
    }

    @Test
    fun portionUnitConversion_snapsWithin003OfIntegerOrHalfStepAndComputesTotalGrams() {
        assertEquals(1.0, snapConvertedQuantity(1.02), 1e-9)
        assertEquals(1.5, snapConvertedQuantity(1.48), 1e-9)
        assertEquals(0.5, snapConvertedQuantity(0.52), 1e-9)
        assertEquals(1.25, snapConvertedQuantity(1.25), 1e-9)
        // Small values below 0.5 must NOT snap down to 0.0
        assertEquals(0.01, snapConvertedQuantity(0.01), 1e-9)

        val piece = FoodPortion(unitLabel = "piece", gramsPerUnit = 120.0, defaultQuantity = 1.0, sortOrder = 0)
        val gram = FoodPortion(unitLabel = "g", gramsPerUnit = 1.0, defaultQuantity = 100.0, sortOrder = 1, isUniversal = true)
        val oz = FoodPortion(unitLabel = "oz", gramsPerUnit = 28.3495, defaultQuantity = 1.0, sortOrder = 2, isUniversal = true)

        assertEquals("1.5", convertQuantityForPortionSwitch("180", gram, piece))
        assertEquals("240", convertQuantityForPortionSwitch("2", piece, gram))
        assertEquals("3.5", convertQuantityForPortionSwitch("100", gram, oz))

        val portions = listOf(piece)
        assertEquals(240.0, computeTotalGramsForPortion("2", "piece", portions)!!, 1e-6)
        assertEquals(150.0, computeTotalGramsForPortion("150", "g", portions)!!, 1e-6)
        assertEquals(56.699, computeTotalGramsForPortion("2", "oz", portions)!!, 1e-3)
        assertNull(computeTotalGramsForPortion("0", "piece", portions))
        assertNull(computeTotalGramsForPortion("", "piece", portions))
    }
}
