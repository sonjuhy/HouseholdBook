package com.budget.householdbook.ui.dashboard

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.budget.householdbook.core.designsystem.IosFilledButton
import com.budget.householdbook.core.designsystem.IosHairlineDivider
import com.budget.householdbook.core.designsystem.IosInsetGroupedCard
import com.budget.householdbook.core.designsystem.IosPillChip
import com.budget.householdbook.data.local.entity.CategoryEntity
import com.budget.householdbook.domain.usecase.SharedItemKind
import com.budget.householdbook.ui.theme.ExpenseCoral
import com.budget.householdbook.ui.theme.IosSystemGray

/** 항목 하나 (고정비·저축 공용) */
internal data class SharedItem(val category: CategoryEntity, val paymentNames: List<String>)

private data class ItemsWording(val nameExample: String, val paymentExample: String, val note: String, val deleteNote: String, val emojis: List<String>)

private fun wordingOf(kind: SharedItemKind) = when (kind) {
    SharedItemKind.FIXED -> ItemsWording(
        nameExample = "월세",
        paymentExample = "SKT, KT",
        note = "대기내역에서 고정비로 저장하거나, 장부에서 직접 입력할 때 분류를 고정비로 고르면 여기에 더해져요.",
        deleteNote = "이미 저장한 내역은 지워지지 않고, 고정비 합계에 '그 외'로 남아요.",
        emojis = listOf("🏠", "💡", "📱", "🛡️", "🌐", "🔥", "🚗", "📺", "🎓", "📌")
    )
    SharedItemKind.SAVING -> ItemsWording(
        nameExample = "적금",
        paymentExample = "적금, 청약",
        note = "홈에서 '모으기'로 적거나, 대기내역에서 저축으로 저장하면 여기에 쌓여요.",
        deleteNote = "이미 모은 돈은 지워지지 않고, 저축에 '그 외'로 남아요.",
        emojis = listOf("🏦", "🏠", "✈️", "🚗", "👶", "🎓", "🎁", "📈", "💍", "🐷")
    )
}

/** 고정비·저축 항목 추가·수정·삭제 */
@Composable
internal fun SharedItemsScreen(
    kind: SharedItemKind,
    items: List<SharedItem>,
    onBack: () -> Unit,
    onSaveItem: (itemId: Long?, name: String, emoji: String, paymentNames: List<String>) -> Unit,
    onDeleteItem: (itemId: Long) -> Unit
) {
    val wording = remember(kind) { wordingOf(kind) }
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<SharedItem?>(null) }
    var deleting by remember { mutableStateOf<SharedItem?>(null) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Default.ChevronLeft,
                        contentDescription = "뒤로",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                Text(text = "${kind.label} 항목", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (items.isNotEmpty()) {
            item {
                IosInsetGroupedCard(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
                    items.forEachIndexed { index, item ->
                        if (index > 0) IosHairlineDivider()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { editing = item }
                                .padding(vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(
                                    text = "${item.category.emoji} ${item.category.name}",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (item.paymentNames.isEmpty()) "결제 이름 없음" else "결제 이름: ${item.paymentNames.joinToString(", ")}",
                                    fontSize = 12.sp,
                                    color = IosSystemGray,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(text = "수정", fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
        item {
            IosFilledButton(text = "+ 항목 추가", onClick = { adding = true }, modifier = Modifier.fillMaxWidth())
        }
        item {
            Text(
                text = "${wording.note} " +
                    "항목은 함께 쓰는 사람에게도 보이고, 결제 이름은 이 휴대폰에만 저장돼요.",
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = IosSystemGray,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
        item { Spacer(modifier = Modifier.height(104.dp)) }
    }

    if (adding) {
        SharedItemDialog(
            kind = kind,
            wording = wording,
            existing = null,
            otherNames = items.map { it.category.name },
            onSave = { name, emoji, names ->
                onSaveItem(null, name, emoji, names)
                adding = false
            },
            onDelete = null,
            onDismiss = { adding = false }
        )
    }
    editing?.let { item ->
        SharedItemDialog(
            kind = kind,
            wording = wording,
            existing = item,
            otherNames = items.filter { it.category.id != item.category.id }.map { it.category.name },
            onSave = { name, emoji, names ->
                onSaveItem(item.category.id, name, emoji, names)
                editing = null
            },
            onDelete = {
                deleting = item
                editing = null
            },
            onDismiss = { editing = null }
        )
    }
    deleting?.let { item ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("${kind.label} 항목 삭제") },
            text = {
                Text(
                    text = "'${item.category.name}' 항목을 삭제할까요?\n${wording.deleteNote}",
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteItem(item.category.id)
                    deleting = null
                }) { Text("삭제", color = ExpenseCoral) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("취소") } }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SharedItemDialog(
    kind: SharedItemKind,
    wording: ItemsWording,
    existing: SharedItem?,
    otherNames: List<String>,
    onSave: (name: String, emoji: String, paymentNames: List<String>) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(existing?.category?.name.orEmpty()) }
    var emoji by remember { mutableStateOf(existing?.category?.emoji ?: wording.emojis.first()) }
    var paymentNames by remember { mutableStateOf(existing?.paymentNames.orEmpty().joinToString(", ")) }
    val isDuplicate = otherNames.any { it.equals(name.trim(), ignoreCase = true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "${kind.label} 항목 추가" else "${kind.label} 항목 수정") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("항목 이름 (예: ${wording.nameExample})") },
                    singleLine = true,
                    isError = isDuplicate,
                    supportingText = if (isDuplicate) ({ Text("이미 있는 항목이에요") }) else null,
                    modifier = Modifier.fillMaxWidth()
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    (listOf(emoji) + wording.emojis).distinct().sortedBy { wording.emojis.indexOf(it) }.forEach {
                        IosPillChip(label = it, selected = it == emoji, onClick = { emoji = it })
                    }
                }
                OutlinedTextField(
                    value = paymentNames,
                    onValueChange = { paymentNames = it },
                    label = { Text("결제 이름 (선택)") },
                    placeholder = { Text("예: ${wording.paymentExample}") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "이 이름이 들어간 결제가 오면 대기내역에서 이 항목으로 미리 골라 둬요. 두 글자 이상, 여러 개면 쉼표로 나눠 주세요.",
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = IosSystemGray
                )
                if (onDelete != null) {
                    TextButton(onClick = onDelete) { Text("이 항목 삭제", color = ExpenseCoral) }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name.trim(), emoji, paymentNames.split(',').map { it.trim() }.filter { it.isNotEmpty() }) },
                enabled = name.isNotBlank() && !isDuplicate
            ) { Text("저장", maxLines = 1, softWrap = false) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소", maxLines = 1, softWrap = false) }
        }
    )
}
