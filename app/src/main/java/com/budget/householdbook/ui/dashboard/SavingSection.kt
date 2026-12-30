package com.budget.householdbook.ui.dashboard

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.budget.householdbook.core.common.CurrencyAndDateFormatter
import com.budget.householdbook.core.designsystem.IosFilledButton
import com.budget.householdbook.core.designsystem.IosHairlineDivider
import com.budget.householdbook.core.designsystem.IosInsetGroupedCard
import com.budget.householdbook.core.designsystem.IosPillChip
import com.budget.householdbook.core.designsystem.IosSectionHeader
import com.budget.householdbook.core.designsystem.IosSegmentedControl
import com.budget.householdbook.core.designsystem.IosTintedButton
import com.budget.householdbook.domain.model.SavingEntry
import com.budget.householdbook.domain.model.SavingMove
import com.budget.householdbook.domain.model.SavingSummary
import com.budget.householdbook.ui.ledger.TransactionDatePickerDialog
import com.budget.householdbook.ui.theme.ExpenseCoral
import com.budget.householdbook.ui.theme.IncomeBlue
import com.budget.householdbook.ui.theme.IosSystemGray
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** 저축 입력 창에서 저장할 값 ([id]가 0이면 새 기록, [itemId]가 null이면 '그 외') */
data class SavingEdit(
    val id: Long,
    val move: SavingMove,
    val itemId: Long?,
    val amount: Long,
    val title: String,
    val occurredAt: Long
)

private const val ENTRIES_PAGE = 10
private const val OTHER_ITEM = "그 외"
private val EntryDateFormatter = DateTimeFormatter.ofPattern("yyyy년 M월 d일", Locale.KOREA)

/** 저축: 지금까지 모은 돈, 모으기·꺼내기, 항목별로 쌓인 금액, 전체 기록 */
@Composable
internal fun SavingContent(
    saving: SavingSummary,
    /** '이번 달' 또는 '10월에' */
    monthLabel: String,
    onEditItems: () -> Unit,
    onSave: (SavingEdit) -> Unit,
    onDelete: (Long) -> Unit
) {
    var addingDeposit by remember { mutableStateOf<Boolean?>(null) }
    var editing by remember { mutableStateOf<SavingEntry?>(null) }
    var deleting by remember { mutableStateOf<SavingEntry?>(null) }
    var visibleCount by rememberSaveable { mutableIntStateOf(ENTRIES_PAGE) }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        IosInsetGroupedCard(contentPadding = PaddingValues(18.dp)) {
            Text(text = "지금까지 모은 돈", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = IosSystemGray)
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = CurrencyAndDateFormatter.formatWon(saving.totalBalance),
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
                color = if (saving.totalBalance < 0L) ExpenseCoral else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(text = "쓴 돈으로 세지 않고, 함께 쓰는 사람도 볼 수 있어요.", fontSize = 12.sp, color = IosSystemGray)
            if (saving.withdrawnInPeriod > 0L) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(text = "$monthLabel 꺼낸 돈", fontSize = 13.sp, color = IosSystemGray)
                    Text(
                        text = CurrencyAndDateFormatter.formatSignedWon(saving.withdrawnInPeriod, isIncome = false),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = ExpenseCoral,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IosFilledButton(text = "모으기", onClick = { addingDeposit = true }, modifier = Modifier.weight(1f))
                IosTintedButton(text = "꺼내기", onClick = { addingDeposit = false }, modifier = Modifier.weight(1f))
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            IosSectionHeader(title = "저축 항목", actionLabel = "항목 편집", onActionClick = onEditItems)
            if (saving.items.isEmpty() && saving.otherBalance == 0L) {
                IosInsetGroupedCard(contentPadding = PaddingValues(18.dp)) {
                    Text(text = "적금, 청약처럼 모으는 항목을 정해 주세요.", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "항목마다 모은 돈이 달이 바뀌어도 쌓여요. 이미 모아둔 돈은 '모으기 > 따로 넣기'로 적고 " +
                            "날짜를 지난달로 바꾸면 이번 달 모은 돈에 더해지지 않아요.",
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = IosSystemGray
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    IosFilledButton(text = "저축 항목 정하기", onClick = onEditItems, modifier = Modifier.fillMaxWidth())
                }
            } else {
                IosInsetGroupedCard(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
                    saving.items.forEachIndexed { index, item ->
                        if (index > 0) IosHairlineDivider()
                        SharedItemAmountRow(
                            title = "${item.category.emoji} ${item.category.name}",
                            caption = depositCaption(monthLabel, item.depositedInPeriod),
                            amount = item.balance
                        )
                    }
                    if (saving.otherBalance != 0L) {
                        if (saving.items.isNotEmpty()) IosHairlineDivider()
                        SharedItemAmountRow(OTHER_ITEM, "지운 항목이나 항목을 고르지 않은 기록", saving.otherBalance)
                    }
                }
            }
        }

        if (saving.entries.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                IosSectionHeader(title = "넣고 꺼낸 기록")
                IosInsetGroupedCard(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
                    saving.entries.take(visibleCount).forEachIndexed { index, entry ->
                        if (index > 0) IosHairlineDivider()
                        SavingEntryRow(
                            entry = entry,
                            itemName = saving.nameOf(entry.itemId),
                            onEdit = { editing = entry },
                            onDelete = { deleting = entry }
                        )
                    }
                    val remaining = saving.entries.size - visibleCount
                    if (remaining > 0) {
                        TextButton(onClick = { visibleCount += ENTRIES_PAGE }, modifier = Modifier.fillMaxWidth()) {
                            Text("${remaining}건 더 보기", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }

    addingDeposit?.let { isDeposit ->
        SavingEntryDialog(
            isDeposit = isDeposit,
            existing = null,
            saving = saving,
            onSave = {
                onSave(it)
                addingDeposit = null
            },
            onDismiss = { addingDeposit = null }
        )
    }
    editing?.let { entry ->
        SavingEntryDialog(
            isDeposit = entry.move.isDeposit,
            existing = entry,
            saving = saving,
            onSave = {
                onSave(it)
                editing = null
            },
            onDismiss = { editing = null }
        )
    }
    deleting?.let { entry ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("저축 기록 삭제") },
            text = {
                Text(
                    text = buildString {
                        append("'${entry.title}' ${CurrencyAndDateFormatter.formatWon(entry.amount)} 기록을 삭제할까요?\n")
                        append("지금까지 모은 돈이 ${CurrencyAndDateFormatter.formatWon(saving.totalBalance - entry.signedAmount)}이 됩니다.")
                        if (entry.move.isLinkedToLiving) append(" 생활비의 남은 예산도 함께 바뀝니다.")
                        append(" 함께 쓰는 사람에게서도 지워져요.")
                    },
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDelete(entry.id)
                        deleting = null
                    }
                ) { Text("삭제", maxLines = 1, softWrap = false) }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text("닫기", maxLines = 1, softWrap = false) }
            }
        )
    }
}

private fun depositCaption(monthLabel: String, amount: Long): String =
    if (amount > 0L) {
        "$monthLabel ${CurrencyAndDateFormatter.formatSignedWon(amount, isIncome = true)}"
    } else {
        "$monthLabel 넣은 돈 없음"
    }

private fun SavingSummary.nameOf(itemId: Long?): String =
    items.firstOrNull { it.category.id == itemId }?.category?.name ?: OTHER_ITEM

@Composable
private fun SavingEntryRow(entry: SavingEntry, itemName: String, onEdit: () -> Unit, onDelete: () -> Unit) {
    val date = Instant.ofEpochMilli(entry.occurredAt).atZone(ZoneId.systemDefault()).toLocalDate()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = "저축 기록 수정", onClick = onEdit)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(
                text = entry.title,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = listOf(
                    date.format(EntryDateFormatter),
                    itemName,
                    if (entry.isFromQueue && entry.move == SavingMove.FROM_OUTSIDE) "대기내역에서" else entry.move.label,
                    entry.authorName
                ).filter { it.isNotBlank() }.joinToString(" · "),
                fontSize = 12.sp,
                color = IosSystemGray
            )
        }
        Text(
            text = CurrencyAndDateFormatter.formatSignedWon(entry.amount, isIncome = entry.move.isDeposit),
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = if (entry.move.isDeposit) IncomeBlue else ExpenseCoral,
            maxLines = 1,
            softWrap = false
        )
        IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
            Icon(
                imageVector = Icons.Default.DeleteOutline,
                contentDescription = "저축 기록 삭제",
                tint = IosSystemGray,
                modifier = Modifier.size(17.dp)
            )
        }
    }
}

/** 모으기·꺼내기 입력 (새 기록과 수정 공용) */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SavingEntryDialog(
    isDeposit: Boolean,
    existing: SavingEntry?,
    saving: SavingSummary,
    onSave: (SavingEdit) -> Unit,
    onDismiss: () -> Unit,
    zoneId: ZoneId = ZoneId.systemDefault()
) {
    // 고치기 전 기록을 뺀 금액
    fun balanceOf(itemId: Long?): Long =
        saving.balanceOf(itemId) - if (existing != null && existing.itemId == itemId) existing.signedAmount else 0L

    val showsOther = saving.items.isEmpty() || saving.otherBalance != 0L || (existing != null && existing.itemId == null)
    val choices: List<Long?> = saving.items.map { it.category.id } + if (showsOther) listOf(null) else emptyList()

    var amountText by remember { mutableStateOf(existing?.amount?.toString().orEmpty()) }
    var itemId by remember {
        mutableStateOf(
            when {
                existing != null -> existing.itemId
                isDeposit -> choices.first()
                // 꺼낼 때는 모은 돈이 있는 항목부터
                else -> choices.firstOrNull { saving.balanceOf(it) > 0L } ?: choices.first()
            }
        )
    }
    var linked by remember { mutableStateOf(existing?.move?.isLinkedToLiving ?: false) }
    var title by remember { mutableStateOf(existing?.title.orEmpty()) }
    var occurredAt by remember { mutableLongStateOf(existing?.occurredAt ?: System.currentTimeMillis()) }
    var showDatePicker by remember { mutableStateOf(false) }

    val amount = amountText.toLongOrNull() ?: 0L
    val available = balanceOf(itemId)
    val isTooMuch = !isDeposit && amount > available
    val date: LocalDate = Instant.ofEpochMilli(occurredAt).atZone(zoneId).toLocalDate()

    if (showDatePicker) {
        TransactionDatePickerDialog(
            initialDate = date,
            onPick = { picked ->
                val time = Instant.ofEpochMilli(occurredAt).atZone(zoneId).toLocalTime()
                occurredAt = picked.atTime(time).atZone(zoneId).toInstant().toEpochMilli()
                showDatePicker = false
            },
            onDismiss = { showDatePicker = false }
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when {
                    existing != null -> "저축 기록 수정"
                    isDeposit -> "저축하기"
                    else -> "저축 꺼내기"
                }
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it.filter { ch -> ch.isDigit() }.trimStart('0').take(10) },
                    label = { Text("금액 (원)") },
                    singleLine = true,
                    isError = isTooMuch,
                    supportingText = {
                        when {
                            isTooMuch -> Text("모은 돈 ${CurrencyAndDateFormatter.formatWon(available)}보다 많이 꺼낼 수 없어요")
                            amount > 0L -> Text(CurrencyAndDateFormatter.formatWon(amount), fontWeight = FontWeight.SemiBold)
                            !isDeposit -> Text("모은 돈 ${CurrencyAndDateFormatter.formatWon(available)}")
                        }
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth()
                )
                if (choices.size > 1) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        choices.forEach { id ->
                            IosPillChip(label = saving.nameOf(id), selected = id == itemId, onClick = { itemId = id })
                        }
                    }
                }
                Text(
                    text = if (isDeposit) "어디에서 넣나요?" else "어디로 보내나요?",
                    fontSize = 13.sp,
                    color = IosSystemGray
                )
                IosSegmentedControl(
                    items = listOf(false, true),
                    selectedItem = linked,
                    onItemSelected = { linked = it },
                    labelProvider = { SavingMove.of(isDeposit, it).label }
                )
                Text(
                    text = when {
                        isDeposit && linked -> "생활비의 남은 예산이 그만큼 줄어요. 지출로는 세지 않아요."
                        isDeposit -> "모은 돈만 늘고, 생활비 예산은 그대로예요."
                        linked -> "생활비의 남은 예산이 그만큼 늘어요."
                        else -> "모은 돈만 줄고, 생활비 예산은 그대로예요."
                    },
                    fontSize = 12.sp,
                    color = IosSystemGray
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(40) },
                    label = { Text("메모 (선택)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = date.format(EntryDateFormatter),
                    onValueChange = {},
                    readOnly = true,
                    enabled = false,
                    label = { Text("날짜") },
                    trailingIcon = { Icon(Icons.Default.CalendarMonth, contentDescription = null) },
                    colors = OutlinedTextFieldDefaults.colors(
                        disabledTextColor = MaterialTheme.colorScheme.onSurface,
                        disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        disabledBorderColor = MaterialTheme.colorScheme.outline,
                        disabledTrailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showDatePicker = true }
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        SavingEdit(
                            id = existing?.id ?: 0L,
                            move = SavingMove.of(isDeposit, linked),
                            itemId = itemId,
                            amount = amount,
                            title = title.trim(),
                            occurredAt = occurredAt
                        )
                    )
                },
                enabled = amount > 0L && !isTooMuch
            ) { Text("저장", maxLines = 1, softWrap = false) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소", maxLines = 1, softWrap = false) }
        }
    )
}
