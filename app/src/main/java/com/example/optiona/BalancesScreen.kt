package com.example.optiona

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
fun BalancesScreen(
    splitDao: SplitDao,
    onBackToScanner: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val balances by splitDao.observeMemberBalances().collectAsState(initial = emptyList())
    var expandedMemberId by remember { mutableStateOf<Long?>(null) }
    var showCreateGroupDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            @OptIn(ExperimentalMaterial3Api::class)
            TopAppBar(
                title = { Text("Who Owes You") },
                actions = {
                    TextButton(onClick = { showCreateGroupDialog = true }) {
                        Text("+ Group")
                    }
                    TextButton(onClick = onBackToScanner) {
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
                    val bills by if (isExpanded) {
                        splitDao.observeUnsettledBillsForMember(item.memberId)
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
                                    onClick = {
                                        scope.launch {
                                            splitDao.settleAllForMember(item.memberId)
                                        }
                                    }
                                ) {
                                    Text("Settle ${SplitCalculator.formatRupees(item.owedPaise)}")
                                }
                            }

                            // Expandable list of exact merchant payments covered for this person
                            AnimatedVisibility(visible = isExpanded && bills.isNotEmpty()) {
                                Column(
                                    modifier = Modifier.padding(top = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    HorizontalDivider()
                                    bills.forEach { bill ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = "${bill.payeeName} (${bill.category})",
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                            Text(
                                                text = SplitCalculator.formatRupees(bill.shareAmountPaise),
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.SemiBold
                                            )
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
                scope.launch {
                    splitDao.createGroupWithMembers(groupName, memberNames)
                    showCreateGroupDialog = false
                }
            }
        )
    }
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