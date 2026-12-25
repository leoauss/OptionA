package com.example.optiona

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

object ExpenseStatus {
    const val PENDING = "PENDING"
}

@Entity(
    tableName = "expenses",
    indices = [Index(value = ["merchantId"])]
)
data class ExpenseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vpa: String,
    val merchantId: String = "",
    val payeeName: String,
    val mcc: String?,
    val category: String,
    val amount: Double,
    val status: String, // "PENDING" or "CONFIRMED"
    val createdAt: Long = System.currentTimeMillis(),
    val groupId: Long? = null // Optional link to GroupEntity
)

@Dao
interface ExpenseDao {
    @Query("SELECT * FROM expenses WHERE status = 'PENDING' ORDER BY createdAt DESC LIMIT 1")
    suspend fun getLatestPending(): ExpenseEntity?

    @Query("UPDATE expenses SET status = 'CONFIRMED' WHERE id = :id")
    suspend fun markConfirmed(id: Long)

    @Query("DELETE FROM expenses WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM expenses WHERE status = 'PENDING'")
    suspend fun clearAllPending()

    @Query("SELECT * FROM expenses WHERE status = 'CONFIRMED' ORDER BY createdAt DESC")
    fun observeConfirmedExpenses(): Flow<List<ExpenseEntity>>

    @Query("UPDATE expenses SET payeeName = :newName WHERE merchantId = :merchantId")
    suspend fun updatePayeeNameForMerchant(merchantId: String, newName: String)
}

@Database(
    entities = [
        ExpenseEntity::class,
        GroupEntity::class,
        MemberEntity::class,
        ExpenseSplitEntity::class,
        MerchantMappingEntity::class
    ],
    version = 4,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun expenseDao(): ExpenseDao
    abstract fun splitDao(): SplitDao
    abstract fun merchantMappingDao(): MerchantMappingDao

    companion object {
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `merchant_mappings` (
                        `merchant_id` TEXT NOT NULL,
                        `merchant_name` TEXT NOT NULL,
                        `source` TEXT NOT NULL,
                        `updated_at` INTEGER NOT NULL,
                        PRIMARY KEY(`merchant_id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `index_merchant_mappings_merchant_name`
                    ON `merchant_mappings` (`merchant_name`)
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    ALTER TABLE `expenses` ADD COLUMN `merchantId` TEXT NOT NULL DEFAULT ''
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `index_expenses_merchantId`
                    ON `expenses` (`merchantId`)
                    """.trimIndent()
                )
                // Backfill existing v3 rows with normalized VPA as merchantId
                db.execSQL(
                    """
                    UPDATE `expenses`
                    SET `merchantId` = LOWER(TRIM(`vpa`))
                    WHERE `merchantId` = ''
                    """.trimIndent()
                )
            }
        }

        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "upi_expenses.db"
                )
                    .addMigrations(MIGRATION_3_4)
                    .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}