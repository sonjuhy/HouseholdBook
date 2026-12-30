package com.budget.householdbook.ui.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.budget.householdbook.core.designsystem.IosSectionHeader
import com.budget.householdbook.domain.model.FixedCostItem
import com.budget.householdbook.domain.model.FixedCostSummary
import com.budget.householdbook.ui.ledger.MonthlyBars
import com.budget.householdbook.ui.ledger.savingColor
import com.budget.householdbook.ui.ledger.sliceColor
import com.budget.householdbook.ui.theme.IosSystemGray

/** 공통 생활비 홈의 아래쪽 내용 */
internal enum class SharedHomeTab(val label: String) { LIVING("생활비"), FIXED("고정비"), POCKET("비상금"), SAVING("저축") }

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

/**
 * 생활비 + 고정비 + 공용 비상금으로 쓴 이번 주기 지출. 아래에서 어느 쪽을 보든 그대로 있음
 * @param savedAmount 저축에 넣은 돈. 쓴 돈에 더하지 않고 아래 줄에 따로 보여줌 (저축을 쓰지 않으면 null)
 */
@Composable
internal fun SharedTotalCard(
    period: BillingPeriod,
    monthOffset: Int,
    billingStartDay: Int,
    livingAmount: Long,
    fixedAmount: Long,
    pocketAmount: Long,
    savedAmount: Long?,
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
        if (savedAmount != null) {
            Spacer(modifier = Modifier.height(12.dp))
            IosHairlineDivider()
            Spacer(modifier = Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(savingColor()))
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = if (monthOffset == 0) "이번 달 모은 돈" else "${period.startDate.monthValue}월에 모은 돈",
                    fontSize = 13.sp,
                    color = IosSystemGray,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = if (savedAmount > 0L) CurrencyAndDateFormatter.formatSignedWon(savedAmount, isIncome = true) else CurrencyAndDateFormatter.formatWon(0L),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false
                )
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
                        SharedItemAmountRow(
                            title = "${item.category.emoji} ${item.category.name}",
                            caption = item.caption(),
                            amount = item.amount.takeIf { item.count > 0 }
                        )
                    }
                    if (fixedCost.otherAmount != 0L) {
                        if (fixedCost.items.isNotEmpty()) IosHairlineDivider()
                        SharedItemAmountRow("그 외", "지운 항목이나 항목을 고르지 않은 내역", fixedCost.otherAmount)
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
internal fun SharedItemAmountRow(title: String, caption: String?, amount: Long?) {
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
