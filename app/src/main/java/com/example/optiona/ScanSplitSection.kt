package com.example.optiona

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.round

enum class SplitMode {
    EVEN,
    UNEVEN
}

@Composable
fun ScanSplitSection(
    amountPaise: Long,
    groups: List<GroupEntity>,
    selectedGroup: GroupEntity?,
    groupMembers: List<MemberEntity>,
    selectedMemberIds: Set<Long>,
    splitMode: SplitMode,
    customSharesPaise: Map<Long, Long>,
    onSelectGroup: (GroupEntity?) -> Unit,
    onToggleMember: (Long) -> Unit,
    onSelectAllMembers: () -> Unit,
    onSelectSplitMode: (SplitMode) -> Unit,
    onOpenUnevenEditor: () -> Unit,
    onOpenCreateGroupDialog: () -> Unit
) {
    var isExpanded by remember(selectedGroup?.id) { mutableStateOf(selectedGroup != null) }

    val activeMembers = remember(groupMembers, selectedMemberIds) {
        groupMembers.filter { it.id in selectedMemberIds }
    }
    val effectiveShares = remember(amountPaise, activeMembers, splitMode, customSharesPaise) {
        if (splitMode == SplitMode.UNEVEN) {
            activeMembers.associate { it.id to (customSharesPaise[it.id] ?: 0L) }
        } else {
            SplitCalculator.calculateEqualShares(amountPaise, activeMembers)
        }
    }

    val assignedTotalPaise = remember(effectiveShares) { effectiveShares.values.sum() }
    val isUnevenBalanced = splitMode == SplitMode.EVEN || (amountPaise > 0L && assignedTotalPaise == amountPaise)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Split with Group",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            if (selectedGroup != null) {
                TextButton(
                    onClick = { isExpanded = !isExpanded },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                ) {
                    Text(
                        if (isExpanded) "Hide members (${activeMembers.size}/${groupMembers.size})"
                        else "Select people (${activeMembers.size}/${groupMembers.size})"
                    )
                }
            }
        }

        // Horizontal Group Selector Chips
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                FilterChip(
                    selected = selectedGroup == null,
                    onClick = {
                        onSelectGroup(null)
                        isExpanded = false
                    },
                    label = { Text("Personal (No Split)") }
                )
            }
            items(groups, key = { it.id }) { group ->
                FilterChip(
                    selected = selectedGroup?.id == group.id,
                    onClick = {
                        if (selectedGroup?.id == group.id) {
                            isExpanded = !isExpanded
                        } else {
                            onSelectGroup(group)
                            isExpanded = true
                        }
                    },
                    label = { Text(group.name) }
                )
            }
            item {
                AssistChip(
                    onClick = onOpenCreateGroupDialog,
                    label = { Text("+ New Group") }
                )
            }
        }

        // Expandable Member Checklist + Even/Uneven Mode Selector
        AnimatedVisibility(visible = selectedGroup != null && isExpanded) {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Even vs. Uneven Toggle Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = splitMode == SplitMode.EVEN,
                            onClick = { onSelectSplitMode(SplitMode.EVEN) },
                            label = { Text("Even Split") },
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = splitMode == SplitMode.UNEVEN,
                            onClick = {
                                onSelectSplitMode(SplitMode.UNEVEN)
                                onOpenUnevenEditor()
                            },
                            label = { Text("Uneven Split") },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Status banner when Uneven Split is active
                    if (splitMode == SplitMode.UNEVEN) {
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = if (isUnevenBalanced) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.errorContainer
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenUnevenEditor() }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val diffPaise = amountPaise - assignedTotalPaise
                                Text(
                                    text = when {
                                        amountPaise <= 0L -> "Enter total bill amount first"
                                        diffPaise == 0L -> "Custom split matches ${SplitCalculator.formatRupees(amountPaise)}"
                                        diffPaise > 0L -> "${SplitCalculator.formatRupees(diffPaise)} left to assign"
                                        else -> "Exceeds total by ${SplitCalculator.formatRupees(-diffPaise)}"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    color = if (isUnevenBalanced) {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "Edit",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isUnevenBalanced) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.error
                                    }
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Who is included in this bill?",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TextButton(
                            onClick = onSelectAllMembers,
                            contentPadding = PaddingValues(4.dp)
                        ) {
                            Text("Select All", style = MaterialTheme.typography.labelSmall)
                        }
                    }

                    groupMembers.forEach { member ->
                        val isChecked = member.id in selectedMemberIds
                        val memberShare = effectiveShares[member.id] ?: 0L

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onToggleMember(member.id) }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = isChecked,
                                    onCheckedChange = { onToggleMember(member.id) }
                                )
                                Text(
                                    text = if (member.isSelf) "You (Payer)" else member.name,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                            Text(
                                text = if (isChecked && amountPaise > 0L) {
                                    SplitCalculator.formatRupees(memberShare)
                                } else {
                                    "₹0"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isChecked) FontWeight.Bold else FontWeight.Normal,
                                color = if (isChecked) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UnevenSplitBottomSheet(
    totalAmountPaise: Long,
    selectedMembers: List<MemberEntity>,
    initialSharesPaise: Map<Long, Long>,
    onDismiss: () -> Unit,
    onApply: (Map<Long, Long>) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    // Pre-fill with existing custom shares if valid, otherwise start from equal shares
    val seedShares = remember(totalAmountPaise, selectedMembers, initialSharesPaise) {
        val existingSum = selectedMembers.sumOf { initialSharesPaise[it.id] ?: 0L }
        if (existingSum > 0L && initialSharesPaise.keys.containsAll(selectedMembers.map { it.id })) {
            initialSharesPaise
        } else {
            SplitCalculator.calculateEqualShares(totalAmountPaise, selectedMembers)
        }
    }

    val amountInputs = remember(selectedMembers) {
        mutableStateMapOf<Long, String>().apply {
            selectedMembers.forEach { member ->
                val paise = seedShares[member.id] ?: 0L
                put(member.id, formatPaiseForInput(paise))
            }
        }
    }

    val parsedPaiseMap: Map<Long, Long> = selectedMembers.associate { member ->
        val raw = amountInputs[member.id].orEmpty().toDoubleOrNull() ?: 0.0
        member.id to round(raw * 100.0).toLong()
    }

    val assignedPaise = parsedPaiseMap.values.sum()
    val remainingPaise = totalAmountPaise - assignedPaise
    val isBalanced = totalAmountPaise > 0L && remainingPaise == 0L

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Uneven Split",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                TextButton(
                    onClick = {
                        val equal = SplitCalculator.calculateEqualShares(totalAmountPaise, selectedMembers)
                        selectedMembers.forEach { member ->
                            amountInputs[member.id] = formatPaiseForInput(equal[member.id] ?: 0L)
                        }
                    }
                ) {
                    Text("Reset Even")
                }
            }

            // Live Total vs. Remaining Summary Card
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (isBalanced) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    }
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Bill Total: ${SplitCalculator.formatRupees(totalAmountPaise)}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Assigned: ${SplitCalculator.formatRupees(assignedPaise)}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Text(
                        text = when {
                            remainingPaise == 0L -> "✓ Balanced"
                            remainingPaise > 0L -> "${SplitCalculator.formatRupees(remainingPaise)} left"
                            else -> "Over by ${SplitCalculator.formatRupees(-remainingPaise)}"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = when {
                            remainingPaise == 0L -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.error
                        }
                    )
                }
            }

            // Per-Member Editable Amount Rows
            selectedMembers.forEach { member ->
                val currentVal = amountInputs[member.id].orEmpty()
                val currentMemberPaise = parsedPaiseMap[member.id] ?: 0L

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = if (member.isSelf) "You (Payer)" else member.name,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )

                    if (remainingPaise > 0L) {
                        TextButton(
                            onClick = {
                                val updatedPaise = currentMemberPaise + remainingPaise
                                amountInputs[member.id] = formatPaiseForInput(updatedPaise)
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text("+Fill", style = MaterialTheme.typography.labelMedium)
                        }
                    }

                    OutlinedTextField(
                        value = currentVal,
                        onValueChange = { input ->
                            if (input.isEmpty() || Regex("^\\d{0,6}(\\.\\d{0,2})?$").matches(input)) {
                                amountInputs[member.id] = input
                            }
                        },
                        prefix = { Text("₹") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.width(125.dp)
                    )
                }
            }

            Spacer(Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Cancel")
                }
                Button(
                    onClick = { onApply(parsedPaiseMap) },
                    enabled = isBalanced,
                    modifier = Modifier.weight(1.5f)
                ) {
                    Text("Apply Split")
                }
            }

            Spacer(Modifier.height(20.dp))
        }
    }
}

private fun formatPaiseForInput(paise: Long): String {
    if (paise <= 0L) return ""
    return if (paise % 100L == 0L) {
        (paise / 100L).toString()
    } else {
        String.format(Locale.US, "%.2f", paise / 100.0)
    }
}