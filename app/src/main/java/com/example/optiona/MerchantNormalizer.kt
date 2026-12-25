package com.example.optiona

import java.text.Normalizer
import java.util.Locale

object MerchantNormalizer {

    private const val MAX_VPA_LENGTH = 255
    private const val MAX_NAME_LENGTH = 80

    private val VPA_REGEX = Regex("^[a-z0-9._-]{2,200}@[a-z0-9]{2,50}$")
    private val NON_WHITESPACE_CONTROL_REGEX = Regex("[\\p{Cntrl}&&[^\\s]]")
    private val MULTI_SPACE_REGEX = Regex("\\s+")

    private val GENERIC_PLACEHOLDERS = setOf(
        "merchant",
        "bharatpe merchant",
        "phonepe merchant",
        "paytm merchant",
        "google pay merchant",
        "verified merchant",
        "upi merchant"
    )

    fun normalizeVpa(rawVpa: String?): String? {
        if (rawVpa.isNullOrBlank()) return null
        val normalized = Normalizer.normalize(rawVpa.trim(), Normalizer.Form.NFKC)
            .lowercase(Locale.ROOT)
        if (normalized.length > MAX_VPA_LENGTH || !VPA_REGEX.matches(normalized)) {
            return null
        }
        return normalized
    }

    /**
     * Builds a deterministic indexed key. Uses pa alone for standard P2PM/merchant QRs,
     * and appends NPCI mid/msid tags when present to separate distinct stores behind shared VPAs.
     */
    fun buildCanonicalMerchantId(
        normalizedVpa: String,
        mid: String? = null,
        msid: String? = null
    ): String {
        val cleanMid = normalizeTag(mid)
        val cleanMsid = normalizeTag(msid)
        return listOfNotNull(normalizedVpa, cleanMid, cleanMsid).joinToString("|")
    }

    fun sanitizeMerchantName(rawName: String?, decodePlusAsSpace: Boolean = false): String? {
        if (rawName.isNullOrBlank()) return null
        val preProcessed = if (decodePlusAsSpace) rawName.replace('+', ' ') else rawName
        val cleaned = Normalizer.normalize(preProcessed, Normalizer.Form.NFKC)
            .replace(NON_WHITESPACE_CONTROL_REGEX, "")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
            .take(MAX_NAME_LENGTH)
            .trim()
        return cleaned.ifEmpty { null }
    }

    fun isGenericPlaceholderName(name: String): Boolean {
        return name.trim().lowercase(Locale.ROOT) in GENERIC_PLACEHOLDERS
    }

    /**
     * Dynamic QRs (mode=02) from payment gateways sometimes mint per-order virtual VPAs
     * (e.g., pay.982374819201@icici). Skip auto-saving those to avoid unbounded junk keys.
     */
    fun isAutoSaveEligible(normalizedVpa: String, mode: String?): Boolean {
        val isDynamic = mode?.trim() == "02"
        if (!isDynamic) return true
        val handle = normalizedVpa.substringBefore('@')
        val digitCount = handle.count { it.isDigit() }
        return digitCount < 10
    }

    fun isBharatQrEmvco(rawInput: String): Boolean {
        val trimmed = rawInput.trim()
        return trimmed.startsWith("000201") && trimmed.length >= 20
    }

    private fun normalizeTag(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        return Normalizer.normalize(raw.trim(), Normalizer.Form.NFKC)
            .lowercase(Locale.ROOT)
            .replace("|", "")
            .take(64)
            .ifEmpty { null }
    }
}
