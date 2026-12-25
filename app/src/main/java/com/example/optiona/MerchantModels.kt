package com.example.optiona

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

object MerchantSource {
    const val USER = "USER"
    const val SYSTEM = "SYSTEM"
}

@Entity(
    tableName = "merchant_mappings",
    indices = [
        Index(value = ["merchant_name"])
    ]
)
data class MerchantMappingEntity(
    @PrimaryKey
    @ColumnInfo(name = "merchant_id")
    val merchantId: String,

    @ColumnInfo(name = "merchant_name")
    val merchantName: String,

    @ColumnInfo(name = "source")
    val source: String = MerchantSource.USER,

    @ColumnInfo(name = "updated_at")
    val updatedAt: Long = System.currentTimeMillis()
)
