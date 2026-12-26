package com.budget.householdbook.ui.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.budget.householdbook.core.common.BillingCycleCalculator
import com.budget.householdbook.core.common.BillingPeriod
import com.budget.householdbook.core.common.CurrencyAndDateFormatter
import com.budget.householdbook.core.designsystem.IosFilledButton
import com.budget.householdbook.core.designsystem.IosHairlineDivider
import com.budget.householdbook.core.designsystem.IosInsetGroupedCard
import com.budget.householdbook.core.designsystem.IosPillChip
import com.budget.householdbook.core.designsystem.IosSectionHeader
import com.budget.householdbook.domain.model.FixedCostItem
import com.budget.householdbook.domain.model.FixedCostSummary
import com.budget.householdbook.ui.ledger.MonthlyBars
import com.budget.householdbook.ui.ledger.sliceColor
import com.budget.householdbook.ui.theme.ExpenseCoral
import com.budget.householdbook.ui.theme.IosSystemGray

/** 공통 생활비 홈의 아래쪽 내용 */
internal enum class SharedHomeTab(val label: String) { LIVING("생활비"), FIXED("고정비"), POCKET("비상금") }

@Composable
private fun livingColor(): Color = sliceColor(0)

@Composable
private fun fixedCostColor(): Color = sliceColor(1)

@Composable
private fun pocketColor(): Color = sliceColor(2)

/** 정산 주기를 한 달씩 옮기는 줄: ‹ 2026년 12월 (12.1 ~ 12.31) › + 정산 기준일·남은 날 */
@Composable
internal fun PeriodStepper(period: BillingPeriod, billingStartDay: Int, onChangeMonthOffset: (Int) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = { onChangeMonthOffset(-1) }, modifier = Modifier.size(32.dp)) {
            Icon(
                imageVector = Icons.Default.ChevronLeft,
                contentDescription = "이전 주기",
                tint = MaterialTheme.colorScheme.primary
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = period.periodLabel,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "정산 기준일 매월 ${BillingCycleCalculator.startDayLabel(billingStartDay)} · ${period.remainingDays}일 남음",
                fontSize = 12.sp,
                color = IosSystemGray,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = { onChangeMonthOffset(1) }, modifier = Modifier.size(32.dp)) {
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = "다음 주기",
                tint = MaterialTheme.colorScheme.primary
            )
        }
    }
}

/** 생활비 + 고정비 + 공용 비상금으로 쓴 이번 주기 지출. 아래에서 어느 쪽을 보든 그대로 있음 */
@Composable
internal fun SharedTotalCard(
    period: BillingPeriod,
    monthOffset: Int,
    billingStartDay: Int,
    livingAmount: Long,
    fixedAmount: Long,
    pocketAmount: Long,
    onChangeMonthOffset: (Int) -> Unit
) {
    val parts = listOf(
        Triple(SharedHomeTab.LIVING, livingAmount, livingColor()),
        Triple(SharedHomeTab.FIXED, fixedAmount, fixedCostColor()),
        Triple(SharedHomeTab.POCKET, pocketAmount, pocketColor())
    )
    val total = parts.sumOf { it.second }
    IosInsetGroupedCard(contentPadding = PaddingValues(18.dp)) {
        PeriodStepper(period, billingStartDay, onChangeMonthOffset)
        Spacer(modifier = Modifier.height(10.dp))
        IosHairlineDivider()
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = if (monthOffset == 0) "이번 달 쓴 돈" else "${period.startDate.monthValue}월에 쓴 돈",
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = IosSystemGray
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = CurrencyAndDateFormatter.formatWon(total),
            fontSize = 30.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(14.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(12.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            val shape = RoundedCornerShape(4.dp)
            if (total <= 0L) {
                Box(Modifier.weight(1f).fillMaxHeight().clip(shape).background(MaterialTheme.colorScheme.surfaceVariant))
            }
            parts.filter { it.second > 0L }.forEach { (_, amount, color) ->
                Box(Modifier.weight(amount.toFloat()).fillMaxHeight().clip(shape).background(color))
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            parts.forEachIndexed { index, (tab, amount, color) ->
                val alignment = when (index) {
                    0 -> Alignment.Start
                    parts.lastIndex -> Alignment.End
                    else -> Alignment.CenterHorizontally
                }
                TotalLegend(tab.label, amount, color, alignment)
            }
        }
    }
}

@Composable
private fun TotalLegend(label: String, amount: Long, color: Color, alignment: Alignment.Horizontal) {
    Column(horizontalAlignment = alignment) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(color))
            Spacer(modifier = Modifier.width(5.dp))
            Text(text = label, fontSize = 13.sp, color = IosSystemGray)
        }
        Text(
            text = CurrencyAndDateFormatter.formatWon(amount),
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false
        )
    }
}

/** 고정비 항목별로 쓴 금액과 월별 합계 */
@Composable
internal fun FixedCostContent(
    fixedCost: FixedCostSummary,
    monthOffset: Int,
    onEditItems: () -> Unit,
    onChangeMonthOffset: (Int) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            IosSectionHeader(
                title = if (monthOffset == 0) "이번 달 고정비" else "고정비",
                actionLabel = "항목 편집",
                onActionClick = onEditItems
            )
            if (fixedCost.items.isEmpty() && fixedCost.otherAmount == 0L) {
                IosInsetGroupedCard(contentPadding = PaddingValues(18.dp)) {
                    Text(text = "월세, 관리비처럼 매달 나가는 항목을 정해 주세요.", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "그 항목에 쓴 금액을 더해서 보여드려요. 생활비 예산에서는 빠지지 않아요.",
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = IosSystemGray
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    IosFilledButton(text = "고정비 항목 정하기", onClick = onEditItems, modifier = Modifier.fillMaxWidth())
                }
            } else {
                IosInsetGroupedCard(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
                    fixedCost.items.forEachIndexed { index, item ->
                        if (index > 0) IosHairlineDivider()
                        FixedCostRow(
                            title = "${item.category.emoji} ${item.category.name}",
                            caption = item.caption(),
                            amount = item.amount.takeIf { item.count > 0 }
                        )
                    }
                    if (fixedCost.otherAmount != 0L) {
                        if (fixedCost.items.isNotEmpty()) IosHairlineDivider()
                        FixedCostRow("그 외", "지운 항목이나 항목을 고르지 않은 내역", fixedCost.otherAmount)
                    }
                }
            }
        }

        if (fixedCost.months.any { it.amount > 0L }) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                IosSectionHeader(title = "월별 고정비")
                IosInsetGroupedCard(contentPadding = PaddingValues(16.dp)) {
                    MonthlyBars(
                        months = fixedCost.months,
                        amounts = fixedCost.months.map { it.amount },
                        onMonthClick = { onChangeMonthOffset(it - monthOffset) },
                        barColor = fixedCostColor()
                    )
                }
            }
        }
    }
}

private fun FixedCostItem.caption(): String? = when {
    lastDate != null -> "${lastDate.monthValue}월 ${lastDate.dayOfMonth}일" + if (count > 1) " · ${count}건" else ""
    usualDay != null -> "지난번에는 ${usualDay}일에 나갔어요"
    else -> null
}

@Composable
private fun FixedCostRow(title: String, caption: String?, amount: Long?) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (caption != null) Text(text = caption, fontSize = 12.sp, color = IosSystemGray)
        }
        Text(
            text = amount?.let { CurrencyAndDateFormatter.formatWon(it) } ?: "아직 없음",
            fontSize = 15.sp,
            fontWeight = if (amount != null) FontWeight.SemiBold else FontWeight.Normal,
            color = if (amount != null) MaterialTheme.colorScheme.onSurface else IosSystemGray,
            maxLines = 1,
            softWrap = false
        )
    }
}

/** 고정비 항목 추가·수정·삭제 */
@Composable
internal fun FixedCostItemsScreen(
    items: List<FixedCostItem>,
    onBack: () -> Unit,
    onSaveItem: (itemId: Long?, name: String, emoji: String, paymentNames: List<String>) -> Unit,
    onDeleteItem: (itemId: Long) -> Unit
) {
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<FixedCostItem?>(null) }
    var deleting by remember { mutableStateOf<FixedCostItem?>(null) }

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
                Text(text = "고정비 항목", fontSize = 20.sp, fontWeight = FontWeight.Bold)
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
                text = "대기내역에서 고정비로 저장하거나, 장부에서 직접 입력할 때 분류를 고정비로 고르면 여기에 더해져요. " +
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
        FixedCostItemDialog(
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
        FixedCostItemDialog(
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
            title = { Text("고정비 항목 삭제") },
            text = {
                Text(
                    text = "'${item.category.name}' 항목을 삭제할까요?\n이미 저장한 내역은 지워지지 않고, 고정비 합계에 '그 외'로 남아요.",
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

private val ItemEmojis = listOf("🏠", "💡", "📱", "🛡️", "🌐", "🔥", "🚗", "📺", "🎓", "📌")

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FixedCostItemDialog(
    existing: FixedCostItem?,
    otherNames: List<String>,
    onSave: (name: String, emoji: String, paymentNames: List<String>) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(existing?.category?.name.orEmpty()) }
    var emoji by remember { mutableStateOf(existing?.category?.emoji ?: ItemEmojis.first()) }
    var paymentNames by remember { mutableStateOf(existing?.paymentNames.orEmpty().joinToString(", ")) }
    val isDuplicate = otherNames.any { it.equals(name.trim(), ignoreCase = true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "고정비 항목 추가" else "고정비 항목 수정") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("항목 이름 (예: 월세)") },
                    singleLine = true,
                    isError = isDuplicate,
                    supportingText = if (isDuplicate) ({ Text("이미 있는 항목이에요") }) else null,
                    modifier = Modifier.fillMaxWidth()
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    (listOf(emoji) + ItemEmojis).distinct().sortedBy { ItemEmojis.indexOf(it) }.forEach {
                        IosPillChip(label = it, selected = it == emoji, onClick = { emoji = it })
                    }
                }
                OutlinedTextField(
                    value = paymentNames,
                    onValueChange = { paymentNames = it },
                    label = { Text("결제 이름 (선택)") },
                    placeholder = { Text("예: SKT, KT") },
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
