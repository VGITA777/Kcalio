package com.kcalio.app.ui.catalog

import com.kcalio.app.domain.model.FoodOriginType
import com.kcalio.app.domain.model.UnifiedFoodItem
import org.junit.Assert.assertEquals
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
            defaultServingLabel = "1 pc",
            defaultServingGrams = 120.0,
        )
        assertEquals(
            CatalogRowReadout(kcalText = "322", unitText = "kcal · 1 pc"),
            formatCatalogRowReadout(chickenjoy),
        )

        val plain100g = chickenjoy.copy(
            defaultServingLabel = "100g",
            defaultServingGrams = 100.0,
        )
        assertEquals(
            CatalogRowReadout(kcalText = "268", unitText = "kcal / 100g"),
            formatCatalogRowReadout(plain100g),
        )

        val genericServing = chickenjoy.copy(
            kcalPer100g = 200.0,
            defaultServingLabel = "1 serving",
            defaultServingGrams = 15.0,
        )
        assertEquals(
            CatalogRowReadout(kcalText = "30", unitText = "kcal · 15g"),
            formatCatalogRowReadout(genericServing),
        )
    }

    @Test
    fun formatCatalogRowSubtitle_deduplicatesBrandAndFormatsServing() {
        val jollibee = UnifiedFoodItem(
            sourceType = FoodOriginType.CATALOG,
            id = 90000001L,
            name = "Jollibee Chickenjoy Original",
            brand = "Jollibee",
            kcalPer100g = 268.0,
            proteinPer100g = 20.5,
            carbsPer100g = 10.2,
            fatPer100g = 16.2,
            defaultServingLabel = "1 pc",
            defaultServingGrams = 120.0,
        )
        // Brand already present in title -> omitted from subtitle
        assertEquals("1 pc (120g)", formatCatalogRowSubtitle(jollibee))

        val adobo = jollibee.copy(
            name = "Pork Adobo",
            brand = "Filipino Home-Cooked",
            defaultServingLabel = "1 cup",
            defaultServingGrams = 160.0,
        )
        assertEquals("Filipino Home-Cooked · 1 cup (160g)", formatCatalogRowSubtitle(adobo))
    }

    @Test
    fun formatCompactMacroGrams_keepsSub10DecimalsAndWholeGramsAbove10() {
        assertEquals("0", formatCompactMacroGrams(0.0))
        assertEquals("0.5", formatCompactMacroGrams(0.5))
        assertEquals("2", formatCompactMacroGrams(2.0))
        assertEquals("6.1", formatCompactMacroGrams(6.1))
        assertEquals("25", formatCompactMacroGrams(24.6))
        assertEquals("65", formatCompactMacroGrams(64.8))
    }
}
