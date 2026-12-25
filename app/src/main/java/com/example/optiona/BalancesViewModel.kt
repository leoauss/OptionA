package com.example.optiona

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class PdfExportTarget { SHARE, SAVE_COPY }

sealed interface BalancesUiEvent {
    data class SharePdf(val file: File, val snapshot: FriendStatementSnapshot) : BalancesUiEvent
    data class PromptSavePdf(val sourceFile: File, val suggestedFileName: String) : BalancesUiEvent
    data class ShowMessage(val text: String) : BalancesUiEvent
}

data class BalancesUiState(
    val exportingMemberId: Long? = null,
    val mySettlementVpa: String = ""
)

class BalancesViewModel(
    private val appContext: Context,
    private val splitDao: SplitDao,
    private val userPreferences: UserPreferences
) : ViewModel() {

    val balances: StateFlow<List<MemberBalanceSummary>> = splitDao
        .observeMemberBalances()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _uiState = MutableStateFlow(
        BalancesUiState(mySettlementVpa = userPreferences.getMyUpiVpa().orEmpty())
    )
    val uiState: StateFlow<BalancesUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<BalancesUiEvent>(extraBufferCapacity = 1)
    val events: SharedFlow<BalancesUiEvent> = _events.asSharedFlow()

    fun observeTransactions(memberId: Long): Flow<List<FriendTransactionItem>> =
        splitDao.observeUnsettledTransactionsForMember(memberId)

    fun saveMyUpiVpa(rawVpa: String) {
        val trimmed = rawVpa.trim()
        if (trimmed.isEmpty()) {
            userPreferences.clearMyUpiVpa()
            _uiState.update { it.copy(mySettlementVpa = "") }
            _events.tryEmit(BalancesUiEvent.ShowMessage("Settlement UPI ID cleared"))
            return
        }
        val normalized = MerchantNormalizer.normalizeVpa(trimmed)
        if (normalized == null) {
            _events.tryEmit(BalancesUiEvent.ShowMessage("Enter a valid UPI ID (e.g. name@okaxis)"))
            return
        }
        userPreferences.setMyUpiVpa(normalized)
        _uiState.update { it.copy(mySettlementVpa = normalized) }
        _events.tryEmit(BalancesUiEvent.ShowMessage("Saved $normalized for PDF settlement QR"))
    }

    fun settleMember(memberId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            splitDao.settleAllForMember(memberId)
        }
    }

    fun createGroup(groupName: String, memberNames: List<String>, onDone: () -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            splitDao.createGroupWithMembers(groupName, memberNames)
            withContext(Dispatchers.Main) { onDone() }
        }
    }

    fun exportFriendStatement(memberId: Long, target: PdfExportTarget) {
        // Prevent duplicate concurrent renders on double-tap
        if (_uiState.value.exportingMemberId != null) return

        viewModelScope.launch {
            _uiState.update { it.copy(exportingMemberId = memberId) }
            try {
                val snapshot = withContext(Dispatchers.IO) {
                    buildSnapshot(memberId)
                }
                if (snapshot == null || snapshot.transactions.isEmpty()) {
                    _events.emit(BalancesUiEvent.ShowMessage("No unpaid bills left to export"))
                    return@launch
                }

                val pdfFile = withContext(Dispatchers.Default) {
                    StatementPdfGenerator.generateFile(appContext, snapshot)
                }

                when (target) {
                    PdfExportTarget.SHARE -> _events.emit(BalancesUiEvent.SharePdf(pdfFile, snapshot))
                    PdfExportTarget.SAVE_COPY -> _events.emit(
                        BalancesUiEvent.PromptSavePdf(pdfFile, pdfFile.name)
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.emit(
                    BalancesUiEvent.ShowMessage("Failed to generate PDF: ${e.localizedMessage ?: "Error"}")
                )
            } finally {
                _uiState.update { it.copy(exportingMemberId = null) }
            }
        }
    }

    fun copySavedPdfToUri(sourceFile: File, destinationUri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val ok = StatementShareManager.copyToDestinationUri(appContext, sourceFile, destinationUri)
            _events.emit(
                BalancesUiEvent.ShowMessage(
                    if (ok) "PDF saved successfully" else "Could not save PDF to selected folder"
                )
            )
        }
    }

    private suspend fun buildSnapshot(memberId: Long): FriendStatementSnapshot? {
        val summary = splitDao.getMemberSummarySnapshot(memberId) ?: return null
        val txs = splitDao.getTransactionsForMemberSnapshot(memberId, includeSettled = false)
        if (txs.isEmpty()) return null

        val now = System.currentTimeMillis()
        val refStamp = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(now))
        val refId = "SIB-$refStamp-${memberId.toString().padStart(2, '0')}"

        return FriendStatementSnapshot(
            statementRefId = refId,
            generatedAtMillis = now,
            memberId = summary.memberId,
            memberName = summary.memberName,
            groupName = summary.groupName,
            totalOwedPaise = txs.sumOf { it.shareAmountPaise },
            transactions = txs,
            filter = StatementFilter.UNSETTLED_ONLY,
            payeeVpaForSettlement = userPreferences.getMyUpiVpa()
        )
    }

    companion object {
        fun factory(
            context: Context,
            splitDao: SplitDao,
            userPreferences: UserPreferences
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return BalancesViewModel(
                    appContext = context.applicationContext,
                    splitDao = splitDao,
                    userPreferences = userPreferences
                ) as T
            }
        }
    }
}
