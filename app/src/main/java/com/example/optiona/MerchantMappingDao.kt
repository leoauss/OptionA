package com.example.optiona

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface MerchantMappingDao {

    @Query("SELECT merchant_name FROM merchant_mappings WHERE merchant_id = :merchantId LIMIT 1")
    suspend fun getMerchantName(merchantId: String): String?

    @Query("SELECT merchant_name FROM merchant_mappings WHERE merchant_id = :merchantId LIMIT 1")
    fun observeMerchantName(merchantId: String): Flow<String?>

    @Query("SELECT * FROM merchant_mappings WHERE merchant_id IN (:merchantIds)")
    suspend fun getByIds(merchantIds: List<String>): List<MerchantMappingEntity>

    /** Returns -1L if merchant_id already exists; otherwise returns new rowId. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(mapping: MerchantMappingEntity): Long

    /** Used only when the user explicitly edits/renames an already-known merchant. */
    @Upsert
    suspend fun upsert(mapping: MerchantMappingEntity)

    @Query("DELETE FROM merchant_mappings WHERE merchant_id = :merchantId")
    suspend fun deleteById(merchantId: String)
}
