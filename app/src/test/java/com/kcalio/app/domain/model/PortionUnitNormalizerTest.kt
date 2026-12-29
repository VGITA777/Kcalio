package com.kcalio.app.domain.model

import com.kcalio.app.data.repository.ValidationGuards
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PortionUnitNormalizerTest {

    @Test
    fun normalizeUnitLabel_mapsStandardAliasesAndPluralsToSingular() {
        assertEquals("piece", PortionUnitNormalizer.normalizeUnitLabel("pc"))
        assertEquals("piece", PortionUnitNormalizer.normalizeUnitLabel("pcs"))
        assertEquals("piece", PortionUnitNormalizer.normalizeUnitLabel("pieces"))
        assertEquals("piece", PortionUnitNormalizer.normalizeUnitLabel("  PCS "))

        assertEquals("g", PortionUnitNormalizer.normalizeUnitLabel("g"))
        assertEquals("g", PortionUnitNormalizer.normalizeUnitLabel("gram"))
        assertEquals("g", PortionUnitNormalizer.normalizeUnitLabel("grams"))
        assertEquals("g", PortionUnitNormalizer.normalizeUnitLabel("100g"))

        assertEquals("oz", PortionUnitNormalizer.normalizeUnitLabel("oz"))
        assertEquals("oz", PortionUnitNormalizer.normalizeUnitLabel("ounce"))
        assertEquals("oz", PortionUnitNormalizer.normalizeUnitLabel("ounces"))

        assertEquals("tbsp", PortionUnitNormalizer.normalizeUnitLabel("tbsp"))
        assertEquals("tbsp", PortionUnitNormalizer.normalizeUnitLabel("tablespoon"))
        assertEquals("tbsp", PortionUnitNormalizer.normalizeUnitLabel("tablespoons"))
        assertEquals("tbsp", PortionUnitNormalizer.normalizeUnitLabel("T"))

        assertEquals("tsp", PortionUnitNormalizer.normalizeUnitLabel("tsp"))
        assertEquals("tsp", PortionUnitNormalizer.normalizeUnitLabel("teaspoon"))
        assertEquals("tsp", PortionUnitNormalizer.normalizeUnitLabel("teaspoons"))
        assertEquals("tsp", PortionUnitNormalizer.normalizeUnitLabel("t"))

        assertEquals("cup", PortionUnitNormalizer.normalizeUnitLabel("cups"))
        assertEquals("slice", PortionUnitNormalizer.normalizeUnitLabel("slices"))
        assertEquals("bowl", PortionUnitNormalizer.normalizeUnitLabel("bowls"))
        assertEquals("stick", PortionUnitNormalizer.normalizeUnitLabel("sticks"))
        assertEquals("serving", PortionUnitNormalizer.normalizeUnitLabel("servings"))
        assertEquals("sandwich", PortionUnitNormalizer.normalizeUnitLabel("sandwiches"))
        assertEquals("burger", PortionUnitNormalizer.normalizeUnitLabel("burgers"))
        assertEquals("pie", PortionUnitNormalizer.normalizeUnitLabel("pies"))
        assertEquals("scoop", PortionUnitNormalizer.normalizeUnitLabel("scoops"))
        assertEquals("pack", PortionUnitNormalizer.normalizeUnitLabel("packs"))
        assertEquals("bar", PortionUnitNormalizer.normalizeUnitLabel("bars"))
        assertEquals("can", PortionUnitNormalizer.normalizeUnitLabel("cans"))
        assertEquals("bottle", PortionUnitNormalizer.normalizeUnitLabel("bottles"))
        assertEquals("fl oz", PortionUnitNormalizer.normalizeUnitLabel("fl. oz."))
        assertEquals("fl oz", PortionUnitNormalizer.normalizeUnitLabel("fluid ounces"))
    }

    @Test
    fun normalizeUnitLabel_stripsIsolatedLeadingCountsAndPreservesCustomUnits() {
        assertEquals("slice", PortionUnitNormalizer.normalizeUnitLabel("2 slices"))
        assertEquals("cup", PortionUnitNormalizer.normalizeUnitLabel("1.5 cups"))
        assertEquals("cup", PortionUnitNormalizer.normalizeUnitLabel("2 / 3 cups"))
        assertEquals("2 / 3", PortionUnitNormalizer.normalizeUnitLabel("2 / 3"))
        assertEquals("plate", PortionUnitNormalizer.normalizeUnitLabel("  Plates  "))
        assertEquals("glass", PortionUnitNormalizer.normalizeUnitLabel("glasses"))
        assertEquals("glass", PortionUnitNormalizer.normalizeUnitLabel("glass"))
        assertEquals("berry", PortionUnitNormalizer.normalizeUnitLabel("berries"))
        assertEquals("cherry", PortionUnitNormalizer.normalizeUnitLabel("cherries"))
        assertEquals("anchovy", PortionUnitNormalizer.normalizeUnitLabel("anchovies"))
        assertEquals("fry", PortionUnitNormalizer.normalizeUnitLabel("fries"))
        assertEquals("raspberry", PortionUnitNormalizer.normalizeUnitLabel("raspberries"))
        assertEquals("series", PortionUnitNormalizer.normalizeUnitLabel("series"))
        assertEquals("species", PortionUnitNormalizer.normalizeUnitLabel("species"))
        assertEquals("tomato", PortionUnitNormalizer.normalizeUnitLabel("tomatoes"))
        assertEquals("potato", PortionUnitNormalizer.normalizeUnitLabel("potatoes"))
        assertEquals("half", PortionUnitNormalizer.normalizeUnitLabel("halves"))
        assertEquals("bean", PortionUnitNormalizer.normalizeUnitLabel("beans"))
        assertEquals("nut", PortionUnitNormalizer.normalizeUnitLabel("nuts"))
        assertEquals("6-inch sub", PortionUnitNormalizer.normalizeUnitLabel("6-inch sub"))
        assertEquals("", PortionUnitNormalizer.normalizeUnitLabel("   \t\n "))
    }

    @Test
    fun pluralize_handlesStandardInvariantsIrregularsAndGenericFallback() {
        // Invariants
        assertEquals("g", PortionUnitNormalizer.pluralize("g"))
        assertEquals("oz", PortionUnitNormalizer.pluralize("oz"))
        assertEquals("tbsp", PortionUnitNormalizer.pluralize("tbsp"))
        assertEquals("tsp", PortionUnitNormalizer.pluralize("tsp"))
        assertEquals("ml", PortionUnitNormalizer.pluralize("ml"))
        assertEquals("fl oz", PortionUnitNormalizer.pluralize("fl oz"))
        assertEquals("whole", PortionUnitNormalizer.pluralize("whole"))

        // Standard plurals
        assertEquals("pieces", PortionUnitNormalizer.pluralize("piece"))
        assertEquals("slices", PortionUnitNormalizer.pluralize("slice"))
        assertEquals("servings", PortionUnitNormalizer.pluralize("serving"))
        assertEquals("sandwiches", PortionUnitNormalizer.pluralize("sandwich"))
        assertEquals("cups", PortionUnitNormalizer.pluralize("cup"))

        // Generic fallback
        assertEquals("boxes", PortionUnitNormalizer.pluralize("box"))
        assertEquals("dishes", PortionUnitNormalizer.pluralize("dish"))
        assertEquals("glasses", PortionUnitNormalizer.pluralize("glass"))
        assertEquals("patties", PortionUnitNormalizer.pluralize("patty"))
        assertEquals("trays", PortionUnitNormalizer.pluralize("tray"))
        assertEquals("plates", PortionUnitNormalizer.pluralize("plate"))
        assertEquals("leaves", PortionUnitNormalizer.pluralize("leaf"))
    }

    @Test
    fun parseServingLabel_parsesNonGramServingsAndReturnsNullForGrams() {
        assertEquals(4.0 to "piece", PortionUnitNormalizer.parseServingLabel("4 pcs", 100.0))
        assertEquals(4.0 to "piece", PortionUnitNormalizer.parseServingLabel("4pcs", 100.0))
        assertEquals(1.0 to "bowl", PortionUnitNormalizer.parseServingLabel("1 bowl", 270.0))
        assertEquals(2.0 to "stick", PortionUnitNormalizer.parseServingLabel("2 sticks", 140.0))
        assertEquals(1.5 to "cup", PortionUnitNormalizer.parseServingLabel("1.5 cups", 360.0))
        assertEquals(0.5 to "cup", PortionUnitNormalizer.parseServingLabel("1/2 cup", 120.0))
        assertEquals(1.0 to "fl oz", PortionUnitNormalizer.parseServingLabel("1 fl. oz.", 30.0))

        assertNull(PortionUnitNormalizer.parseServingLabel("100g", 100.0))
        assertNull(PortionUnitNormalizer.parseServingLabel("100 g", 100.0))
        assertNull(PortionUnitNormalizer.parseServingLabel("50 grams", 50.0))
        assertNull(PortionUnitNormalizer.parseServingLabel("150g tub", 150.0))
        assertNull(PortionUnitNormalizer.parseServingLabel("   ", 100.0))
        assertNull(PortionUnitNormalizer.parseServingLabel("1 slice", -5.0))
    }

    @Test
    fun buildAvailablePortions_sortsDeduplicatesAndAppendsUniversalGramAndOunce() {
        val foodPortions = listOf(
            FoodPortion(id = 2L, unitLabel = "whole", gramsPerUnit = 760.0, defaultQuantity = 1.0, sortOrder = 1),
            FoodPortion(id = 1L, unitLabel = "slices", gramsPerUnit = 95.0, defaultQuantity = 1.0, sortOrder = 0),
            FoodPortion(id = 3L, unitLabel = "g", gramsPerUnit = 1.0, defaultQuantity = 100.0, sortOrder = 2),
            FoodPortion(id = 5L, unitLabel = "slice", gramsPerUnit = 90.0, defaultQuantity = 1.0, sortOrder = 4),
        )

        val available = PortionUnitNormalizer.buildAvailablePortions(foodPortions)
        assertEquals(4, available.size)

        assertEquals("slice", available[0].unitLabel)
        assertEquals(95.0, available[0].gramsPerUnit, 1e-9)
        assertFalse(available[0].isUniversal)

        assertEquals("whole", available[1].unitLabel)
        assertFalse(available[1].isUniversal)

        assertEquals("g", available[2].unitLabel)
        assertEquals(1.0, available[2].gramsPerUnit, 1e-9)
        assertEquals(100.0, available[2].defaultQuantity, 1e-9)
        assertTrue(available[2].isUniversal)

        assertEquals("oz", available[3].unitLabel)
        assertEquals(28.3495, available[3].gramsPerUnit, 1e-9)
        assertEquals(1.0, available[3].defaultQuantity, 1e-9)
        assertTrue(available[3].isUniversal)
    }

    @Test
    fun buildAvailablePortions_preservesFoodSpecificOunceWithoutDuplicatingUniversalOunce() {
        val foodPortions = listOf(
            FoodPortion(id = 4L, unitLabel = "ounces", gramsPerUnit = 28.25, defaultQuantity = 4.0, sortOrder = 0),
            FoodPortion(id = 1L, unitLabel = "slice", gramsPerUnit = 30.0, defaultQuantity = 1.0, sortOrder = 1),
            FoodPortion(id = 3L, unitLabel = "g", gramsPerUnit = 1.0, defaultQuantity = 100.0, sortOrder = 2),
        )

        val available = PortionUnitNormalizer.buildAvailablePortions(foodPortions)
        assertEquals(listOf("oz", "slice", "g"), available.map { it.unitLabel })

        val oz = available[0]
        assertEquals(4L, oz.id)
        assertEquals(28.25, oz.gramsPerUnit, 1e-9)
        assertEquals(4.0, oz.defaultQuantity, 1e-9)
        assertEquals(0, oz.sortOrder)
        assertFalse(oz.isUniversal)

        assertFalse(available[1].isUniversal)
        assertTrue(available[2].isUniversal)
        assertEquals(2, available[2].sortOrder)
    }

    @Test
    fun isGramUnit_identifiesGramAliasesAndRejectsOthers() {
        assertTrue(PortionUnitNormalizer.isGramUnit("g"))
        assertTrue(PortionUnitNormalizer.isGramUnit("G"))
        assertTrue(PortionUnitNormalizer.isGramUnit("gram"))
        assertTrue(PortionUnitNormalizer.isGramUnit("grams"))
        assertFalse(PortionUnitNormalizer.isGramUnit("oz"))
        assertFalse(PortionUnitNormalizer.isGramUnit("slice"))
        assertFalse(PortionUnitNormalizer.isGramUnit(null))
        assertFalse(PortionUnitNormalizer.isGramUnit(""))
    }

    @Test
    fun validationGuards_enforcesPortionInvariants() {
        assertEquals(2.5, ValidationGuards.requirePositiveQuantity(2.5), 1e-9)
        assertThrows(IllegalArgumentException::class.java) { ValidationGuards.requirePositiveQuantity(0.0) }
        assertThrows(IllegalArgumentException::class.java) { ValidationGuards.requirePositiveQuantity(-1.0) }
        assertThrows(IllegalArgumentException::class.java) { ValidationGuards.requirePositiveQuantity(Double.NaN) }

        assertEquals("piece", ValidationGuards.requireNonGramUnitLabel("pcs"))
        assertThrows(IllegalArgumentException::class.java) { ValidationGuards.requireNonGramUnitLabel("g") }
        assertThrows(IllegalArgumentException::class.java) { ValidationGuards.requireNonGramUnitLabel("grams") }
        assertThrows(IllegalArgumentException::class.java) { ValidationGuards.requireNonGramUnitLabel("  ") }
        assertThrows(IllegalArgumentException::class.java) { ValidationGuards.requireNonGramUnitLabel("cup\u0000") }
        assertThrows(IllegalArgumentException::class.java) { ValidationGuards.requireNonGramUnitLabel("0.5") }
        assertThrows(IllegalArgumentException::class.java) { ValidationGuards.requireNonGramUnitLabel("1/2") }
        assertThrows(IllegalArgumentException::class.java) { ValidationGuards.requireNonGramUnitLabel("2 / 3") }
        assertThrows(IllegalArgumentException::class.java) { ValidationGuards.requireNonGramUnitLabel("3 / 4") }

        val valid = ValidationGuards.requirePortionList(
            listOf(
                FoodPortion(unitLabel = "pcs", gramsPerUnit = 25.0, defaultQuantity = 4.0, sortOrder = 0),
                FoodPortion(unitLabel = "order", gramsPerUnit = 100.0, defaultQuantity = 1.0, sortOrder = 1),
            )
        )
        assertEquals("piece", valid[0].unitLabel)
        assertEquals("order", valid[1].unitLabel)

        // Duplicate normalized unitLabel rejected
        assertThrows(IllegalArgumentException::class.java) {
            ValidationGuards.requirePortionList(
                listOf(
                    FoodPortion(unitLabel = "pc", gramsPerUnit = 25.0, sortOrder = 0),
                    FoodPortion(unitLabel = "pieces", gramsPerUnit = 30.0, sortOrder = 1),
                )
            )
        }
        // Duplicate sortOrder rejected
        assertThrows(IllegalArgumentException::class.java) {
            ValidationGuards.requirePortionList(
                listOf(
                    FoodPortion(unitLabel = "slice", gramsPerUnit = 50.0, sortOrder = 0),
                    FoodPortion(unitLabel = "whole", gramsPerUnit = 400.0, sortOrder = 0),
                )
            )
        }
        // Sub-0.1g gramsPerUnit rejected
        assertThrows(IllegalArgumentException::class.java) {
            ValidationGuards.requirePortionList(
                listOf(FoodPortion(unitLabel = "pinch", gramsPerUnit = 0.05, sortOrder = 0))
            )
        }
    }

    @Test
    fun domainModels_deriveDefaultPortionLabelAndGramsFromSortedPortions() {
        val siomaiPortions = listOf(
            FoodPortion(id = 2L, unitLabel = "order", gramsPerUnit = 100.0, defaultQuantity = 1.0, sortOrder = 1),
            FoodPortion(id = 1L, unitLabel = "piece", gramsPerUnit = 25.0, defaultQuantity = 4.0, sortOrder = 0),
        )
        val catalogItem = CatalogFoodItem(
            id = 1L,
            name = "Pork Siomai",
            kcalPer100g = 225.0,
            proteinPer100g = 12.5,
            carbsPer100g = 15.0,
            fatPer100g = 12.5,
            portions = siomaiPortions,
        )
        assertNotNull(catalogItem.defaultPortion)
        assertEquals("piece", catalogItem.defaultPortion?.unitLabel)
        assertEquals("4 pieces", catalogItem.defaultServingLabel)
        assertEquals(100.0, catalogItem.defaultServingGrams, 1e-9)

        val emptyPortionItem = UnifiedFoodItem(
            sourceType = FoodOriginType.CUSTOM,
            id = 2L,
            name = "Oats",
            kcalPer100g = 380.0,
            proteinPer100g = 13.0,
            carbsPer100g = 68.0,
            fatPer100g = 7.0,
        )
        assertNull(emptyPortionItem.defaultPortion)
        assertEquals("100g", emptyPortionItem.defaultServingLabel)
        assertEquals(100.0, emptyPortionItem.defaultServingGrams, 1e-9)
    }

    @Test
    fun reviewMealItem_withUpdatedPortion_scalesMacrosAndUpdatesServingUnit() {
        val unlinked = ReviewMealItem(
            localId = "ai-1",
            name = "Pork Siomai",
            estimatedGrams = 100.0,
            kcal = 225.0,
            proteinG = 12.5,
            carbsG = 15.0,
            fatG = 12.5,
            servingQuantity = 4.0,
            servingUnit = "piece",
            availablePortions = PortionUnitNormalizer.buildAvailablePortions(
                listOf(FoodPortion(unitLabel = "piece", gramsPerUnit = 25.0, defaultQuantity = 4.0, sortOrder = 0))
            ),
        )

        val doubled = unlinked.withUpdatedPortion(quantity = 8.0, unit = "pcs", newGrams = 200.0)
        assertEquals(8.0, doubled.servingQuantity!!, 1e-9)
        assertEquals("piece", doubled.servingUnit)
        assertEquals(200.0, doubled.estimatedGrams, 1e-9)
        assertEquals(450.0, doubled.kcal, 1e-9)
        assertEquals(25.0, doubled.proteinG, 1e-9)

        val gramSelected = doubled.withUpdatedPortion(quantity = 150.0, unit = "g", newGrams = 150.0)
        assertNull(gramSelected.servingQuantity)
        assertNull(gramSelected.servingUnit)
        assertEquals(150.0, gramSelected.estimatedGrams, 1e-9)
        assertEquals(337.5, gramSelected.kcal, 1e-9)

        // Modified catalog match preserves isModifiedFromCatalog and scales proportionally
        val modifiedCatalog = ReviewMealItem(
            localId = "cat-1",
            name = "Custom Banana",
            estimatedGrams = 100.0,
            kcal = 120.0,
            proteinG = 1.5,
            carbsG = 30.0,
            fatG = 0.5,
            catalogMatch = CatalogMatchSnapshot(
                catalogFoodId = 173944L,
                originalName = "Bananas, raw",
                kcalPer100g = 89.0,
                proteinPer100g = 1.09,
                carbsPer100g = 22.84,
                fatPer100g = 0.33,
            ),
            isModifiedFromCatalog = true,
            saveToMyFoods = true,
        )
        val scaledModified = modifiedCatalog.withUpdatedPortion(quantity = 2.0, unit = "pieces", newGrams = 240.0)
        assertTrue(scaledModified.isModifiedFromCatalog)
        assertTrue(scaledModified.saveToMyFoods)
        assertEquals(2.0, scaledModified.servingQuantity!!, 1e-9)
        assertEquals("piece", scaledModified.servingUnit)
        assertEquals(288.0, scaledModified.kcal, 1e-9)

        // Guard branches: invalid newGrams return this unchanged
        listOf(
            0.0,
            -10.0,
            Double.NaN,
            Double.POSITIVE_INFINITY,
            Double.NEGATIVE_INFINITY,
            ValidationGuards.MAX_DOMAIN_REAL + 1.0,
        ).forEach { badGrams ->
            assertEquals("Expected unchanged for badGrams=$badGrams", doubled, doubled.withUpdatedPortion(2.0, "piece", badGrams))
            assertEquals("Expected unchanged for gram badGrams=$badGrams", doubled, doubled.withUpdatedPortion(100.0, "g", badGrams))
        }

        // Guard branches: invalid quantity on non-gram unit returns this unchanged
        listOf(
            0.0,
            -2.0,
            Double.NaN,
            Double.POSITIVE_INFINITY,
            Double.NEGATIVE_INFINITY,
            ValidationGuards.MAX_DOMAIN_REAL + 1.0,
        ).forEach { badQty ->
            assertEquals("Expected unchanged for badQty=$badQty", doubled, doubled.withUpdatedPortion(badQty, "piece", 100.0))
        }

        // Guard branch: blank / whitespace unit returns this unchanged
        listOf("", "   \t\n ").forEach { blankUnit ->
            assertEquals("Expected unchanged for blankUnit='$blankUnit'", doubled, doubled.withUpdatedPortion(2.0, blankUnit, 100.0))
        }

        // Guard branch: gram unit ignores quantity and still clears servingQuantity/servingUnit
        val gramIgnoresQty = doubled.withUpdatedPortion(quantity = Double.NaN, unit = "grams", newGrams = 100.0)
        assertNull(gramIgnoresQty.servingQuantity)
        assertNull(gramIgnoresQty.servingUnit)
        assertEquals(100.0, gramIgnoresQty.estimatedGrams, 1e-9)

        // Guard branch: macro-scaling overflow on non-gram and gram units returns this unchanged
        val highCalItem = ReviewMealItem(
            localId = "high-cal",
            name = "Extreme Density",
            estimatedGrams = 1.0,
            kcal = ValidationGuards.MAX_DOMAIN_REAL / 2.0,
            proteinG = 0.0,
            carbsG = 0.0,
            fatG = 0.0,
            servingQuantity = 1.0,
            servingUnit = "scoop",
        )
        assertEquals(highCalItem, highCalItem.withUpdatedPortion(quantity = 3.0, unit = "scoops", newGrams = 3.0))
        assertEquals(highCalItem, highCalItem.withUpdatedPortion(quantity = 3.0, unit = "g", newGrams = 3.0))

        // Guard branch: unmodified catalog macro overflow returns this unchanged
        val highCalCatalog = ReviewMealItem(
            localId = "high-cat",
            name = "Extreme Catalog Density",
            estimatedGrams = 100.0,
            kcal = ValidationGuards.MAX_DOMAIN_REAL,
            proteinG = 0.0,
            carbsG = 0.0,
            fatG = 0.0,
            catalogMatch = CatalogMatchSnapshot(
                catalogFoodId = 10L,
                originalName = "Extreme Catalog Density",
                kcalPer100g = ValidationGuards.MAX_DOMAIN_REAL,
                proteinPer100g = 0.0,
                carbsPer100g = 0.0,
                fatPer100g = 0.0,
            ),
            servingQuantity = 1.0,
            servingUnit = "serving",
        )
        assertEquals(highCalCatalog, highCalCatalog.withUpdatedPortion(quantity = 2.0, unit = "servings", newGrams = 200.0))
        assertEquals(highCalCatalog, highCalCatalog.withUpdatedPortion(quantity = 200.0, unit = "g", newGrams = 200.0))
    }

    @Test
    fun legacyServingToPortions_handlesAllFallbackAndGuardBranches() {
        // Non-finite or sub-0.1g -> empty
        assertEquals(emptyList<FoodPortion>(), legacyServingToPortions("1 slice", 0.05))
        assertEquals(emptyList<FoodPortion>(), legacyServingToPortions("1 slice", 0.0))
        assertEquals(emptyList<FoodPortion>(), legacyServingToPortions("1 slice", -10.0))
        assertEquals(emptyList<FoodPortion>(), legacyServingToPortions("1 slice", Double.NaN))
        assertEquals(emptyList<FoodPortion>(), legacyServingToPortions("1 slice", Double.POSITIVE_INFINITY))

        // Exceeds MAX_DOMAIN_REAL -> empty
        assertEquals(emptyList<FoodPortion>(), legacyServingToPortions("100g", ValidationGuards.MAX_DOMAIN_REAL + 1.0))
        assertEquals(emptyList<FoodPortion>(), legacyServingToPortions("1 bowl", ValidationGuards.MAX_DOMAIN_REAL + 1.0))

        // Parseable non-gram serving label
        val slices = legacyServingToPortions("2 slices", 100.0)
        assertEquals(1, slices.size)
        assertEquals("slice", slices[0].unitLabel)
        assertEquals(50.0, slices[0].gramsPerUnit, 1e-9)
        assertEquals(2.0, slices[0].defaultQuantity, 1e-9)
        assertEquals(0, slices[0].sortOrder)

        // Parseable label where perUnit < 0.1 falls back to "serving"
        val subMinPerUnit = legacyServingToPortions("20 pinches", 1.0)
        assertEquals(1, subMinPerUnit.size)
        assertEquals("serving", subMinPerUnit[0].unitLabel)
        assertEquals(1.0, subMinPerUnit[0].gramsPerUnit, 1e-9)
        assertEquals(1.0, subMinPerUnit[0].defaultQuantity, 1e-9)

        // Blank or "100g" at ~100g -> empty (default universal gram)
        assertEquals(emptyList<FoodPortion>(), legacyServingToPortions("", 100.0))
        assertEquals(emptyList<FoodPortion>(), legacyServingToPortions("   ", 100.0))
        assertEquals(emptyList<FoodPortion>(), legacyServingToPortions("100g", 100.0))
        assertEquals(emptyList<FoodPortion>(), legacyServingToPortions("100G", 100.005))

        // "100g" with non-100g weight -> fallback to "serving"
        val nonHundredGram = legacyServingToPortions("100g", 150.0)
        assertEquals(1, nonHundredGram.size)
        assertEquals("serving", nonHundredGram[0].unitLabel)
        assertEquals(150.0, nonHundredGram[0].gramsPerUnit, 1e-9)
        assertEquals(1.0, nonHundredGram[0].defaultQuantity, 1e-9)

        // Unparseable label with non-100g -> fallback to "serving"
        val blankNonHundred = legacyServingToPortions("   ", 250.0)
        assertEquals(1, blankNonHundred.size)
        assertEquals("serving", blankNonHundred[0].unitLabel)
        assertEquals(250.0, blankNonHundred[0].gramsPerUnit, 1e-9)
        assertEquals(1.0, blankNonHundred[0].defaultQuantity, 1e-9)
    }
}
