package com.example.optiona

import android.content.Context
import androidx.core.content.edit

class UserPreferences(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("splititbro_prefs", Context.MODE_PRIVATE)

    fun getMyUpiVpa(): String? {
        val stored = prefs.getString(KEY_MY_UPI_VPA, null)
        return MerchantNormalizer.normalizeVpa(stored)
    }

    fun setMyUpiVpa(rawVpa: String): Boolean {
        val normalized = MerchantNormalizer.normalizeVpa(rawVpa) ?: return false
        prefs.edit { putString(KEY_MY_UPI_VPA, normalized) }
        return true
    }

    fun clearMyUpiVpa() {
        prefs.edit { remove(KEY_MY_UPI_VPA) }
    }

    companion object {
        private const val KEY_MY_UPI_VPA = "my_upi_vpa"
    }
}
