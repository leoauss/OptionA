package com.example.optiona

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import android.util.Size as AndroidSize
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.optiona.ui.theme.OptionATheme
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.round

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            OptionATheme {
                UpiTrackerApp()
            }
        }
    }
}

@Composable
fun UpiTrackerApp() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val db = remember { AppDatabase.getInstance(context) }
    val expenseDao = remember { db.expenseDao() }
    val splitDao = remember { db.splitDao() }
    val merchantRepository = remember { MerchantRepository(db) }
    val userPreferences = remember { UserPreferences(context) }
    val handoffViewModel: PaymentHandoffViewModel = viewModel(
        factory = PaymentHandoffViewModel.factory(merchantRepository)
    )
    val balancesViewModel: BalancesViewModel = viewModel(
        factory = BalancesViewModel.factory(context, splitDao, userPreferences)
    )
    val handoffState by handoffViewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    val confirmedExpenses by expenseDao
        .observeConfirmedExpenses()
        .collectAsState(initial = emptyList())
    val memberBalances by balancesViewModel.balances.collectAsState()

    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Scan, 1 = Expenses, 2 = Splits
    var pendingExpense by remember { mutableStateOf<ExpenseEntity?>(null) }

    // ON_RESUME confirmation loop: triggers when returning from Google Pay
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                scope.launch {
                    pendingExpense = expenseDao.getLatestPending()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Complete full-screen window after scanning a QR code
    if (handoffState.parsedQr != null) {
        PaymentHandoffScreen(
            uiState = handoffState,
            splitDao = splitDao,
            onMerchantNameChange = handoffViewModel::onMerchantNameChanged,
            onAmountChange = handoffViewModel::onAmountChanged,
            onCategorySelect = handoffViewModel::onCategorySelected,
            onCancel = handoffViewModel::onCancel,
            onProceed = { groupId, selectedMembers, customSharesPaise ->
                handoffViewModel.onProceedToPay(
                    groupId = groupId,
                    selectedMembers = selectedMembers,
                    customSharesPaise = customSharesPaise,
                    onReadyForHandoff = { qr, validAmount ->
                        TpapHandoffManager.executeHandoff(
                            context = context,
                            parsedQr = qr,
                            amount = validAmount
                        )
                    }
                )
            }
        )
        return
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Text("QR", fontWeight = FontWeight.Bold) },
                    label = { Text("Scan & Pay") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Text("₹", fontWeight = FontWeight.Bold) },
                    label = { Text("Expenses (${confirmedExpenses.size})") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Text("÷", fontWeight = FontWeight.Bold) },
                    label = {
                        Text(
                            if (memberBalances.isNotEmpty()) "Splits (${memberBalances.size})"
                            else "Splits"
                        )
                    }
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (selectedTab) {
                0 -> QrScannerScreen(
                    isPaused = pendingExpense != null,
                    onValidUpiQrDetected = handoffViewModel::onQrScanned,
                    onUnsupportedQrDetected = { message ->
                        scope.launch {
                            if (snackbarHostState.currentSnackbarData == null) {
                                snackbarHostState.showSnackbar(message)
                            }
                        }
                    }
                )
                1 -> ExpensesHistoryScreen(expenses = confirmedExpenses)
                2 -> BalancesScreen(
                    viewModel = balancesViewModel,
                    snackbarHostState = snackbarHostState,
                    onBackToScanner = { selectedTab = 0 }
                )
            }

            pendingExpense?.let { pending ->
                PendingConfirmationBanner(
                    pending = pending,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(16.dp),
                    onConfirm = {
                        scope.launch {
                            expenseDao.markConfirmed(pending.id)
                            pendingExpense = null
                        }
                    },
                    onDismiss = {
                        scope.launch {
                            expenseDao.deleteById(pending.id)
                            pendingExpense = null
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun QrScannerScreen(
    isPaused: Boolean,
    onValidUpiQrDetected: (ParsedUpiQr) -> Unit,
    onUnsupportedQrDetected: (String) -> Unit
) {
    val context = LocalContext.current
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    if (!hasCameraPermission) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Camera access is needed to scan UPI QR codes.",
                style = MaterialTheme.typography.bodyLarge
            )
            Spacer(Modifier.height(16.dp))
            Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                Text("Grant Camera Permission")
            }
        }
        return
    }

    Box(modifier = Modifier.fillMaxSize()) {
        CameraPreviewView(
            isPaused = isPaused,
            onValidUpiQrDetected = onValidUpiQrDetected,
            onUnsupportedQrDetected = onUnsupportedQrDetected
        )

        Canvas(modifier = Modifier.fillMaxSize()) {
            val boxSize = size.minDimension * 0.65f
            val topLeft = Offset(
                x = (size.width - boxSize) / 2f,
                y = (size.height - boxSize) / 2f
            )
            drawRoundRect(
                color = Color.White.copy(alpha = 0.85f),
                topLeft = topLeft,
                size = Size(boxSize, boxSize),
                cornerRadius = CornerRadius(24f, 24f),
                style = Stroke(width = 6f)
            )
        }

        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 32.dp),
            shape = MaterialTheme.shapes.large,
            color = Color.Black.copy(alpha = 0.65f)
        ) {
            Text(
                text = if (isPaused) "Scanner paused" else "Point camera at any UPI QR code",
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            )
        }
    }
}

@Composable
private fun CameraPreviewView(
    isPaused: Boolean,
    onValidUpiQrDetected: (ParsedUpiQr) -> Unit,
    onUnsupportedQrDetected: (String) -> Unit
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestCallback by rememberUpdatedState(onValidUpiQrDetected)
    val latestUnsupportedCallback by rememberUpdatedState(onUnsupportedQrDetected)

    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }
    val analyzer = remember {
        QrBarcodeAnalyzer(
            onValidUpiQrDetected = { parsed -> latestCallback(parsed) },
            onUnsupportedQrDetected = { message -> latestUnsupportedCallback(message) }
        )
    }

    var imageAnalysisUseCase by remember { mutableStateOf<ImageAnalysis?>(null) }
    var cameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }

    LaunchedEffect(isPaused, imageAnalysisUseCase) {
        val analysis = imageAnalysisUseCase ?: return@LaunchedEffect
        if (isPaused) {
            analysis.clearAnalyzer()
        } else {
            analyzer.unlock()
            analysis.setAnalyzer(cameraExecutor, analyzer)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            imageAnalysisUseCase?.clearAnalyzer()
            cameraProvider?.unbindAll()
            cameraExecutor.shutdown()
            analyzer.close()
        }
    }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            val previewView = PreviewView(ctx).apply {
                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            }
            val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)

            cameraProviderFuture.addListener({
                if (cameraExecutor.isShutdown) return@addListener

                val provider = cameraProviderFuture.get()
                cameraProvider = provider

                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }

                val resolutionSelector = ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            AndroidSize(640, 480),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                        )
                    )
                    .build()

                val imageAnalysis = ImageAnalysis.Builder()
                    .setResolutionSelector(resolutionSelector)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                    .also {
                        if (!isPaused) {
                            it.setAnalyzer(cameraExecutor, analyzer)
                        }
                    }

                imageAnalysisUseCase = imageAnalysis

                try {
                    provider.unbindAll()
                    provider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        imageAnalysis
                    )
                } catch (e: Exception) {
                    Log.e("CameraPreviewView", "CameraX bind failed", e)
                }
            }, ContextCompat.getMainExecutor(ctx))

            previewView
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PaymentHandoffScreen(
    uiState: PaymentHandoffUiState,
    splitDao: SplitDao,
    onMerchantNameChange: (String) -> Unit,
    onAmountChange: (String) -> Unit,
    onCategorySelect: (String) -> Unit,
    onCancel: () -> Unit,
    onProceed: (
        groupId: Long?,
        selectedMembers: List<MemberEntity>,
        customSharesPaise: Map<Long, Long>?
    ) -> Unit
) {
    val parsedQr = uiState.parsedQr ?: return

    // Allow Android system back button/gesture to close the full-screen window cleanly
    BackHandler(enabled = !uiState.isSubmitting) { onCancel() }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isGpayInstalled = remember { TpapHandoffManager.isGooglePayInstalled(context) }

    val isPresetAmount = !parsedQr.presetAmount.isNullOrBlank()
    val isMerchantNameValid = MerchantNormalizer.sanitizeMerchantName(uiState.merchantName) != null

    // Group, Even/Uneven mode & custom shares state
    val groups by splitDao.observeGroups().collectAsState(initial = emptyList())
    var selectedGroup by remember { mutableStateOf<GroupEntity?>(null) }
    var newlyCreatedGroupId by remember { mutableStateOf<Long?>(null) }
    var showCreateGroupDialog by remember { mutableStateOf(false) }

    val groupMembers by remember(selectedGroup?.id) {
        selectedGroup?.let { splitDao.observeMembersForGroup(it.id) } ?: flowOf(emptyList())
    }.collectAsState(initial = emptyList())

    var selectedMemberIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var splitMode by remember { mutableStateOf(SplitMode.EVEN) }
    var customSharesPaise by remember { mutableStateOf(emptyMap<Long, Long>()) }
    var showUnevenSheet by remember { mutableStateOf(false) }

    LaunchedEffect(groups, newlyCreatedGroupId) {
        val targetId = newlyCreatedGroupId ?: return@LaunchedEffect
        groups.firstOrNull { it.id == targetId }?.let { created ->
            selectedGroup = created
            newlyCreatedGroupId = null
        }
    }

    LaunchedEffect(groupMembers) {
        selectedMemberIds = groupMembers.map { it.id }.toSet()
        splitMode = SplitMode.EVEN
        customSharesPaise = emptyMap<Long, Long>()
    }

    val parsedAmount = uiState.amountText.toDoubleOrNull()
    val isAmountValid = parsedAmount != null && parsedAmount > 0.0
    val amountPaise = if (parsedAmount != null && parsedAmount > 0.0) {
        round(parsedAmount * 100.0).toLong()
    } else {
        0L
    }
    val isOverStaticLimit = (parsedAmount ?: 0.0) > 2000.0

    val includedMembers = remember(selectedGroup, groupMembers, selectedMemberIds) {
        if (selectedGroup != null) groupMembers.filter { it.id in selectedMemberIds } else emptyList()
    }

    val isSplitValid = when {
        selectedGroup == null -> true
        includedMembers.isEmpty() -> false
        splitMode == SplitMode.EVEN -> true
        else -> {
            val assignedSum = includedMembers.sumOf { customSharesPaise[it.id] ?: 0L }
            amountPaise > 0L && assignedSum == amountPaise
        }
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = uiState.merchantName.ifBlank { "New Merchant" },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = buildString {
                                append(parsedQr.vpa)
                                if (parsedQr.mcc != null) append(" • MCC ${parsedQr.mcc}")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    TextButton(
                        onClick = onCancel,
                        enabled = !uiState.isSubmitting
                    ) {
                        Text("Close")
                    }
                }
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = onCancel,
                        enabled = !uiState.isSubmitting,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = {
                            val finalCustomShares = if (selectedGroup != null && splitMode == SplitMode.UNEVEN) {
                                includedMembers.associate { it.id to (customSharesPaise[it.id] ?: 0L) }
                            } else {
                                null
                            }
                            onProceed(
                                selectedGroup?.id,
                                includedMembers,
                                finalCustomShares
                            )
                        },
                        enabled = isAmountValid &&
                            isMerchantNameValid &&
                            isGpayInstalled &&
                            isSplitValid &&
                            !uiState.isResolvingMerchant &&
                            !uiState.isSubmitting,
                        modifier = Modifier.weight(1.6f)
                    ) {
                        Text(
                            text = when {
                                uiState.isSubmitting -> "Saving..."
                                isGpayInstalled -> "Pay via Google Pay"
                                else -> "Google Pay Not Installed"
                            }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedTextField(
                value = uiState.merchantName,
                onValueChange = onMerchantNameChange,
                label = { Text("Merchant Name") },
                placeholder = { Text("e.g. Sharma Kirana") },
                singleLine = true,
                enabled = !uiState.isResolvingMerchant && !uiState.isSubmitting,
                isError = uiState.nameError != null,
                supportingText = {
                    when {
                        uiState.nameError != null -> Text(uiState.nameError)
                        uiState.isResolvingMerchant -> Text("Looking up merchant...")
                        uiState.isKnownMerchant && uiState.hasUserEditedName ->
                            Text("Edited — will update saved name for ${parsedQr.vpa}")
                        uiState.isKnownMerchant ->
                            Text("Auto-filled from saved merchants (edit to rename)")
                        !parsedQr.isAutoSaveEligible ->
                            Text("Dynamic one-time QR — name won't be saved to directory")
                        else ->
                            Text("New merchant — name will be saved automatically")
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = uiState.amountText,
                onValueChange = onAmountChange,
                readOnly = isPresetAmount,
                label = { Text(if (isPresetAmount) "Amount (Fixed by QR)" else "Amount (₹)") },
                prefix = { Text("₹ ") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth()
            )

            Text(
                text = when {
                    !isAmountValid -> "Enter the amount you want to pay"
                    isOverStaticLimit -> "Over ₹2,000 NPCI gallery limit: UPI ID will be copied & Google Pay launched"
                    else -> "Amount will be copied & QR shared directly to Google Pay"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (isOverStaticLimit) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )

            // Group selector, Even/Uneven toggle & member checklist
            ScanSplitSection(
                amountPaise = amountPaise,
                groups = groups,
                selectedGroup = selectedGroup,
                groupMembers = groupMembers,
                selectedMemberIds = selectedMemberIds,
                splitMode = splitMode,
                customSharesPaise = customSharesPaise,
                onSelectGroup = { group ->
                    selectedGroup = group
                    if (group == null) {
                        splitMode = SplitMode.EVEN
                        customSharesPaise = emptyMap<Long, Long>()
                    }
                },
                onToggleMember = { memberId ->
                    selectedMemberIds = if (memberId in selectedMemberIds) {
                        selectedMemberIds - memberId
                    } else {
                        selectedMemberIds + memberId
                    }
                },
                onSelectAllMembers = {
                    selectedMemberIds = groupMembers.map { it.id }.toSet()
                },
                onSelectSplitMode = { mode ->
                    splitMode = mode
                },
                onOpenUnevenEditor = {
                    if (isAmountValid && includedMembers.isNotEmpty()) {
                        showUnevenSheet = true
                    }
                },
                onOpenCreateGroupDialog = { showCreateGroupDialog = true }
            )

            if (selectedGroup != null && includedMembers.isEmpty()) {
                Text(
                    text = "Select at least one person in ${selectedGroup?.name} or switch to Personal.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Column {
                Text(
                    text = "Category",
                    style = MaterialTheme.typography.labelLarge
                )
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(vertical = 8.dp)
                ) {
                    items(MccMapper.ALL_CATEGORIES) { category ->
                        FilterChip(
                            selected = uiState.selectedCategory == category,
                            onClick = { onCategorySelect(category) },
                            label = { Text(category) }
                        )
                    }
                }
            }

            if (!isGpayInstalled) {
                Text(
                    text = "Google Pay is not installed on this device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            }

            uiState.submitError?.let { errorMsg ->
                Text(
                    text = errorMsg,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Spacer(Modifier.height(16.dp))
        }
    }

    // Bottom sheet modal for editing individual uneven amounts
    if (showUnevenSheet && isAmountValid && includedMembers.isNotEmpty()) {
        UnevenSplitBottomSheet(
            totalAmountPaise = amountPaise,
            selectedMembers = includedMembers,
            initialSharesPaise = customSharesPaise,
            onDismiss = { showUnevenSheet = false },
            onApply = { updatedShares ->
                customSharesPaise = updatedShares
                splitMode = SplitMode.UNEVEN
                showUnevenSheet = false
            }
        )
    }

    if (showCreateGroupDialog) {
        CreateGroupDialog(
            onDismiss = { showCreateGroupDialog = false },
            onCreate = { groupName, memberNames ->
                scope.launch {
                    val createdId = splitDao.createGroupWithMembers(groupName, memberNames)
                    newlyCreatedGroupId = createdId
                    showCreateGroupDialog = false
                }
            }
        )
    }
}

@Composable
private fun PendingConfirmationBanner(
    pending: ExpenseEntity,
    modifier: Modifier = Modifier,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    ElevatedCard(
        modifier = modifier.fillMaxWidth(),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 6.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Confirm UPI Payment",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Did your ${formatInr(pending.amount)} payment to ${pending.payeeName} via Google Pay succeed?",
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onConfirm) {
                    Text("Yes, Log It")
                }
                OutlinedButton(onClick = onDismiss) {
                    Text("No / Failed")
                }
            }
        }
    }
}

@Composable
private fun ExpensesHistoryScreen(expenses: List<ExpenseEntity>) {
    val totalSpend = remember(expenses) { expenses.sumOf { it.amount } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer
            )
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(
                    text = "Total Logged Spend",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = formatInr(totalSpend),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Text(
                    text = "${expenses.size} confirmed transaction${if (expenses.size == 1) "" else "s"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        if (expenses.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No confirmed expenses yet. Scan a UPI QR to log one.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(expenses, key = { it.id }) { expense ->
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = expense.payeeName,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = buildString {
                                        append(expense.category)
                                        if (expense.groupId != null) append(" • Split")
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = formatTimestamp(expense.createdAt),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = formatInr(expense.amount),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

private val cachedInrFormatter: NumberFormat =
    NumberFormat.getNumberInstance(Locale.forLanguageTag("en-IN"))

private val cachedTimestampFormatter: SimpleDateFormat =
    SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault())

private fun formatInr(amount: Double): String {
    cachedInrFormatter.maximumFractionDigits = 2
    cachedInrFormatter.minimumFractionDigits = if (amount % 1.0 == 0.0) 0 else 2
    return "₹${cachedInrFormatter.format(amount)}"
}

private fun formatTimestamp(epochMillis: Long): String {
    return cachedTimestampFormatter.format(Date(epochMillis))
}