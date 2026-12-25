package com.example.optiona

import android.util.LruCache
import androidx.room.withTransaction

class MerchantRepository(
    private val db: AppDatabase
) {
    private val merchantDao = db.merchantMappingDao()
    private val expenseDao = db.expenseDao()
    private val splitDao = db.splitDao()

    // Thread-safe L1 cache for O(1) hot lookups
    private val memoryCache = LruCache<String, String>(500)

    suspend fun resolveMerchantName(canonicalMerchantId: String): String? {
        if (canonicalMerchantId.isBlank()) return null
        memoryCache.get(canonicalMerchantId)?.let { return it }

        val fromDb = merchantDao.getMerchantName(canonicalMerchantId)
        if (fromDb != null) {
            memoryCache.put(canonicalMerchantId, fromDb)
        }
        return fromDb
    }

    /**
     * Atomically clears stale pending records, saves a new merchant mapping (or updates on explicit rename),
     * and logs the pending expense + split rows.
     *
     * Returns the sanitized final merchant name that was persisted.
     */
    suspend fun recordPendingPaymentAndMerchant(
        parsedQr: ParsedUpiQr,
        rawEnteredMerchantName: String,
        isKnownMerchant: Boolean,
        hasUserEditedName: Boolean,
        amount: Double,
        category: String,
        groupId: Long?,
        selectedMembers: List<MemberEntity>,
        customSharesPaise: Map<Long, Long>?
    ): String {
        val cleanName = MerchantNormalizer.sanitizeMerchantName(rawEnteredMerchantName)
            ?: throw IllegalArgumentException("Merchant name cannot be blank")

        val canonicalId = parsedQr.canonicalMerchantId
        var shouldCacheUpdatedName = false

        db.withTransaction {
            if (parsedQr.isAutoSaveEligible && canonicalId.isNotBlank()) {
                val mapping = MerchantMappingEntity(
                    merchantId = canonicalId,
                    merchantName = cleanName,
                    source = MerchantSource.USER,
                    updatedAt = System.currentTimeMillis()
                )

                if (!isKnownMerchant) {
                    // Strictly save only if merchant_id does not exist
                    val rowId = merchantDao.insertIfAbsent(mapping)
                    shouldCacheUpdatedName = rowId != -1L
                    if (shouldCacheUpdatedName && hasUserEditedName) {
                        expenseDao.updatePayeeNameForMerchant(canonicalId, cleanName)
                    }
                } else if (hasUserEditedName) {
                    // User deliberately fixed/renamed an existing merchant
                    merchantDao.upsert(mapping)
                    expenseDao.updatePayeeNameForMerchant(canonicalId, cleanName)
                    shouldCacheUpdatedName = true
                }
            }

            expenseDao.clearAllPending()
            splitDao.recordPendingExpenseWithSplits(
                expense = ExpenseEntity(
                    vpa = parsedQr.vpa,
                    merchantId = canonicalId,
                    payeeName = cleanName,
                    mcc = parsedQr.mcc,
                    category = category,
                    amount = amount,
                    status = ExpenseStatus.PENDING,
                    groupId = groupId
                ),
                selectedMembers = selectedMembers,
                customSharesPaise = customSharesPaise
            )
        }

        // Update L1 cache strictly after SQLite transaction commits
        if (shouldCacheUpdatedName) {
            memoryCache.put(canonicalId, cleanName)
        }
        return cleanName
    }

    suspend fun deleteMerchantMapping(canonicalMerchantId: String) {
        merchantDao.deleteById(canonicalMerchantId)
        memoryCache.remove(canonicalMerchantId)
    }

    suspend fun prefetchMerchants(canonicalIds: Collection<String>) {
        val missing = canonicalIds.filter { it.isNotBlank() && memoryCache.get(it) == null }.distinct()
        if (missing.isEmpty()) return
        merchantDao.getByIds(missing).forEach { entity ->
            memoryCache.put(entity.merchantId, entity.merchantName)
        }
    }
}
