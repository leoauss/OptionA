package com.example.optiona

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.Locale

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

data class MemberBillDetail(
    val splitId: Long,
    val payeeName: String,
    val category: String,
    val shareAmountPaise: Long,
    val createdAt: Long
)

object SplitCalculator {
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
        val rupees = paise / 100.0
        return if (paise % 100L == 0L) {
            "₹${paise / 100}"
        } else {
            String.format(Locale.US, "₹%.2f", rupees)
        }
    }
}