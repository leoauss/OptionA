package com.example.optiona

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow
import kotlin.math.round

@Dao
interface SplitDao {

    @Insert
    suspend fun insertGroup(group: GroupEntity): Long

    @Insert
    suspend fun insertMember(member: MemberEntity): Long

    @Insert
    suspend fun insertMembers(members: List<MemberEntity>)

    @Insert
    suspend fun insertExpense(expense: ExpenseEntity): Long

    @Insert
    suspend fun insertSplits(splits: List<ExpenseSplitEntity>)

    @Transaction
    suspend fun createGroupWithMembers(groupName: String, friendNames: List<String>): Long {
        val groupId = insertGroup(GroupEntity(name = groupName.trim()))
        val members = buildList {
            add(MemberEntity(groupId = groupId, name = "You", isSelf = true))
            friendNames
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .forEach { add(MemberEntity(groupId = groupId, name = it, isSelf = false)) }
        }
        insertMembers(members)
        return groupId
    }

    suspend fun addMemberToGroup(groupId: Long, memberName: String) {
        val trimmed = memberName.trim()
        if (trimmed.isNotEmpty()) {
            insertMember(MemberEntity(groupId = groupId, name = trimmed, isSelf = false))
        }
    }

    @Transaction
    suspend fun recordPendingExpenseWithSplits(
        expense: ExpenseEntity,
        selectedMembers: List<MemberEntity>,
        customSharesPaise: Map<Long, Long>? = null
    ): Long {
        val expenseId = insertExpense(expense)
        if (selectedMembers.isNotEmpty()) {
            val totalPaise = round(expense.amount * 100.0).toLong()
            val shares = customSharesPaise ?: SplitCalculator.calculateEqualShares(
                totalPaise = totalPaise,
                selectedMembers = selectedMembers
            )
            val splitEntities = selectedMembers.map { member ->
                ExpenseSplitEntity(
                    expenseId = expenseId,
                    memberId = member.id,
                    shareAmountPaise = shares[member.id] ?: 0L,
                    isSettled = member.isSelf
                )
            }
            insertSplits(splitEntities)
        }
        return expenseId
    }

    @Query("SELECT * FROM split_groups ORDER BY createdAt DESC")
    fun observeGroups(): Flow<List<GroupEntity>>

    @Query("SELECT * FROM members WHERE groupId = :groupId ORDER BY isSelf DESC, name ASC")
    fun observeMembersForGroup(groupId: Long): Flow<List<MemberEntity>>

    @Query("SELECT * FROM members ORDER BY isSelf DESC, name ASC")
    fun observeAllMembers(): Flow<List<MemberEntity>>

    @Query("SELECT * FROM expenses WHERE status = 'PENDING' ORDER BY createdAt DESC LIMIT 1")
    suspend fun getLatestPendingExpense(): ExpenseEntity?

    @Query("UPDATE expenses SET status = 'CONFIRMED' WHERE id = :expenseId")
    suspend fun markExpenseConfirmed(expenseId: Long)

    @Query("DELETE FROM expenses WHERE id = :expenseId")
    suspend fun deleteExpenseById(expenseId: Long)

    @Query(
        """
        SELECT 
            m.id AS memberId,
            m.name AS memberName,
            g.name AS groupName,
            SUM(s.shareAmountPaise) AS owedPaise,
            COUNT(s.id) AS unsettledBillCount
        FROM members m
        INNER JOIN split_groups g ON m.groupId = g.id
        INNER JOIN expense_splits s ON s.memberId = m.id
        INNER JOIN expenses e ON s.expenseId = e.id
        WHERE m.isSelf = 0 
          AND s.isSettled = 0 
          AND e.status = 'CONFIRMED'
        GROUP BY m.id, m.name, g.name
        HAVING owedPaise > 0
        ORDER BY owedPaise DESC
        """
    )
    fun observeMemberBalances(): Flow<List<MemberBalanceSummary>>

    @Query(
        """
        SELECT 
            s.id AS splitId,
            e.payeeName AS payeeName,
            e.category AS category,
            s.shareAmountPaise AS shareAmountPaise,
            e.createdAt AS createdAt
        FROM expense_splits s
        INNER JOIN expenses e ON s.expenseId = e.id
        WHERE s.memberId = :memberId 
          AND s.isSettled = 0 
          AND e.status = 'CONFIRMED'
        ORDER BY e.createdAt DESC
        """
    )
    fun observeUnsettledBillsForMember(memberId: Long): Flow<List<MemberBillDetail>>

    @Query(
        """
        UPDATE expense_splits 
        SET isSettled = 1 
        WHERE memberId = :memberId 
          AND isSettled = 0
          AND expenseId IN (SELECT id FROM expenses WHERE status = 'CONFIRMED')
        """
    )
    suspend fun settleAllForMember(memberId: Long)
}