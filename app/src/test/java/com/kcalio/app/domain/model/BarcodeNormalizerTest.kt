package com.kcalio.app.domain.model

import com.kcalio.app.data.repository.ValidationGuards
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class BarcodeNormalizerTest {

    @Test
    fun normalize_acceptsValidEan13Ean8UpcAUpcEAndGtin14_withWhitespaceAndHyphens() {
        val validCases = listOf(
            "4006381333931" to "4006381333931", // EAN-13
            " 400-6381-333931 \n" to "4006381333931", // EAN-13 with whitespace & hyphens
            "0012345678905" to "0012345678905", // EAN-13 with leading zero
            "012345678905" to "012345678905", // UPC-A (12 digits)
            "036-000-29145-2" to "036000291452", // UPC-A with hyphens
            "96385074" to "96385074", // EAN-8
            "9638 5074" to "96385074", // EAN-8 with space
            "10012345678902" to "10012345678902", // GTIN-14
            "01234505" to "01234505", // UPC-E (rule d6 in 0..2)
            "04252635" to "04252635", // UPC-E (rule d6 == 3)
            "01234543" to "01234543", // UPC-E (rule d6 == 4)
            "12345656" to "12345656", // UPC-E (rule d6 in 5..9, number system 1)
        )

        for ((raw, expected) in validCases) {
            assertEquals("Expected normalized '$expected' for '$raw'", expected, BarcodeNormalizer.normalize(raw))
        }
    }

    @Test
    fun normalize_and_isValidGtinCheckDigit_rejectInvalidLengthsCheckDigitsAndNonAsciiDigits() {
        val invalidInputs = listOf(
            "",
            "   ",
            "1234567", // 7 digits (< 8)
            "123456789012345", // 15 digits (> 14)
            "4006381333932", // bad EAN-13 check digit
            "012345678906", // bad UPC-A check digit
            "96385075", // bad EAN-8 check digit
            "01234508", // bad UPC-E check digit (fails both EAN-8 and expanded UPC-A Mod-10)
            "21234505", // 8-digit starting with '2' failing EAN-8 Mod-10 (not valid UPC-E number system)
            "10012345678903", // bad GTIN-14 check digit
            "400638133393A", // alphabetic character
            "400638133393\u0000", // NUL byte
            "٤٠٠٦٣٨١٣٣٣٩٣١", // Arabic-Indic digits (non-ASCII)
            "۴۰۰۶۳۸۱۳۳۳۹۳۱", // Extended Arabic-Indic digits (non-ASCII)
            "400638133393१", // Devanagari digit (non-ASCII)
        )

        for (raw in invalidInputs) {
            assertNull("Expected null normalize() for '$raw'", BarcodeNormalizer.normalize(raw))
            assertFalse("Expected false isValidGtinCheckDigit() for '$raw'", BarcodeNormalizer.isValidGtinCheckDigit(raw))
        }
    }

    @Test
    fun expandUpcEtoUpcA_coversAllFourGs1ExpansionRules_andRejectsInvalidInputs() {
        val validExpansions = listOf(
            "01234505" to "012000003455", // d6 == 0
            "01234514" to "012100003454", // d6 == 1
            "01234523" to "012200003453", // d6 == 2
            "04252635" to "042500000265", // d6 == 3
            "01234543" to "012340000053", // d6 == 4
            "12345656" to "123456000056", // d6 == 5, number system 1
            "01234596" to "012345000096", // d6 == 9
        )

        for ((upcE, expectedUpcA) in validExpansions) {
            val expanded = BarcodeNormalizer.expandUpcEtoUpcA(upcE)
            assertEquals("Expansion mismatch for '$upcE'", expectedUpcA, expanded)
            assertTrue("Expanded UPC-A '$expectedUpcA' should pass Mod-10", BarcodeNormalizer.isValidGtinCheckDigit(expectedUpcA))
            assertTrue("UPC-E '$upcE' should validate via expanded UPC-A check digit", BarcodeNormalizer.isValidGtinCheckDigit(upcE))
        }

        // Invalid UPC-E strings
        assertNull(BarcodeNormalizer.expandUpcEtoUpcA("21234505")) // number system != 0 or 1
        assertNull(BarcodeNormalizer.expandUpcEtoUpcA("0123450")) // 7 digits
        assertNull(BarcodeNormalizer.expandUpcEtoUpcA("012345050")) // 9 digits
        assertNull(BarcodeNormalizer.expandUpcEtoUpcA("0123450A")) // non-digit
        assertNull(BarcodeNormalizer.expandUpcEtoUpcA("٠1234505")) // non-ASCII digit
    }

    @Test
    fun compressUpcAtoUpcE_coversAllFourGs1Rules_andRejectsNonCompressibleOrInvalidInputs() {
        val roundTrips = listOf(
            "012000003455" to "01234505", // d6 == 0
            "012100003454" to "01234514", // d6 == 1
            "012200003453" to "01234523", // d6 == 2
            "042500000265" to "04252635", // d6 == 3
            "012340000053" to "01234543", // d6 == 4
            "123456000056" to "12345656", // d6 == 5, number system 1
            "012345000096" to "01234596", // d6 == 9
        )

        for ((upcA, expectedUpcE) in roundTrips) {
            val compressed = BarcodeNormalizer.compressUpcAtoUpcE(upcA)
            assertEquals("Compression mismatch for '$upcA'", expectedUpcE, compressed)
            assertEquals("Round-trip expansion mismatch for '$upcA'", upcA, BarcodeNormalizer.expandUpcEtoUpcA(compressed!!))
        }

        // Non-compressible 12-digit UPC-A and invalid/unsupported inputs
        val rejected = listOf(
            "012345678905", // valid UPC-A without zero suppression
            "036000291452", // valid UPC-A with insufficient trailing zeros
            "012345000045", // valid Mod-10 UPC-A where trailing digit '4' is outside 5..9
            "212000003459", // valid Mod-10 12-digit code with number system '2' (> '1')
            "012000003457", // invalid Mod-10 check digit
            "01234505", // 8 digits (already UPC-E length)
            "0012000003455", // 13 digits (EAN-13 length)
            "01200000345A", // non-digit
            "٠12000003455", // non-ASCII digit
        )
        for (input in rejected) {
            assertNull("Expected null compressUpcAtoUpcE() for '$input'", BarcodeNormalizer.compressUpcAtoUpcE(input))
        }
    }

    @Test
    fun lookupCandidates_generatesEquivalentRepresentationsForUpcAEan13AndUpcE() {
        // 12-digit UPC-A -> itself + leading-zero EAN-13
        assertEquals(
            listOf("012345678905", "0012345678905"),
            BarcodeNormalizer.lookupCandidates("012345678905"),
        )
        assertEquals(
            listOf("012345678905", "0012345678905"),
            BarcodeNormalizer.lookupCandidates(" 012-345-678905 "),
        )

        // 13-digit EAN-13 starting with '0' -> itself + 12-digit UPC-A
        assertEquals(
            listOf("0012345678905", "012345678905"),
            BarcodeNormalizer.lookupCandidates("0012345678905"),
        )

        // 13-digit EAN-13 not starting with '0' -> only itself
        assertEquals(
            listOf("4006381333931"),
            BarcodeNormalizer.lookupCandidates("4006381333931"),
        )

        // Valid UPC-E -> itself + expanded UPC-A + leading-zero EAN-13
        assertEquals(
            listOf("01234505", "012000003455", "0012000003455"),
            BarcodeNormalizer.lookupCandidates("01234505"),
        )

        // Compressible 12-digit UPC-A -> itself + leading-zero EAN-13 + compressed UPC-E
        assertEquals(
            listOf("012000003455", "0012000003455", "01234505"),
            BarcodeNormalizer.lookupCandidates("012000003455"),
        )
        assertEquals(
            listOf("123456000056", "0123456000056", "12345656"),
            BarcodeNormalizer.lookupCandidates("123456000056"),
        )

        // Compressible leading-zero 13-digit EAN-13 -> itself + UPC-A + compressed UPC-E
        assertEquals(
            listOf("0012000003455", "012000003455", "01234505"),
            BarcodeNormalizer.lookupCandidates("0012000003455"),
        )
        assertEquals(
            listOf("0123456000056", "123456000056", "12345656"),
            BarcodeNormalizer.lookupCandidates("0123456000056"),
        )

        // Non-UPC-E EAN-8 -> only itself
        assertEquals(
            listOf("96385074"),
            BarcodeNormalizer.lookupCandidates("96385074"),
        )

        // Invalid barcode -> empty list
        assertTrue(BarcodeNormalizer.lookupCandidates("012345678906").isEmpty())
        assertTrue(BarcodeNormalizer.lookupCandidates("abc").isEmpty())
    }

    @Test
    fun formatForDisplay_formatsEan8UpcAEan13AndGtin14WithoutAlteringStoredDigits() {
        assertEquals("9638 5074", BarcodeNormalizer.formatForDisplay("96385074"))
        assertEquals("0 12345 67890 5", BarcodeNormalizer.formatForDisplay("012345678905"))
        assertEquals("4 006381 333931", BarcodeNormalizer.formatForDisplay("4006381333931"))
        assertEquals("1 00 12345 67890 2", BarcodeNormalizer.formatForDisplay("10012345678902"))
        assertEquals("not-a-barcode", BarcodeNormalizer.formatForDisplay("  not-a-barcode  "))
    }

    @Test
    fun validationGuardsRequireValidBarcode_enforcesLengthAsciiDigitsAndRejectsNulBytes() {
        assertEquals("96385074", ValidationGuards.requireValidBarcode("96385074"))
        assertEquals("10012345678902", ValidationGuards.requireValidBarcode("10012345678902"))

        val rejected = listOf(
            "",
            "1234567",
            "123456789012345",
            "01234567890\u0000",
            "\u0000012345678",
            "0123-4567",
            " 01234567 ",
            "0123456A",
            "٠١٢٣٤٥٦٧",
        )
        for (bad in rejected) {
            try {
                ValidationGuards.requireValidBarcode(bad)
                fail("Expected IllegalArgumentException for '$bad'")
            } catch (_: IllegalArgumentException) {
                // expected
            }
        }
    }
}
