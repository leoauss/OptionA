package com.example.optiona

import android.net.Uri

data class ParsedUpiQr(
    val rawQrString: String,         // 100% unmodified for TPAP image share
    val vpa: String,                 // Pure VPA (used by TpapHandoffManager for >₹2,000 clipboard copy)
    val canonicalMerchantId: String, // Normalized indexed DB key (pa or pa|mid|msid)
    val rawPayeeName: String?,       // Sanitized 'pn' if meaningful; null if missing or generic
    val payeeName: String,           // Display fallback (rawPayeeName ?: vpa)
    val mcc: String?,                // mc: 4-digit ISO 18245 code (e.g. "5451")
    val category: String,            // Resolved human-readable category
    val presetAmount: String?,       // am: Present only on dynamic/fixed-amount QRs
    val isAutoSaveEligible: Boolean
)

sealed interface QrParseResult {
    data class Valid(val qr: ParsedUpiQr) : QrParseResult
    data class UnsupportedBharatQr(val rawValue: String) : QrParseResult
    data object Ignored : QrParseResult
}

object UpiQrParser {
    fun parseResult(rawValue: String): QrParseResult {
        val trimmed = rawValue.trim()
        if (trimmed.isEmpty()) return QrParseResult.Ignored

        if (MerchantNormalizer.isBharatQrEmvco(trimmed)) {
            return QrParseResult.UnsupportedBharatQr(trimmed)
        }

        if (!trimmed.startsWith("upi://pay", ignoreCase = true)) {
            return QrParseResult.Ignored
        }

        val uri = Uri.parse(trimmed)
        val rawPa = uri.getQueryParameter("pa")
        val normalizedVpa = MerchantNormalizer.normalizeVpa(rawPa) ?: return QrParseResult.Ignored

        val mid = uri.getQueryParameter("mid")
        val msid = uri.getQueryParameter("msid")
        val mode = uri.getQueryParameter("mode")

        val canonicalId = MerchantNormalizer.buildCanonicalMerchantId(
            normalizedVpa = normalizedVpa,
            mid = mid,
            msid = msid
        )

        val cleanedPn = MerchantNormalizer.sanitizeMerchantName(
            rawName = uri.getQueryParameter("pn"),
            decodePlusAsSpace = true
        )?.takeUnless { MerchantNormalizer.isGenericPlaceholderName(it) }

        val displayFallback = cleanedPn ?: normalizedVpa
        val mcc = uri.getQueryParameter("mc")?.takeIf { it.isNotBlank() && it != "0000" }
        val presetAmount = uri.getQueryParameter("am")?.trim()?.takeIf {
            val v = it.toDoubleOrNull()
            v != null && v > 0.0
        }

        val parsed = ParsedUpiQr(
            rawQrString = trimmed,
            vpa = rawPa!!.trim(), // Keep exact VPA for TPAP clipboard handoff
            canonicalMerchantId = canonicalId,
            rawPayeeName = cleanedPn,
            payeeName = displayFallback,
            mcc = mcc,
            category = MccMapper.resolveCategory(mcc, displayFallback),
            presetAmount = presetAmount,
            isAutoSaveEligible = MerchantNormalizer.isAutoSaveEligible(normalizedVpa, mode)
        )
        return QrParseResult.Valid(parsed)
    }

    /** Backwards-compatible convenience wrapper */
    fun parse(rawValue: String): ParsedUpiQr? =
        (parseResult(rawValue) as? QrParseResult.Valid)?.qr
}

object MccMapper {
    private val mccTable = mapOf(
        "5411" to "Groceries & Supermarket",
        "5451" to "Dairy & Essentials",
        "5462" to "Bakery & Sweets",
        "5812" to "Food & Dining",
        "5814" to "Fast Food & Cafe",
        "5912" to "Pharmacy & Healthcare",
        "5541" to "Fuel & Transport",
        "4121" to "Auto & Cab",
        "5942" to "Books & Stationery",
        "5651" to "Clothing & Apparel"
    )

    val ALL_CATEGORIES: List<String> = mccTable.values.toList() + "Uncategorized"

    fun resolveCategory(mcc: String?, payeeName: String): String {
        mcc?.let { code -> mccTable[code]?.let { return it } }

        // Fallback keyword heuristics for unverified P2PM QRs (where mc is null or 0000)
        val lower = payeeName.lowercase()
        return when {
            listOf("dairy", "kirana", "mart", "super", "veg", "fruit").any { it in lower } -> "Groceries & Supermarket"
            listOf("cafe", "hotel", "bakers", "sweet", "snack", "food", "tea").any { it in lower } -> "Food & Dining"
            listOf("medical", "chemist", "pharma", "clinic", "hospital").any { it in lower } -> "Pharmacy & Healthcare"
            listOf("petrol", "fuel", "motors", "auto").any { it in lower } -> "Fuel & Transport"
            else -> "Uncategorized"
        }
    }
}