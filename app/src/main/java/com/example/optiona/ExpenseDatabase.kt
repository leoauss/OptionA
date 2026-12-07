package com.example.optiona

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

object ExpenseStatus {
    const val PENDING = "PENDING"
    const val CONFIRMED = "CONFIRMED"
}

@Entity(tableName = "expenses")
data class ExpenseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vpa: String,
    val payeeName: String,
    val mcc: String?,
    val category: String,
    val amount: Double,
    val tpapUsed: String,
    val status: String, // "PENDING" or "CONFIRMED"
    val createdAt: Long = System.currentTimeMillis(),
    val groupId: Long? = null // Optional link to GroupEntity
)

@Dao
interface ExpenseDao {
    @Insert
    suspend fun insert(expense: ExpenseEntity): Long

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
}

@Database(
    entities = [
        ExpenseEntity::class,
        GroupEntity::class,
        MemberEntity::class,
        ExpenseSplitEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun expenseDao(): ExpenseDao
    abstract fun splitDao(): SplitDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "upi_expenses.db"
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}