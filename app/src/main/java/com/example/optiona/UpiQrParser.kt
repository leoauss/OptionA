package com.example.optiona

import android.net.Uri

data class ParsedUpiQr(
    val rawQrString: String, // Must remain 100% unmodified for TPAP image share
    val vpa: String,         // pa: e.g. ganeshdairy@okaxis
    val payeeName: String,   // pn: e.g. GANESH DAIRY
    val mcc: String?,        // mc: 4-digit ISO 18245 code (e.g. "5451")
    val category: String,    // Resolved human-readable category
    val presetAmount: String?, // am: Present only on dynamic/fixed-amount QRs
    val isSigned: Boolean    // Whether the QR contains a cryptographic signature
)

object UpiQrParser {
    fun parse(rawValue: String): ParsedUpiQr? {
        val trimmed = rawValue.trim()
        if (!trimmed.startsWith("upi://pay", ignoreCase = true)) return null

        val uri = Uri.parse(trimmed)
        val vpa = uri.getQueryParameter("pa")?.takeIf { it.isNotBlank() } ?: return null
        val payeeName = uri.getQueryParameter("pn")?.takeIf { it.isNotBlank() } ?: vpa
        val mcc = uri.getQueryParameter("mc")?.takeIf { it.isNotBlank() && it != "0000" }
        val presetAmount = uri.getQueryParameter("am")
        val isSigned = !uri.getQueryParameter("sign").isNullOrBlank()

        return ParsedUpiQr(
            rawQrString = trimmed,
            vpa = vpa,
            payeeName = payeeName,
            mcc = mcc,
            category = MccMapper.resolveCategory(mcc, payeeName),
            presetAmount = presetAmount,
            isSigned = isSigned
        )
    }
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