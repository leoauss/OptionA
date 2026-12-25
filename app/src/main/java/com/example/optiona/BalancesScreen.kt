package com.example.optiona

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.File

@Composable
fun BalancesScreen(
    viewModel: BalancesViewModel,
    snackbarHostState: SnackbarHostState,
    onBackToScanner: () -> Unit
) {
    val context = LocalContext.current
    val balances by viewModel.balances.collectAsState()
    val uiState by viewModel.uiState.collectAsState()

    var expandedMemberId by rememberSaveable { mutableStateOf<Long?>(null) }
    var showCreateGroupDialog by rememberSaveable { mutableStateOf(false) }
    var showMyUpiDialog by rememberSaveable { mutableStateOf(false) }
    var pendingSaveFilePath by rememberSaveable { mutableStateOf<String?>(null) }

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { destinationUri ->
        val path = pendingSaveFilePath
        pendingSaveFilePath = null
        if (destinationUri != null && path != null) {
            viewModel.copySavedPdfToUri(File(path), destinationUri)
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is BalancesUiEvent.SharePdf -> {
                    StatementShareManager.sharePdf(context, event.file, event.snapshot)
                }
                is BalancesUiEvent.PromptSavePdf -> {
                    pendingSaveFilePath = event.sourceFile.absolutePath
                    createDocumentLauncher.launch(event.suggestedFileName)
                }
                is BalancesUiEvent.ShowMessage -> {
                    snackbarHostState.showSnackbar(event.text)
                }
            }
        }
    }

    Scaffold(
        topBar = {
            @OptIn(ExperimentalMaterial3Api::class)
            TopAppBar(
                title = { Text("Who Owes You") },
                actions = {
                    TextButton(
                        onClick = { showMyUpiDialog = true },
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Text("My UPI")
                    }
                    TextButton(
                        onClick = { showCreateGroupDialog = true },
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Text("+ Group")
                    }
                    TextButton(
                        onClick = onBackToScanner,
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Text("Scan QR")
                    }
                }
            )
        }
    ) { padding ->
        if (balances.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("All settled up!", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = { showCreateGroupDialog = true }) {
                        Text("Create a Group & Add Members")
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(balances, key = { it.memberId }) { item ->
                    val isExpanded = expandedMemberId == item.memberId
                    val isExporting = uiState.exportingMemberId == item.memberId
                    val isAnyExporting = uiState.exportingMemberId != null
                    val bills by if (isExpanded) {
                        viewModel.observeTransactions(item.memberId)
                            .collectAsState(initial = emptyList())
                    } else {
                        remember { mutableStateOf(emptyList()) }
                    }

                    ElevatedCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                expandedMemberId = if (isExpanded) null else item.memberId
                            }
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.memberName,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "${item.groupName} • ${item.unsettledBillCount} unpaid bill(s)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                Button(
                                    onClick = { viewModel.settleMember(item.memberId) },
                                    enabled = !isExporting
                                ) {
                                    Text("Settle ${SplitCalculator.formatRupees(item.owedPaise)}")
                                }
                            }

                            // Expandable list of resolved merchant payments + PDF export bar
                            AnimatedVisibility(visible = isExpanded && bills.isNotEmpty()) {
                                Column(
                                    modifier = Modifier.padding(top = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    HorizontalDivider()
                                    bills.forEach { bill ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 4.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = bill.resolvedMerchantName,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "${SplitCalculator.formatShortDate(bill.createdAtMillis)} • of ${SplitCalculator.formatRupees(bill.totalBillPaise)}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Spacer(Modifier.width(12.dp))
                                            Text(
                                                text = SplitCalculator.formatRupees(bill.shareAmountPaise),
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }

                                    HorizontalDivider(modifier = Modifier.padding(top = 4.dp))

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 4.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        OutlinedButton(
                                            onClick = {
                                                viewModel.exportFriendStatement(
                                                    memberId = item.memberId,
                                                    target = PdfExportTarget.SHARE
                                                )
                                            },
                                            enabled = !isAnyExporting,
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            if (isExporting) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(16.dp),
                                                    strokeWidth = 2.dp
                                                )
                                                Spacer(Modifier.width(8.dp))
                                                Text("Exporting...")
                                            } else {
                                                Text("Share PDF")
                                            }
                                        }

                                        TextButton(
                                            onClick = {
                                                viewModel.exportFriendStatement(
                                                    memberId = item.memberId,
                                                    target = PdfExportTarget.SAVE_COPY
                                                )
                                            },
                                            enabled = !isAnyExporting
                                        ) {
                                            Text("Save Copy")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateGroupDialog) {
        CreateGroupDialog(
            onDismiss = { showCreateGroupDialog = false },
            onCreate = { groupName, memberNames ->
                viewModel.createGroup(groupName, memberNames) {
                    showCreateGroupDialog = false
                }
            }
        )
    }

    if (showMyUpiDialog) {
        MySettlementUpiDialog(
            currentVpa = uiState.mySettlementVpa,
            onDismiss = { showMyUpiDialog = false },
            onSave = { rawVpa ->
                viewModel.saveMyUpiVpa(rawVpa)
                showMyUpiDialog = false
            }
        )
    }
}

@Composable
private fun MySettlementUpiDialog(
    currentVpa: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var vpaInput by remember(currentVpa) { mutableStateOf(currentVpa) }
    val trimmed = vpaInput.trim()
    val isValidOrBlank = trimmed.isEmpty() || MerchantNormalizer.normalizeVpa(trimmed) != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("My Settlement UPI ID") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Optional: embeds a Scan-to-Settle QR code in exported PDFs.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = vpaInput,
                    onValueChange = { vpaInput = it },
                    label = { Text("Your UPI ID") },
                    placeholder = { Text("e.g. name@okaxis") },
                    singleLine = true,
                    isError = !isValidOrBlank,
                    supportingText = if (!isValidOrBlank) {
                        { Text("Enter a valid UPI ID or leave blank to clear") }
                    } else null,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = isValidOrBlank,
                onClick = { onSave(trimmed) }
            ) {
                Text(if (trimmed.isEmpty()) "Clear" else "Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun CreateGroupDialog(
    onDismiss: () -> Unit,
    onCreate: (groupName: String, memberNames: List<String>) -> Unit
) {
    var groupName by remember { mutableStateOf("") }
    var memberInput by remember { mutableStateOf("") }
    val members = remember { mutableStateListOf<String>() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create Group") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = groupName,
                    onValueChange = { groupName = it },
                    label = { Text("Group Name (e.g. Flat 302)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = memberInput,
                        onValueChange = { memberInput = it },
                        label = { Text("Member Name") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            val trimmed = memberInput.trim()
                            if (trimmed.isNotEmpty() && trimmed !in members) {
                                members.add(trimmed)
                                memberInput = ""
                            }
                        }
                    ) {
                        Text("Add")
                    }
                }
                Text(
                    text = "Included: You (Auto), ${members.joinToString(", ").ifEmpty { "add friends above" }}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                enabled = groupName.isNotBlank() && members.isNotEmpty(),
                onClick = { onCreate(groupName, members.toList()) }
            ) {
                Text("Save Group")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}