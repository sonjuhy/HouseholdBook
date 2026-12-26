package com.budget.householdbook.ui.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.budget.householdbook.core.common.CurrencyAndDateFormatter
import com.budget.householdbook.core.designsystem.IosFilledButton
import com.budget.householdbook.core.designsystem.IosHairlineDivider
import com.budget.householdbook.core.designsystem.IosInsetGroupedCard
import com.budget.householdbook.core.designsystem.IosSectionHeader
import com.budget.householdbook.core.designsystem.IosTintedButton
import com.budget.householdbook.domain.model.PocketDirection
import com.budget.householdbook.domain.model.SharedPocketEntry
import com.budget.householdbook.domain.model.SharedPocketSummary
import com.budget.householdbook.domain.model.signedAmount
import com.budget.householdbook.ui.pocket.PocketEdit
import com.budget.householdbook.ui.pocket.PocketEntryDialog
import com.budget.householdbook.ui.pocket.PocketEntryRow
import com.budget.householdbook.ui.pocket.PocketWording
import com.budget.householdbook.ui.theme.ExpenseCoral
import com.budget.householdbook.ui.theme.IncomeBlue
import com.budget.householdbook.ui.theme.IosSystemGray

private const val ENTRIES_PAGE = 10

/** 공용 비상금: 잔액, 이번 달 넣고 쓴 돈, 넣기·꺼내 쓰기, 전체 기록 */
@Composable
internal fun SharedPocketContent(
    pocket: SharedPocketSummary,
    monthLabel: String,
    onSave: (PocketEdit) -> Unit,
    onDelete: (Long) -> Unit
) {
    var adding by remember { mutableStateOf<PocketDirection?>(null) }
    var editing by remember { mutableStateOf<SharedPocketEntry?>(null) }
    var deleting by remember { mutableStateOf<SharedPocketEntry?>(null) }
    var visibleCount by rememberSaveable { mutableIntStateOf(ENTRIES_PAGE) }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        IosInsetGroupedCard(contentPadding = PaddingValues(18.dp)) {
            Text(text = "공용 비상금 잔액", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = IosSystemGray)
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = CurrencyAndDateFormatter.formatWon(pocket.balance),
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
                color = if (pocket.balance < 0L) ExpenseCoral else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(text = "달이 바뀌어도 이어지고, 함께 쓰는 사람도 볼 수 있어요.", fontSize = 12.sp, color = IosSystemGray)
            Spacer(modifier = Modifier.height(12.dp))
            IosHairlineDivider()
            Spacer(modifier = Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PeriodRow("$monthLabel 넣은 돈", pocket.depositedInPeriod, isDeposit = true)
                PeriodRow("$monthLabel 쓴 돈", pocket.spentInPeriod, isDeposit = false)
                if (pocket.movedToLivingInPeriod > 0L) {
                    PeriodRow("$monthLabel 생활비로 옮긴 돈", pocket.movedToLivingInPeriod, isDeposit = false)
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IosFilledButton(text = "넣기", onClick = { adding = PocketDirection.DEPOSIT }, modifier = Modifier.weight(1f))
                IosTintedButton(text = "꺼내 쓰기", onClick = { adding = PocketDirection.WITHDRAW }, modifier = Modifier.weight(1f))
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            IosSectionHeader(title = "넣고 쓴 기록")
            IosInsetGroupedCard(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
                if (pocket.entries.isEmpty()) {
                    Text(
                        text = "아직 기록이 없어요. 지금 함께 모아둔 비상금을 '넣기 > 따로 넣기'로 먼저 적어 보세요.",
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = IosSystemGray,
                        modifier = Modifier.padding(vertical = 14.dp)
                    )
                }
                pocket.entries.take(visibleCount).forEachIndexed { index, record ->
                    if (index > 0) IosHairlineDivider()
                    PocketEntryRow(
                        entry = record.entry,
                        wording = PocketWording.SHARED,
                        authorName = record.authorName,
                        onEdit = { editing = record },
                        onDelete = { deleting = record }
                    )
                }
                val remaining = pocket.entries.size - visibleCount
                if (remaining > 0) {
                    TextButton(onClick = { visibleCount += ENTRIES_PAGE }, modifier = Modifier.fillMaxWidth()) {
                        Text("${remaining}건 더 보기", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }

    adding?.let { direction ->
        PocketEntryDialog(
            direction = direction,
            existing = null,
            availableToWithdraw = pocket.balance,
            wording = PocketWording.SHARED,
            onSave = {
                onSave(it)
                adding = null
            },
            onDismiss = { adding = null }
        )
    }
    editing?.let { record ->
        PocketEntryDialog(
            direction = record.entry.direction,
            existing = record.entry,
            // 고치기 전 기록을 뺀 잔액까지 꺼낼 수 있음
            availableToWithdraw = pocket.balance - record.entry.signedAmount,
            wording = PocketWording.SHARED,
            onSave = {
                onSave(it)
                editing = null
            },
            onDismiss = { editing = null }
        )
    }
    deleting?.let { record ->
        val entry = record.entry
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("비상금 기록 삭제") },
            text = {
                Text(
                    text = buildString {
                        append("'${entry.title}' ${CurrencyAndDateFormatter.formatWon(entry.amount)} 기록을 삭제할까요?\n")
                        append("공용 비상금 잔액이 ${CurrencyAndDateFormatter.formatWon(pocket.balance - entry.signedAmount)}이 됩니다.")
                        if (entry.linkedToPersonal) append(" 생활비의 남은 예산도 함께 바뀝니다.")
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

@Composable
private fun PeriodRow(label: String, amount: Long, isDeposit: Boolean) {
    val color: Color = when {
        amount == 0L -> IosSystemGray
        isDeposit -> IncomeBlue
        else -> ExpenseCoral
    }
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(text = label, fontSize = 13.sp, color = IosSystemGray)
        Text(
            text = if (amount == 0L) CurrencyAndDateFormatter.formatWon(0L) else CurrencyAndDateFormatter.formatSignedWon(amount, isIncome = isDeposit),
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = color,
            maxLines = 1,
            softWrap = false
        )
    }
}
