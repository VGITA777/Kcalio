package com.kcalio.app.data.ocr

import com.kcalio.app.domain.model.FieldParseConfidence
import com.kcalio.app.domain.model.NutritionLabelBasis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NutritionLabelParserTest {

    @Test
    fun usFdaStandardLabel_withSubNutrientsPercentDvAndFootnote_parsesCleanly() {
        val ocr = """
            Nutrition Facts
            8 servings per container
            Serving size 2/3 cup (55g)
            Amount per serving
            Calories 230
            % Daily Value*
            Total Fat 8g 10%
            Saturated Fat 1g 5%
            Trans Fat 0g
            Cholesterol 0mg 0%
            Sodium 160mg 7%
            Total Carbohydrate 37g 13%
            Dietary Fiber 4g 14%
            Total Sugars 12g
            Includes 10g Added Sugars 20%
            Protein 3g
            * The % Daily Value tells you how much a nutrient in a serving of food contributes to a daily diet. 2,000 calories a day is used for general nutrition advice.
        """.trimIndent()

        val result = NutritionLabelParser.parse(ocr)

        assertEquals(NutritionLabelBasis.PER_SERVING, result.basis)
        assertEquals(2.0 / 3.0, result.servingQuantity!!, 1e-4)
        assertEquals("cup", result.servingUnit)
        assertEquals(55.0, result.servingGrams!!, 1e-6)
        assertEquals(230.0, result.kcal.value!!, 1e-6)
        assertEquals(FieldParseConfidence.HIGH, result.kcal.confidence)
        assertEquals(8.0, result.fatG.value!!, 1e-6)
        assertEquals(FieldParseConfidence.HIGH, result.fatG.confidence)
        assertEquals(37.0, result.carbsG.value!!, 1e-6)
        assertEquals(FieldParseConfidence.HIGH, result.carbsG.confidence)
        assertEquals(3.0, result.proteinG.value!!, 1e-6)
        assertEquals(FieldParseConfidence.HIGH, result.proteinG.confidence)
        assertNull(result.atwaterMismatchWarning)
        assertEquals(4, result.detectedValuesCount)
    }

    @Test
    fun usFdaLabel_withUnicodeHalfFractionAndOunceConversion_parsesServingCorrectly() {
        val ocr = """
            Nutrition Facts
            Serving size ½ bar (1.4 oz)
            Calories 190
            Total Fat 7g
            Total Carbohydrate 22g
            Protein 10g
        """.trimIndent()

        val result = NutritionLabelParser.parse(ocr)

        assertEquals(NutritionLabelBasis.PER_SERVING, result.basis)
        assertEquals(0.5, result.servingQuantity!!, 1e-6)
        assertEquals("bar", result.servingUnit)
        assertEquals(1.4 * 28.3495, result.servingGrams!!, 1e-3)
        assertEquals(190.0, result.kcal.value!!, 1e-6)
        assertEquals(7.0, result.fatG.value!!, 1e-6)
        assertEquals(22.0, result.carbsG.value!!, 1e-6)
        assertEquals(10.0, result.proteinG.value!!, 1e-6)
    }

    @Test
    fun usFdaLabel_withMixedFractionServing_parsesOneAndHalfCups() {
        val ocr = """
            Nutrition Facts
            Serving size 1 1/2 cups (45g)
            Calories 170
            Total Fat 3g
            Total Carbohydrate 31g
            Protein 5g
        """.trimIndent()

        val result = NutritionLabelParser.parse(ocr)

        assertEquals(1.5, result.servingQuantity!!, 1e-6)
        assertEquals("cup", result.servingUnit)
        assertEquals(45.0, result.servingGrams!!, 1e-6)
        assertEquals(170.0, result.kcal.value!!, 1e-6)
    }

    @Test
    fun usFdaLabel_withUnicodeTwoThirdsAndMilliliterBottle_parsesCorrectly() {
        val unicodeTwoThirdsOcr = """
            Nutrition Facts
            Serving size ⅔ cup (55g)
            Calories 210
            Total Fat 6g
            Total Carbohydrate 34g
            Protein 5g
        """.trimIndent()
        val twoThirdsResult = NutritionLabelParser.parse(unicodeTwoThirdsOcr)
        assertEquals(2.0 / 3.0, twoThirdsResult.servingQuantity!!, 1e-4)
        assertEquals("cup", twoThirdsResult.servingUnit)
        assertEquals(55.0, twoThirdsResult.servingGrams!!, 1e-6)

        val ocr = """
            Nutrition Facts
            Serving size 1 bottle (355 mL)
            Calories 140
            Total Fat 0g
            Total Carbohydrate 36g
            Protein 0g
        """.trimIndent()

        val result = NutritionLabelParser.parse(ocr)

        assertEquals(1.0, result.servingQuantity!!, 1e-6)
        assertEquals("bottle", result.servingUnit)
        assertEquals(355.0, result.servingGrams!!, 1e-6)
        assertEquals(140.0, result.kcal.value!!, 1e-6)
        assertEquals(0.0, result.fatG.value!!, 1e-6)
        assertEquals(36.0, result.carbsG.value!!, 1e-6)
        assertEquals(0.0, result.proteinG.value!!, 1e-6)
    }

    @Test
    fun usFdaLabel_withServingsPerContainerAndCaloriesFromFat_ignoresDistractors() {
        val ocr = """
            Nutrition Facts
            Servings Per Container: About 10
            Serving Size: 2 cookies (28g)
            Calories 150
            Calories from Fat 60
            Total Fat 7g
            Saturated Fat 3.5g
            Total Carbohydrate 20g
            Protein 2g
        """.trimIndent()

        val result = NutritionLabelParser.parse(ocr)

        assertEquals(2.0, result.servingQuantity!!, 1e-6)
        assertEquals("cookie", result.servingUnit)
        assertEquals(28.0, result.servingGrams!!, 1e-6)
        assertEquals(150.0, result.kcal.value!!, 1e-6)
        assertEquals(7.0, result.fatG.value!!, 1e-6)
        assertEquals(20.0, result.carbsG.value!!, 1e-6)
        assertEquals(2.0, result.proteinG.value!!, 1e-6)
    }

    @Test
    fun usFdaLabel_withWrappedServingLineAndNextLineCalories_usesLookahead() {
        val ocr = """
            Nutrition Facts
            Serving size
            1 slice (42g)
            Calories
            120
            Total Fat
            2g
            Total Carbohydrate
            22g
            Protein
            4g
        """.trimIndent()

        val result = NutritionLabelParser.parse(ocr)

        assertEquals(1.0, result.servingQuantity!!, 1e-6)
        assertEquals("slice", result.servingUnit)
        assertEquals(42.0, result.servingGrams!!, 1e-6)
        assertEquals(120.0, result.kcal.value!!, 1e-6)
        assertEquals(2.0, result.fatG.value!!, 1e-6)
        assertEquals(22.0, result.carbsG.value!!, 1e-6)
        assertEquals(4.0, result.proteinG.value!!, 1e-6)
    }

    @Test
    fun usFdaLabel_caloriesFromFatAppearsBeforeBareNumber_stillIgnoresCaloriesFromFat() {
        val ocr = """
            Nutrition Facts
            Serving size 1 pouch (50g)
            Calories from Fat 45
            Calories 210
            Total Fat 5g
            Total Carbohydrate 30g
            Protein 11g
        """.trimIndent()

        val result = NutritionLabelParser.parse(ocr)

        assertEquals(210.0, result.kcal.value!!, 1e-6)
        assertEquals(5.0, result.fatG.value!!, 1e-6)
        assertEquals(30.0, result.carbsG.value!!, 1e-6)
        assertEquals(11.0, result.proteinG.value!!, 1e-6)
    }

    @Test
    fun euUkDualColumnPipeDelimitedLabel_selectsPer100gColumn() {
        val ocr = """
            Nutrition Information
            Typical Values | Per 100g | Per serving (30g)
            Energy | 1850 kJ / 442 kcal | 555 kJ / 133 kcal
            Fat | 14.2 g | 4.3 g
            of which saturates | 2.1 g | 0.6 g
            Carbohydrate | 65.0 g | 19.5 g
            of which sugars | 18.0 g | 5.4 g
            Fibre | 6.5 g | 2.0 g
            Protein | 10.2 g | 3.1 g
        """.trimIndent()

        val result = NutritionLabelParser.parse(ocr)

        assertEquals(NutritionLabelBasis.PER_100G, result.basis)
        assertEquals(30.0, result.servingGrams!!, 1e-6)
        assertEquals(442.0, result.kcal.value!!, 1e-6)
        assertEquals(FieldParseConfidence.MEDIUM, result.kcal.confidence)
        assertEquals(14.2, result.fatG.value!!, 1e-6)
        assertEquals(65.0, result.carbsG.value!!, 1e-6)
        assertEquals(10.2, result.proteinG.value!!, 1e-6)
        assertNull(result.atwaterMismatchWarning)
    }

    @Test
    fun euUkDualColumnWideSpacedReversedColumns_selectsRightHandPer100gColumn() {
        val ocr = """
            Nutrition Facts
            Per serving (40g)    Per 100g
            Energy  190 kcal    475 kcal
            Fat  8.0 g    20.0 g
            of which saturates  3.0 g    7.5 g
            Carbohydrates  24.0 g    60.0 g
            of which sugars  10.0 g    25.0 g
            Protein  4.0 g    10.0 g
        """.trimIndent()

        val result = NutritionLabelParser.parse(ocr)

        assertEquals(NutritionLabelBasis.PER_100G, result.basis)
        assertEquals(40.0, result.servingGrams!!, 1e-6)
        assertEquals(475.0, result.kcal.value!!, 1e-6)
        assertEquals(20.0, result.fatG.value!!, 1e-6)
        assertEquals(60.0, result.carbsG.value!!, 1e-6)
        assertEquals(10.0, result.proteinG.value!!, 1e-6)
    }

    @Test
    fun ukSingleColumnPer100gLabel_ignoresSaturatesSugarsAndFibre() {
        val ocr = """
            NUTRITION
            Typical values per 100g:
            Energy 1088kJ / 260kcal
            Fat 12g
            of which saturates 4.5g
            Carbohydrate 28g
            of which sugars 5.2g
            Fibre 3.1g
            Protein 8.5g
            Salt 0.9g
        """.trimIndent()

        val result = NutritionLabelParser.parse(ocr)

        assertEquals(NutritionLabelBasis.PER_100G, result.basis)
        assertEquals(260.0, result.kcal.value!!, 1e-6)
        assertEquals(12.0, result.fatG.value!!, 1e-6)
        assertEquals(28.0, result.carbsG.value!!, 1e-6)
        assertEquals(8.5, result.proteinG.value!!, 1e-6)
    }

    @Test
    fun frenchCommaDecimalLabel_parsesFrenchKeywordsAndCommas() {
        val ocr = """
            Valeurs nutritionnelles pour 100g
            Energie 1004 kJ / 240 kcal
            Lipides 10,5 g
            dont acides gras saturés 2,3 g
            Glucides 25,2 g
            dont sucres 4,1 g
            Fibres alimentaires 3,0 g
            Protéines 11,3 g
        """.trimIndent()

        val result = NutritionLabelParser.parse(ocr)

        assertEquals(240.0, result.kcal.value!!, 1e-6)
        assertEquals(10.5, result.fatG.value!!, 1e-6)
        assertEquals(25.2, result.carbsG.value!!, 1e-6)
        assertEquals(11.3, result.proteinG.value!!, 1e-6)
    }

    @Test
    fun germanLabel_parsesBrennwertFettKohlenhydrateEiweiss() {
        val ocr = """
            Nährwerte pro 100 g
            Brennwert 1500 kJ / 358 kcal
            Fett 9,4 g
            Kohlenhydrate 52,0 g
            Eiweiß 14,5 g
        """.trimIndent()

        val result = NutritionLabelParser.parse(ocr)

        assertEquals(358.0, result.kcal.value!!, 1e-6)
        assertEquals(9.4, result.fatG.value!!, 1e-6)
        assertEquals(52.0, result.carbsG.value!!, 1e-6)
        assertEquals(14.5, result.proteinG.value!!, 1e-6)
    }

    @Test
    fun philippineFdaLabel_parsesTotalCarbAbbreviationAndPackServing() {
        val ocr = """
            NUTRITION FACTS
            Serving Size: 1 pack (35g)
            Servings per container: 1
            Amount Per Serving
            Calories 160
            Total Fat 6g 9%
            Saturated Fat 2.5g
            Trans Fat 0g
            Cholesterol 0mg
            Sodium 210mg 9%
            Total Carb. 23g 8%
            Dietary Fiber 1g
            Sugars 3g
            Protein 4g 8%
        """.trimIndent()

        val result = NutritionLabelParser.parse(ocr)

        assertEquals(NutritionLabelBasis.PER_SERVING, result.basis)
        assertEquals(1.0, result.servingQuantity!!, 1e-6)
        assertEquals("pack", result.servingUnit)
        assertEquals(35.0, result.servingGrams!!, 1e-6)
        assertEquals(160.0, result.kcal.value!!, 1e-6)
        assertEquals(6.0, result.fatG.value!!, 1e-6)
        assertEquals(23.0, result.carbsG.value!!, 1e-6)
        assertEquals(4.0, result.proteinG.value!!, 1e-6)
    }

    @Test
    fun kjOnlySingleColumnLabel_convertsKjToKcalWithMediumConfidence() {
        val ocr = """
            Nutrition Information
            Per 100g
            Energy 837 kJ
            Fat 4.0 g
            Carbohydrate 30.0 g
            Protein 11.0 g
        """.trimIndent()

        val result = NutritionLabelParser.parse(ocr)

        assertEquals(NutritionLabelBasis.PER_100G, result.basis)
        assertEquals(200.0, result.kcal.value!!, 0.1)
        assertEquals(FieldParseConfidence.MEDIUM, result.kcal.confidence)
        assertEquals(4.0, result.fatG.value!!, 1e-6)
        assertEquals(30.0, result.carbsG.value!!, 1e-6)
        assertEquals(11.0, result.proteinG.value!!, 1e-6)
    }

    @Test
    fun kjOnlyDualColumnLabel_convertsPer100mlKjColumnToKcal() {
        val ocr = """
            Nutrition Information
            Per 100ml    Per serving (250ml)
            Energy  180 kJ    450 kJ
            Fat  0.0 g    0.0 g
            Carbohydrates  10.5 g    26.3 g
            Protein  0.0 g    0.0 g
        """.trimIndent()

        val result = NutritionLabelParser.parse(ocr)

        assertEquals(NutritionLabelBasis.PER_100G, result.basis)
        assertEquals(250.0, result.servingGrams!!, 1e-6)
        assertEquals(43.0, result.kcal.value!!, 0.1)
        assertEquals(FieldParseConfidence.MEDIUM, result.kcal.confidence)
        assertEquals(10.5, result.carbsG.value!!, 1e-6)
    }

    @Test
    fun commaThousandsAndCommaDecimals_parsedAccurately() {
        val ocr = """
            Nutrition Information per 100g
            Energy 1,850 kJ
            Fat 12,4 g
            Carbohydrate 45,8 g
            Protein 6,2 g
        """.trimIndent()

        val result = NutritionLabelParser.parse(ocr)

        assertEquals(442.2, result.kcal.value!!, 0.1)
        assertEquals(12.4, result.fatG.value!!, 1e-6)
        assertEquals(45.8, result.carbsG.value!!, 1e-6)
        assertEquals(6.2, result.proteinG.value!!, 1e-6)
    }

    @Test
    fun ocrDigitSubstitutions_oToZeroLAndIToOneSToFive_recoveredWithMediumConfidence() {
        val ocr = """
            Nutrition Facts
            Serving size 1 scoop (30g)
            Calories 2O0
            Total Fat Sg
            Total Carbohydrate 2lg
            Protein lOg
        """.trimIndent()

        val result = NutritionLabelParser.parse(ocr)

        assertEquals(200.0, result.kcal.value!!, 1e-6)
        assertEquals(FieldParseConfidence.MEDIUM, result.kcal.confidence)
        assertEquals(5.0, result.fatG.value!!, 1e-6)
        assertEquals(FieldParseConfidence.MEDIUM, result.fatG.confidence)
        assertEquals(21.0, result.carbsG.value!!, 1e-6)
        assertEquals(FieldParseConfidence.MEDIUM, result.carbsG.confidence)
        assertEquals(10.0, result.proteinG.value!!, 1e-6)
        assertEquals(FieldParseConfidence.MEDIUM, result.proteinG.confidence)
    }

    @Test
    fun ocrSingleCharZeroAndOneWithExplicitUnit_recoveredSafely() {
        val ocr = """
            Nutrition Facts
            Serving size 1 can (330ml)
            Calories 5
            Total Fat Og
            Total Carbohydrate lg
            Protein Ig
        """.trimIndent()

        val result = NutritionLabelParser.parse(ocr)

        assertEquals(5.0, result.kcal.value!!, 1e-6)
        assertEquals(0.0, result.fatG.value!!, 1e-6)
        assertEquals(1.0, result.carbsG.value!!, 1e-6)
        assertEquals(1.0, result.proteinG.value!!, 1e-6)
    }

    @Test
    fun ocrTrailingNineMisreadAsG_withoutAtwaterNeeded_recoversZeroNineAndTwoDecimalNine() {
        val ocr = """
            Nutrition Facts
            Serving size 1 bar (40g)
            Calories 120
            Total Fat 09
            Total Carbohydrate 12.59
            Protein 17g
        """.trimIndent()

        val result = NutritionLabelParser.parse(ocr)

        assertEquals(0.0, result.fatG.value!!, 1e-6)
        assertEquals(12.5, result.carbsG.value!!, 1e-6)
        assertEquals(17.0, result.proteinG.value!!, 1e-6)
        assertNull(result.atwaterMismatchWarning)
    }

    @Test
    fun ocrTrailingNineMisreadAsG_atwaterAssistedRecovery_fixesIntegerMacrosAndClearsWarning() {
        val ocr = """
            Nutrition Facts
            Serving size 1 serving (45g)
            Calories 200
            Total Fat 89
            Total Carbohydrate 249
            Protein 89
        """.trimIndent()

        val result = NutritionLabelParser.parse(ocr)

        assertEquals(200.0, result.kcal.value!!, 1e-6)
        assertEquals(8.0, result.fatG.value!!, 1e-6)
        assertEquals(24.0, result.carbsG.value!!, 1e-6)
        assertEquals(8.0, result.proteinG.value!!, 1e-6)
        assertNull(result.atwaterMismatchWarning)
    }

    @Test
    fun atwaterMismatchWarning_triggersWhenOver35PercentAndOver40Kcal_andDowngradesKcalConfidence() {
        val ocr = """
            Nutrition Facts
            Serving size 1 piece (100g)
            Calories 600
            Total Fat 5g
            Total Carbohydrate 20g
            Protein 10g
        """.trimIndent()

        val result = NutritionLabelParser.parse(ocr)

        assertEquals(600.0, result.kcal.value!!, 1e-6)
        assertEquals(FieldParseConfidence.LOW, result.kcal.confidence)
        assertNotNull(result.atwaterMismatchWarning)
        assertTrue(result.atwaterMismatchWarning!!.contains("600"))
        assertTrue(result.atwaterMismatchWarning!!.contains("165"))
    }

    @Test
    fun atwaterBoundary_within40KcalDifference_doesNotTriggerWarningOrDowngrade() {
        val ocr = """
            Nutrition Facts
            Serving size 1 bowl (150g)
            Calories 220
            Total Fat 10g
            Total Carbohydrate 20g
            Protein 10g
        """.trimIndent()

        val result = NutritionLabelParser.parse(ocr)

        assertEquals(220.0, result.kcal.value!!, 1e-6)
        assertEquals(FieldParseConfidence.HIGH, result.kcal.confidence)
        assertNull(result.atwaterMismatchWarning)
    }

    @Test
    fun zeroCalorieDietBeverage_parsesAllZerosWithoutAtwaterWarning() {
        val ocr = """
            Nutrition Facts
            Serving size 1 can (355mL)
            Calories 0
            Total Fat 0g
            Total Carbohydrate 0g
            Protein 0g
        """.trimIndent()

        val result = NutritionLabelParser.parse(ocr)

        assertEquals(0.0, result.kcal.value!!, 1e-6)
        assertEquals(0.0, result.fatG.value!!, 1e-6)
        assertEquals(0.0, result.carbsG.value!!, 1e-6)
        assertEquals(0.0, result.proteinG.value!!, 1e-6)
        assertEquals(4, result.detectedValuesCount)
        assertNull(result.atwaterMismatchWarning)
    }

    @Test
    fun subNutrientsWithoutTotalFatOrTotalCarb_neverConfusedForTotals() {
        val ocr = """
            Nutrition Facts
            Serving size 1 muffin (60g)
            Calories 240
            Saturated Fat 5g
            Trans Fat 1g
            Dietary Fiber 6g
            Total Sugars 14g
            Added Sugars 10g
            Protein 4g
        """.trimIndent()

        val result = NutritionLabelParser.parse(ocr)

        assertEquals(240.0, result.kcal.value!!, 1e-6)
        assertNull(result.fatG.value)
        assertEquals(FieldParseConfidence.MISSING, result.fatG.confidence)
        assertNull(result.carbsG.value)
        assertEquals(FieldParseConfidence.MISSING, result.carbsG.confidence)
        assertEquals(4.0, result.proteinG.value!!, 1e-6)
        assertEquals(2, result.detectedValuesCount)
    }

    @Test
    fun footnote2000And2500Calories_rejectedWhenMainCaloriesLineAbsent() {
        val ocr = """
            Total Fat 4g 5%
            Total Carbohydrate 18g 7%
            Protein 6g
            * Percent Daily Values are based on a 2,000 calorie diet.
            2,000 calories a day is used for general nutrition advice.
            2,500 calories
        """.trimIndent()

        val result = NutritionLabelParser.parse(ocr)

        assertNull(result.kcal.value)
        assertEquals(FieldParseConfidence.MISSING, result.kcal.confidence)
        assertEquals(4.0, result.fatG.value!!, 1e-6)
        assertEquals(18.0, result.carbsG.value!!, 1e-6)
        assertEquals(6.0, result.proteinG.value!!, 1e-6)
        assertEquals(3, result.detectedValuesCount)
    }

    @Test
    fun milligramMacroUnits_convertedToGrams() {
        val ocr = """
            Nutrition Facts
            Serving size 1 packet (5g)
            Calories 10
            Total Fat 250 mg
            Total Carbohydrate 1500mg
            Protein 500mg
        """.trimIndent()

        val result = NutritionLabelParser.parse(ocr)

        assertEquals(10.0, result.kcal.value!!, 1e-6)
        assertEquals(0.25, result.fatG.value!!, 1e-6)
        assertEquals(1.5, result.carbsG.value!!, 1e-6)
        assertEquals(0.5, result.proteinG.value!!, 1e-6)
    }

    @Test
    fun per100gSingleColumnWithPlainFatCarbsProteinKeywords_setsPer100gBasis() {
        val ocr = """
            Nutrition Facts per 100g
            Energy 310 kcal
            Fat 6.5g
            Carbs 42.0g
            Protein 18.0g
        """.trimIndent()

        val result = NutritionLabelParser.parse(ocr)

        assertEquals(NutritionLabelBasis.PER_100G, result.basis)
        assertEquals(310.0, result.kcal.value!!, 1e-6)
        assertEquals(6.5, result.fatG.value!!, 1e-6)
        assertEquals(42.0, result.carbsG.value!!, 1e-6)
        assertEquals(18.0, result.proteinG.value!!, 1e-6)
    }

    @Test
    fun partialLabel_extractsOnlyPresentFieldsAndSetsMissingConfidenceOnOthers() {
        val ocr = """
            Amount per serving
            Calories 150
            Protein 12g
        """.trimIndent()

        val result = NutritionLabelParser.parse(ocr)

        assertEquals(NutritionLabelBasis.PER_SERVING, result.basis)
        assertEquals(150.0, result.kcal.value!!, 1e-6)
        assertEquals(12.0, result.proteinG.value!!, 1e-6)
        assertNull(result.carbsG.value)
        assertEquals(FieldParseConfidence.MISSING, result.carbsG.confidence)
        assertNull(result.fatG.value)
        assertEquals(FieldParseConfidence.MISSING, result.fatG.confidence)
        assertEquals(2, result.detectedValuesCount)
        assertNull(result.atwaterMismatchWarning)
    }

    @Test
    fun blankAndGarbageOcrText_returnsAllMissingAndZeroCount() {
        for (input in listOf(
            "",
            "   \n\t  ",
            "Ingredients: wheat flour, sugar, palm oil, salt.\nBest before 12/2027\nStore in a cool dry place.",
        )) {
            val result = NutritionLabelParser.parse(input)
            assertEquals(0, result.detectedValuesCount)
            assertNull(result.kcal.value)
            assertNull(result.proteinG.value)
            assertNull(result.carbsG.value)
            assertNull(result.fatG.value)
            assertEquals(FieldParseConfidence.MISSING, result.kcal.confidence)
            assertEquals(FieldParseConfidence.MISSING, result.proteinG.confidence)
            assertEquals(FieldParseConfidence.MISSING, result.carbsG.confidence)
            assertEquals(FieldParseConfidence.MISSING, result.fatG.confidence)
            assertNull(result.atwaterMismatchWarning)
            assertEquals(input, result.rawOcrText)
        }
    }

    @Test
    fun philippineTabularLabel_withInlineCaloriesFromFatHeaderUnitsAndTransFat_parsesAccurately() {
        val ocr = """
            Nutrition Facts
            Serving Size   75g
            Servings per pack   1
            Amount Per Serving
            Calories (kcal)   305   Calories from Fat 77   13%
            Total Fat (g)   9
            Saturated Fat (g)   5
            TransFat (g)   0
            Cholesterol (mg)   1
            Sodium (mg)   1220
            Total Carbohydrate (g)   49
            Dietary Fiber (g)   3.2   13%
            Sugars (g)   2
            Protein (g)   8   11%
            Iron, mg   1.8   15%
            * Percent REI/RNI values are based on PDRI 2015 reference adult requirement of 19-29 years old.
        """.trimIndent()

        val result = NutritionLabelParser.parse(ocr)

        assertEquals(NutritionLabelBasis.PER_SERVING, result.basis)
        assertEquals(75.0, result.servingGrams!!, 1e-6)
        assertEquals(305.0, result.kcal.value!!, 1e-6)
        assertEquals(FieldParseConfidence.HIGH, result.kcal.confidence)
        assertEquals(9.0, result.fatG.value!!, 1e-6)
        assertEquals(FieldParseConfidence.HIGH, result.fatG.confidence)
        // Must NOT be truncated from 49 -> 4 via trailing-9 heuristic because "(g)" is declared on header
        assertEquals(49.0, result.carbsG.value!!, 1e-6)
        assertEquals(FieldParseConfidence.HIGH, result.carbsG.confidence)
        assertEquals(8.0, result.proteinG.value!!, 1e-6)
        assertEquals(FieldParseConfidence.HIGH, result.proteinG.confidence)
        assertNull(result.atwaterMismatchWarning)
        assertEquals(4, result.detectedValuesCount)
    }

    @Test
    fun canadianBilingualLabel_withPerFractionCanAndDualLanguageHeaders_parsesCleanly() {
        val ocr = """
            Nutrition Facts
            Valeur nutritive
            Per 1/6 can (55 g)
            par 1/6 de boîte (55 g)
            Calories 180   % Daily Value*
            % valeur quotidienne*
            Fat / Lipides 16 g   21 %
            Saturated / saturés 6 g   30 %
            + Trans / trans 0 g
            Carbohydrate / Glucides 1 g   0 %
            Fibre / Fibres 0 g
            Sugars / Sucres 1 g   1 %
            Protein / Protéines 7 g
            Cholesterol / Cholestérol 40 mg
            Sodium 560 mg   24 %
            *5% or less is a little, 15% or more is a lot / *5% ou moins c'est peu, 15% ou plus c'est beaucoup
        """.trimIndent()

        val result = NutritionLabelParser.parse(ocr)

        assertEquals(NutritionLabelBasis.PER_SERVING, result.basis)
        assertEquals(1.0 / 6.0, result.servingQuantity!!, 1e-4)
        assertEquals("can", result.servingUnit)
        assertEquals(55.0, result.servingGrams!!, 1e-6)
        assertEquals(180.0, result.kcal.value!!, 1e-6)
        assertEquals(16.0, result.fatG.value!!, 1e-6)
        assertEquals(1.0, result.carbsG.value!!, 1e-6)
        assertEquals(7.0, result.proteinG.value!!, 1e-6)
        assertNull(result.atwaterMismatchWarning)
        assertEquals(4, result.detectedValuesCount)
    }

    @Test
    fun parseSpatial_handlesCurvedPhilippineTableAndBlendsOcrConfidence() {
        fun box(text: String, x: Float, y: Float, w: Float, conf: Float = 0.94f): OcrTextBox =
            OcrTextBox(
                text = text,
                confidence = conf,
                quad = OcrQuad.fromAxisAligned(x, y, x + w, y + 24f),
            )

        val boxes = listOf(
            box("Nutrition Facts", 30f, 30f, 220f),
            box("Serving Size", 30f, 75f, 130f),
            box("75g", 280f, 78f, 48f),
            box("Calories (kcal)", 30f, 130f, 150f),
            box("305", 260f, 134f, 52f, conf = 0.96f),
            box("Calories from Fat 77", 360f, 137f, 180f),
            box("13%", 590f, 140f, 45f),
            box("Total Fat (g)", 30f, 175f, 135f),
            box("9", 275f, 179f, 24f, conf = 0.52f), // low OCR confidence should propagate
            box("TransFat (g)", 40f, 215f, 130f),
            box("0", 275f, 219f, 22f),
            box("Total Carbohydrate (g)", 30f, 255f, 210f),
            box("49", 270f, 259f, 36f, conf = 0.95f),
            box("Protein (g)", 30f, 295f, 110f),
            box("8", 275f, 299f, 24f, conf = 0.93f),
            box("11%", 590f, 304f, 45f),
        )

        val result = NutritionLabelParser.parseSpatial(boxes)

        assertEquals(75.0, result.servingGrams!!, 1e-6)
        assertEquals(305.0, result.kcal.value!!, 1e-6)
        assertEquals(FieldParseConfidence.HIGH, result.kcal.confidence)
        assertEquals(9.0, result.fatG.value!!, 1e-6)
        assertEquals(FieldParseConfidence.LOW, result.fatG.confidence)
        assertEquals(49.0, result.carbsG.value!!, 1e-6)
        assertEquals(FieldParseConfidence.HIGH, result.carbsG.confidence)
        assertEquals(8.0, result.proteinG.value!!, 1e-6)
        assertEquals(FieldParseConfidence.HIGH, result.proteinG.confidence)
    }
}
