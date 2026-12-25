package com.example.optiona

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

@Entity(tableName = "split_groups")
data class GroupEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "members",
    foreignKeys = [
        ForeignKey(
            entity = GroupEntity::class,
            parentColumns = ["id"],
            childColumns = ["groupId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("groupId")]
)
data class MemberEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val groupId: Long,
    val name: String,
    val isSelf: Boolean = false
)

@Entity(
    tableName = "expense_splits",
    foreignKeys = [
        ForeignKey(
            entity = ExpenseEntity::class,
            parentColumns = ["id"],
            childColumns = ["expenseId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = MemberEntity::class,
            parentColumns = ["id"],
            childColumns = ["memberId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("expenseId"), Index("memberId")]
)
data class ExpenseSplitEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val expenseId: Long,
    val memberId: Long,
    val shareAmountPaise: Long,
    val isSettled: Boolean
)

data class MemberBalanceSummary(
    val memberId: Long,
    val memberName: String,
    val groupName: String,
    val owedPaise: Long,
    val unsettledBillCount: Int
)

enum class StatementFilter {
    UNSETTLED_ONLY,
    ALL_TRANSACTIONS
}

data class FriendTransactionItem(
    val expenseId: Long,
    val resolvedMerchantName: String, // User-set name -> expense.payeeName -> vpa
    val category: String,
    val createdAtMillis: Long,
    val shareAmountPaise: Long,
    val totalBillPaise: Long,
    val isSettled: Boolean
)

data class FriendStatementSnapshot(
    val statementRefId: String,
    val generatedAtMillis: Long,
    val memberId: Long,
    val memberName: String,
    val groupName: String,
    val totalOwedPaise: Long,
    val transactions: List<FriendTransactionItem>,
    val filter: StatementFilter = StatementFilter.UNSETTLED_ONLY,
    val payeeVpaForSettlement: String? = null // Optional user's own UPI ID for QR
)

object SplitCalculator {
    private val inLocale = Locale.forLanguageTag("en-IN")

    private val shortDateFormatLocal = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat = SimpleDateFormat("dd MMM", inLocale)
    }

    private val statementDateFormatLocal = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat = SimpleDateFormat("dd MMM yyyy", inLocale)
    }

    fun calculateEqualShares(
        totalPaise: Long,
        selectedMembers: List<MemberEntity>
    ): Map<Long, Long> {
        if (totalPaise <= 0L || selectedMembers.isEmpty()) return emptyMap()

        val count = selectedMembers.size
        val baseShare = totalPaise / count
        var remainder = totalPaise % count

        val ordered = selectedMembers.sortedBy { it.isSelf }
        val result = LinkedHashMap<Long, Long>(count)

        for (member in ordered) {
            val extra = if (remainder > 0) {
                remainder--
                1L
            } else {
                0L
            }
            result[member.id] = baseShare + extra
        }
        return result
    }

    fun formatRupees(paise: Long): String {
        val sign = if (paise < 0L) "-" else ""
        val absPaise = abs(paise)
        val wholeRupees = absPaise / 100L
        val remPaise = absPaise % 100L
        val groupedWhole = formatIndianGrouping(wholeRupees)
        return if (remPaise == 0L) {
            "${sign}₹$groupedWhole"
        } else {
            "${sign}₹$groupedWhole.${remPaise.toString().padStart(2, '0')}"
        }
    }

    private fun formatIndianGrouping(value: Long): String {
        val digits = value.toString()
        if (digits.length <= 3) return digits
        val lastThree = digits.takeLast(3)
        val prefix = digits.dropLast(3)
        val groupedPrefix = prefix.reversed().chunked(2).joinToString(",").reversed()
        return "$groupedPrefix,$lastThree"
    }

    fun formatShortDate(epochMillis: Long): String {
        return requireNotNull(shortDateFormatLocal.get()).format(Date(epochMillis))
    }

    fun formatStatementDate(epochMillis: Long): String {
        return requireNotNull(statementDateFormatLocal.get()).format(Date(epochMillis))
    }
}