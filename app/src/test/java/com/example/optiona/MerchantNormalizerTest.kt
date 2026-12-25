package com.example.optiona

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MerchantNormalizerTest {

    @Test
    fun `normalizeVpa handles case and whitespace drift identically`() {
        val mixed = MerchantNormalizer.normalizeVpa("  GaneshDairy@OKAxis ")
        val lower = MerchantNormalizer.normalizeVpa("ganeshdairy@okaxis")
        assertEquals("ganeshdairy@okaxis", mixed)
        assertEquals(lower, mixed)
    }

    @Test
    fun `normalizeVpa rejects blank invalid and overlength handles`() {
        assertNull(MerchantNormalizer.normalizeVpa(null))
        assertNull(MerchantNormalizer.normalizeVpa("   "))
        assertNull(MerchantNormalizer.normalizeVpa("not-a-vpa"))
        assertNull(MerchantNormalizer.normalizeVpa("a@okaxis"))
        assertNull(MerchantNormalizer.normalizeVpa("has space@okaxis"))
        val tooLong = "${"a".repeat(250)}@okaxis"
        assertNull(MerchantNormalizer.normalizeVpa(tooLong))
    }

    @Test
    fun `buildCanonicalMerchantId disambiguates mid and msid behind shared VPA`() {
        val base = MerchantNormalizer.buildCanonicalMerchantId("agg@ybl")
        val storeA = MerchantNormalizer.buildCanonicalMerchantId("agg@ybl", mid = " M001 ", msid = "S01")
        val storeB = MerchantNormalizer.buildCanonicalMerchantId("agg@ybl", mid = "m001", msid = "s02")
        val storeAUpper = MerchantNormalizer.buildCanonicalMerchantId("agg@ybl", mid = "m001", msid = "s01")

        assertEquals("agg@ybl", base)
        assertEquals("agg@ybl|m001|s01", storeA)
        assertEquals(storeA, storeAUpper)
        assertNotEquals(storeA, storeB)
        assertNotEquals(base, storeA)
    }

    @Test
    fun `buildCanonicalMerchantId strips pipe delimiters from tags`() {
        val id = MerchantNormalizer.buildCanonicalMerchantId("shop@okicici", mid = "A|1", msid = "B|2")
        assertEquals("shop@okicici|a1|b2", id)
    }

    @Test
    fun `sanitizeMerchantName decodes plus collapses whitespace strips control chars and truncates`() {
        assertEquals(
            "Sharma Dairy Stores",
            MerchantNormalizer.sanitizeMerchantName("Sharma+Dairy\n\t  Stores", decodePlusAsSpace = true)
        )
        assertEquals(
            "Sharma+Dairy",
            MerchantNormalizer.sanitizeMerchantName("Sharma+Dairy", decodePlusAsSpace = false)
        )
        assertEquals(
            "Clean Shop",
            MerchantNormalizer.sanitizeMerchantName("Clean\u0000\u0007 Shop")
        )
        assertNull(MerchantNormalizer.sanitizeMerchantName("   \t\n "))

        val overLength = "A".repeat(120)
        assertEquals(80, MerchantNormalizer.sanitizeMerchantName(overLength)?.length)
    }

    @Test
    fun `isGenericPlaceholderName filters aggregator defaults`() {
        assertTrue(MerchantNormalizer.isGenericPlaceholderName("BHARATPE MERCHANT"))
        assertTrue(MerchantNormalizer.isGenericPlaceholderName("  PhonePe Merchant  "))
        assertTrue(MerchantNormalizer.isGenericPlaceholderName("Merchant"))
        assertFalse(MerchantNormalizer.isGenericPlaceholderName("Sharma Kirana"))
    }

    @Test
    fun `isAutoSaveEligible skips dynamic mode 02 ephemeral numeric handles`() {
        assertFalse(MerchantNormalizer.isAutoSaveEligible("pay.98765432101@icici", mode = "02"))
        assertTrue(MerchantNormalizer.isAutoSaveEligible("pay.98765432101@icici", mode = "01"))
        assertTrue(MerchantNormalizer.isAutoSaveEligible("pay.98765432101@icici", mode = null))
        assertTrue(MerchantNormalizer.isAutoSaveEligible("ganeshdairy@okaxis", mode = "02"))
    }

    @Test
    fun `isBharatQrEmvco detects EMVCo TLV payloads and ignores standard UPI`() {
        assertTrue(MerchantNormalizer.isBharatQrEmvco("00020101021126370014A000000677010111"))
        assertFalse(MerchantNormalizer.isBharatQrEmvco("upi://pay?pa=ganesh@okaxis&pn=Ganesh"))
        assertFalse(MerchantNormalizer.isBharatQrEmvco("000201short"))
    }
}
