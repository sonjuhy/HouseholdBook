package com.budget.householdbook.ui.pocket

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.budget.householdbook.core.designsystem.IosSectionHeader
import com.budget.householdbook.core.designsystem.IosSegmentedControl
import com.budget.householdbook.core.designsystem.IosTintedButton
import com.budget.householdbook.data.local.entity.PocketEntryEntity
import com.budget.householdbook.domain.model.PocketDirection
import com.budget.householdbook.domain.model.pocketBalance
import com.budget.householdbook.domain.model.signedAmount
import com.budget.householdbook.ui.ledger.TransactionDatePickerDialog
import com.budget.householdbook.ui.theme.ExpenseCoral
import com.budget.householdbook.ui.theme.IncomeBlue
import com.budget.householdbook.ui.theme.IosSystemGray
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** 넣기·꺼내기 창에서 저장할 값 (id가 0이면 새 기록) */
data class PocketEdit(
    val id: Long,
    val direction: PocketDirection,
    val amount: Long,
    val linkedToPersonal: Boolean,
    val title: String,
    val occurredAt: Long
)

/**
 * 비상금 종류마다 다른 문구
 * - PERSONAL: 내 비상금 ↔ 내 용돈 (이 휴대폰에만)
 * - SHARED: 공용 비상금 ↔ 생활비 (함께 쓰는 사람도 봄)
 */
enum class PocketWording(
    val depositTitle: String,
    val withdrawTitle: String,
    val linkedDeposit: String,
    val plainDeposit: String,
    val linkedWithdraw: String,
    val ledgerName: String
) {
    PERSONAL("비상금 넣기", "비상금 꺼내기", "내 용돈에서", "장부와 상관없이", "내 용돈으로", "내 용돈"),
    SHARED("공용 비상금에 넣기", "공용 비상금 꺼내 쓰기", "생활비에서", "따로 넣기", "생활비로 옮김", "생활비")
}

private val EntryDateFormatter = DateTimeFormatter.ofPattern("yyyy년 M월 d일", Locale.KOREA)

/** 홈 상단에서 '비상금'을 골랐을 때: 잔액 + 넣기·꺼내기 + 전체 기록 */
@Composable
fun PocketScreen(
    entries: List<PocketEntryEntity>,
    onSave: (PocketEdit) -> Unit,
    onDelete: (Long) -> Unit
) {
    val balance = remember(entries) { entries.pocketBalance() }
    var adding by remember { mutableStateOf<PocketDirection?>(null) }
    var editing by remember { mutableStateOf<PocketEntryEntity?>(null) }
    var deleting by remember { mutableStateOf<PocketEntryEntity?>(null) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item { Spacer(modifier = Modifier.height(2.dp)) }

        item {
            IosInsetGroupedCard(contentPadding = PaddingValues(18.dp)) {
                Text(
                    text = "내 비상금 잔액",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = IosSystemGray
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = CurrencyAndDateFormatter.formatWon(balance),
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (balance < 0L) ExpenseCoral else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "달이 바뀌어도 이어지고, 이 휴대폰에서만 보여요.",
                    fontSize = 12.sp,
                    color = IosSystemGray
                )
                Spacer(modifier = Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IosFilledButton(
                        text = "넣기",
                        onClick = { adding = PocketDirection.DEPOSIT },
                        modifier = Modifier.weight(1f)
                    )
                    IosTintedButton(
                        text = "꺼내기",
                        onClick = { adding = PocketDirection.WITHDRAW },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                IosSectionHeader(title = "넣고 꺼낸 기록")
                IosInsetGroupedCard(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
                    if (entries.isEmpty()) {
                        Text(
                            text = "아직 기록이 없어요. 지금 가진 비상금을 '넣기'로 먼저 적어 보세요.",
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            color = IosSystemGray,
                            modifier = Modifier.padding(vertical = 14.dp)
                        )
                    }
                    entries.forEachIndexed { index, entry ->
                        if (index > 0) IosHairlineDivider()
                        PocketEntryRow(
                            entry = entry,
                            onEdit = { editing = entry },
                            onDelete = { deleting = entry }
                        )
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(104.dp)) }
    }

    adding?.let { direction ->
        PocketEntryDialog(
            direction = direction,
            existing = null,
            availableToWithdraw = balance,
            onSave = {
                onSave(it)
                adding = null
            },
            onDismiss = { adding = null }
        )
    }

    editing?.let { entry ->
        PocketEntryDialog(
            direction = entry.direction,
            existing = entry,
            // 고치기 전 기록을 뺀 잔액까지 꺼낼 수 있음
            availableToWithdraw = balance - entry.signedAmount,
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
            title = { Text("비상금 기록 삭제") },
            text = {
                Text(
                    text = buildString {
                        append("'${entry.displayTitle()}' ${CurrencyAndDateFormatter.formatWon(entry.amount)} 기록을 삭제할까요?\n")
                        append("비상금 잔액이 ${CurrencyAndDateFormatter.formatWon(balance - entry.signedAmount)}이 됩니다.")
                        if (entry.linkedToPersonal) append(" 내 용돈의 남은 예산도 함께 바뀝니다.")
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

/** 이름을 적지 않은 기록은 어떤 돈인지 알 수 있게 */
private fun PocketEntryEntity.displayTitle(): String = title.ifBlank {
    when {
        direction == PocketDirection.DEPOSIT -> "비상금 넣기"
        linkedToPersonal -> "용돈으로 보내기"
        else -> "비상금 쓰기"
    }
}

private fun PocketEntryEntity.routeLabel(wording: PocketWording): String = when {
    originQueueId != null -> "대기내역에서"
    direction == PocketDirection.DEPOSIT -> if (linkedToPersonal) wording.linkedDeposit else wording.plainDeposit
    else -> if (linkedToPersonal) wording.linkedWithdraw else "바로 씀"
}

@Composable
internal fun PocketEntryRow(
    entry: PocketEntryEntity,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    wording: PocketWording = PocketWording.PERSONAL,
    /** 함께 쓰는 비상금에서 누가 적었는지 */
    authorName: String = ""
) {
    val date = Instant.ofEpochMilli(entry.occurredAt).atZone(ZoneId.systemDefault()).toLocalDate()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = "비상금 기록 수정", onClick = onEdit)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp)
        ) {
            Text(
                text = entry.displayTitle(),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = listOf(date.format(EntryDateFormatter), entry.routeLabel(wording), authorName, entry.memo)
                    .filter { it.isNotBlank() }
                    .joinToString(" · "),
                fontSize = 12.sp,
                color = IosSystemGray
            )
        }
        Text(
            text = CurrencyAndDateFormatter.formatSignedWon(entry.amount, isIncome = entry.direction == PocketDirection.DEPOSIT),
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = if (entry.direction == PocketDirection.DEPOSIT) IncomeBlue else ExpenseCoral,
            maxLines = 1,
            softWrap = false
        )
        IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
            Icon(
                imageVector = Icons.Default.DeleteOutline,
                contentDescription = "비상금 기록 삭제",
                tint = IosSystemGray,
                modifier = Modifier.size(17.dp)
            )
        }
    }
}

/** 넣기·꺼내기 입력 (새 기록과 수정 공용) */
@Composable
fun PocketEntryDialog(
    direction: PocketDirection,
    existing: PocketEntryEntity?,
    availableToWithdraw: Long,
    onSave: (PocketEdit) -> Unit,
    onDismiss: () -> Unit,
    zoneId: ZoneId = ZoneId.systemDefault(),
    wording: PocketWording = PocketWording.PERSONAL
) {
    val isDeposit = direction == PocketDirection.DEPOSIT
    var amountText by remember { mutableStateOf(existing?.amount?.toString().orEmpty()) }
    // 넣기는 용돈에서, 꺼내기는 바로 쓰는 경우를 먼저 고름
    var linked by remember { mutableStateOf(existing?.linkedToPersonal ?: isDeposit) }
    var title by remember { mutableStateOf(existing?.title.orEmpty()) }
    var occurredAt by remember { mutableLongStateOf(existing?.occurredAt ?: System.currentTimeMillis()) }
    var showDatePicker by remember { mutableStateOf(false) }

    val amount = amountText.toLongOrNull() ?: 0L
    val isTooMuch = !isDeposit && amount > availableToWithdraw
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
                    existing != null -> "비상금 기록 수정"
                    isDeposit -> wording.depositTitle
                    else -> wording.withdrawTitle
                }
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it.filter { ch -> ch.isDigit() }.trimStart('0').take(10) },
                    label = { Text("금액 (원)") },
                    singleLine = true,
                    isError = isTooMuch,
                    supportingText = {
                        when {
                            isTooMuch -> Text("잔액 ${CurrencyAndDateFormatter.formatWon(availableToWithdraw)}보다 많이 꺼낼 수 없어요")
                            amount > 0L -> Text(CurrencyAndDateFormatter.formatWon(amount), fontWeight = FontWeight.SemiBold)
                        }
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = if (isDeposit) "어디에서 넣나요?" else "어디에 쓰나요?",
                    fontSize = 13.sp,
                    color = IosSystemGray
                )
                IosSegmentedControl(
                    items = if (isDeposit) listOf(true, false) else listOf(false, true),
                    selectedItem = linked,
                    onItemSelected = { linked = it },
                    labelProvider = { toPersonal ->
                        when {
                            isDeposit -> if (toPersonal) wording.linkedDeposit else wording.plainDeposit
                            else -> if (toPersonal) wording.linkedWithdraw else "바로 씀"
                        }
                    }
                )
                Text(
                    text = when {
                        isDeposit && linked -> "${wording.ledgerName}의 남은 예산이 그만큼 줄어요."
                        isDeposit -> "비상금만 늘고, 예산은 그대로예요."
                        linked -> "${wording.ledgerName}의 남은 예산이 그만큼 늘어요."
                        wording == PocketWording.SHARED -> "비상금으로 쓴 돈에 더해지고, 생활비 예산은 그대로예요."
                        else -> "비상금만 줄고, 예산은 그대로예요."
                    },
                    fontSize = 12.sp,
                    color = IosSystemGray
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(40) },
                    label = { Text(if (isDeposit) "메모 (선택)" else "어디에 썼는지 (선택)") },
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
                        PocketEdit(
                            id = existing?.id ?: 0L,
                            direction = direction,
                            amount = amount,
                            linkedToPersonal = linked,
                            title = title.trim(),
                            occurredAt = occurredAt
                        )
                    )
                },
                enabled = amount > 0L && !isTooMuch
            ) {
                Text("저장", maxLines = 1, softWrap = false)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소", maxLines = 1, softWrap = false) }
        }
    )
}
