package com.example.optiona

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PaymentHandoffUiState(
    val parsedQr: ParsedUpiQr? = null,
    val merchantName: String = "",
    val isKnownMerchant: Boolean = false,
    val hasUserEditedName: Boolean = false,
    val isResolvingMerchant: Boolean = false,
    val amountText: String = "",
    val selectedCategory: String = "Uncategorized",
    val hasUserPickedCategory: Boolean = false,
    val isSubmitting: Boolean = false,
    val nameError: String? = null,
    val submitError: String? = null
)

class PaymentHandoffViewModel(
    private val repository: MerchantRepository,
    private val savedStateHandle: SavedStateHandle
) : ViewModel() {

    private var resolveJob: Job? = null

    private val _uiState = MutableStateFlow(restoreInitialState())
    val uiState: StateFlow<PaymentHandoffUiState> = _uiState.asStateFlow()

    init {
        val restored = _uiState.value
        val resolveCompleted: Boolean = savedStateHandle[KEY_RESOLVE_COMPLETED] ?: true
        if (restored.parsedQr != null && !resolveCompleted) {
            resolveMerchantAsync(restored.parsedQr)
        }
    }

    private fun restoreInitialState(): PaymentHandoffUiState {
        val savedRawQr: String? = savedStateHandle[KEY_RAW_QR]
        val restoredQr = savedRawQr?.let { UpiQrParser.parse(it) }
        val resolveCompleted: Boolean = savedStateHandle[KEY_RESOLVE_COMPLETED] ?: true
        return PaymentHandoffUiState(
            parsedQr = restoredQr,
            merchantName = savedStateHandle[KEY_MERCHANT_NAME] ?: restoredQr?.rawPayeeName.orEmpty(),
            isKnownMerchant = savedStateHandle[KEY_IS_KNOWN] ?: false,
            hasUserEditedName = savedStateHandle[KEY_HAS_EDITED_NAME] ?: false,
            isResolvingMerchant = restoredQr != null && !resolveCompleted,
            amountText = savedStateHandle[KEY_AMOUNT] ?: restoredQr?.presetAmount.orEmpty(),
            selectedCategory = savedStateHandle[KEY_CATEGORY] ?: restoredQr?.category ?: "Uncategorized",
            hasUserPickedCategory = savedStateHandle[KEY_HAS_PICKED_CAT] ?: false
        )
    }

    fun onQrScanned(parsedQr: ParsedUpiQr) {
        // Avoid re-running lookup if this exact QR is already loaded (e.g. after rotation)
        if (_uiState.value.parsedQr?.rawQrString == parsedQr.rawQrString && !_uiState.value.isResolvingMerchant) {
            return
        }

        resolveJob?.cancel()
        persistToHandle(
            rawQr = parsedQr.rawQrString,
            merchantName = "",
            isKnown = false,
            hasEdited = false,
            resolveCompleted = false,
            amount = parsedQr.presetAmount.orEmpty(),
            category = parsedQr.category,
            hasPickedCategory = false
        )

        _uiState.value = PaymentHandoffUiState(
            parsedQr = parsedQr,
            merchantName = "",
            isKnownMerchant = false,
            hasUserEditedName = false,
            isResolvingMerchant = true,
            amountText = parsedQr.presetAmount.orEmpty(),
            selectedCategory = parsedQr.category,
            hasUserPickedCategory = false
        )

        resolveMerchantAsync(parsedQr)
    }

    private fun resolveMerchantAsync(parsedQr: ParsedUpiQr) {
        resolveJob?.cancel()
        resolveJob = viewModelScope.launch {
            val savedName = repository.resolveMerchantName(parsedQr.canonicalMerchantId)
            val isKnown = savedName != null
            val resolvedName = savedName ?: parsedQr.rawPayeeName.orEmpty()
            val current = _uiState.value
            val resolvedCategory = if (
                parsedQr.mcc == null &&
                !current.hasUserPickedCategory &&
                resolvedName.isNotBlank()
            ) {
                MccMapper.resolveCategory(null, resolvedName)
            } else {
                current.selectedCategory
            }

            persistToHandle(
                rawQr = parsedQr.rawQrString,
                merchantName = resolvedName,
                isKnown = isKnown,
                hasEdited = false,
                resolveCompleted = true,
                amount = current.amountText,
                category = resolvedCategory,
                hasPickedCategory = current.hasUserPickedCategory
            )

            _uiState.update {
                it.copy(
                    merchantName = resolvedName,
                    isKnownMerchant = isKnown,
                    hasUserEditedName = false,
                    selectedCategory = resolvedCategory,
                    isResolvingMerchant = false,
                    nameError = null
                )
            }
        }
    }

    fun onMerchantNameChanged(input: String) {
        val capped = input.take(80)
        val current = _uiState.value
        val edited = current.hasUserEditedName || capped != current.merchantName

        val updatedCategory = if (
            current.parsedQr?.mcc == null &&
            !current.hasUserPickedCategory &&
            capped.isNotBlank()
        ) {
            MccMapper.resolveCategory(null, capped)
        } else {
            current.selectedCategory
        }

        savedStateHandle[KEY_MERCHANT_NAME] = capped
        savedStateHandle[KEY_HAS_EDITED_NAME] = edited
        savedStateHandle[KEY_CATEGORY] = updatedCategory

        _uiState.update {
            it.copy(
                merchantName = capped,
                hasUserEditedName = edited,
                selectedCategory = updatedCategory,
                nameError = null,
                submitError = null
            )
        }
    }

    fun onAmountChanged(input: String) {
        val isPreset = !_uiState.value.parsedQr?.presetAmount.isNullOrBlank()
        if (isPreset) return
        if (input.isEmpty() || Regex("^\\d{0,6}(\\.\\d{0,2})?$").matches(input)) {
            savedStateHandle[KEY_AMOUNT] = input
            _uiState.update { it.copy(amountText = input, submitError = null) }
        }
    }

    fun onCategorySelected(category: String) {
        savedStateHandle[KEY_CATEGORY] = category
        savedStateHandle[KEY_HAS_PICKED_CAT] = true
        _uiState.update {
            it.copy(selectedCategory = category, hasUserPickedCategory = true)
        }
    }

    fun onCancel() {
        resolveJob?.cancel()
        clearSavedHandle()
        _uiState.value = PaymentHandoffUiState()
    }

    fun onProceedToPay(
        groupId: Long?,
        selectedMembers: List<MemberEntity>,
        customSharesPaise: Map<Long, Long>?,
        onReadyForHandoff: (parsedQr: ParsedUpiQr, amount: Double) -> Unit
    ) {
        val state = _uiState.value
        val qr = state.parsedQr ?: return
        if (state.isSubmitting) return // Prevent double-tap duplicate inserts

        val validAmount = state.amountText.toDoubleOrNull()
        if (validAmount == null || validAmount <= 0.0) return

        val sanitizedName = MerchantNormalizer.sanitizeMerchantName(state.merchantName)
        if (sanitizedName == null) {
            _uiState.update { it.copy(nameError = "Enter a valid merchant name") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, submitError = null) }
            try {
                repository.recordPendingPaymentAndMerchant(
                    parsedQr = qr,
                    rawEnteredMerchantName = sanitizedName,
                    isKnownMerchant = state.isKnownMerchant,
                    hasUserEditedName = state.hasUserEditedName,
                    amount = validAmount,
                    category = state.selectedCategory,
                    groupId = groupId,
                    selectedMembers = selectedMembers,
                    customSharesPaise = customSharesPaise
                )
                clearSavedHandle()
                _uiState.value = PaymentHandoffUiState()
                onReadyForHandoff(qr, validAmount)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSubmitting = false,
                        submitError = "Could not save transaction: ${e.localizedMessage ?: "Unknown error"}"
                    )
                }
            }
        }
    }

    private fun persistToHandle(
        rawQr: String,
        merchantName: String,
        isKnown: Boolean,
        hasEdited: Boolean,
        resolveCompleted: Boolean,
        amount: String,
        category: String,
        hasPickedCategory: Boolean
    ) {
        savedStateHandle[KEY_RAW_QR] = rawQr
        savedStateHandle[KEY_MERCHANT_NAME] = merchantName
        savedStateHandle[KEY_IS_KNOWN] = isKnown
        savedStateHandle[KEY_HAS_EDITED_NAME] = hasEdited
        savedStateHandle[KEY_RESOLVE_COMPLETED] = resolveCompleted
        savedStateHandle[KEY_AMOUNT] = amount
        savedStateHandle[KEY_CATEGORY] = category
        savedStateHandle[KEY_HAS_PICKED_CAT] = hasPickedCategory
    }

    private fun clearSavedHandle() {
        savedStateHandle.remove<String>(KEY_RAW_QR)
        savedStateHandle.remove<String>(KEY_MERCHANT_NAME)
        savedStateHandle.remove<Boolean>(KEY_IS_KNOWN)
        savedStateHandle.remove<Boolean>(KEY_HAS_EDITED_NAME)
        savedStateHandle.remove<Boolean>(KEY_RESOLVE_COMPLETED)
        savedStateHandle.remove<String>(KEY_AMOUNT)
        savedStateHandle.remove<String>(KEY_CATEGORY)
        savedStateHandle.remove<Boolean>(KEY_HAS_PICKED_CAT)
    }

    companion object {
        private const val KEY_RAW_QR = "handoff_raw_qr"
        private const val KEY_MERCHANT_NAME = "handoff_merchant_name"
        private const val KEY_IS_KNOWN = "handoff_is_known"
        private const val KEY_HAS_EDITED_NAME = "handoff_has_edited_name"
        private const val KEY_RESOLVE_COMPLETED = "handoff_resolve_completed"
        private const val KEY_AMOUNT = "handoff_amount"
        private const val KEY_CATEGORY = "handoff_category"
        private const val KEY_HAS_PICKED_CAT = "handoff_has_picked_category"

        fun factory(repository: MerchantRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
                    return PaymentHandoffViewModel(
                        repository = repository,
                        savedStateHandle = extras.createSavedStateHandle()
                    ) as T
                }
            }
    }
}
