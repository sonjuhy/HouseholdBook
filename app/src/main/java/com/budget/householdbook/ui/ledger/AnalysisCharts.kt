package com.budget.householdbook.ui.ledger

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.budget.householdbook.core.common.CurrencyAndDateFormatter
import com.budget.householdbook.domain.model.CategoryAmount
import com.budget.householdbook.domain.model.MonthAmount
import com.budget.householdbook.domain.model.SpendArea
import com.budget.householdbook.ui.theme.IosSystemGray
import com.budget.householdbook.ui.theme.LocalIsDarkTheme
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** 이보다 많은 달은 옆으로 밀어서 봄 */
internal const val MAX_FIXED_BARS = 6

/** 도넛에 따로 그리는 분류 수. 나머지는 '그 외'로 묶음 */
internal const val DONUT_MAX_SLICES = 5

// 색약인 사람도 이웃한 조각을 구분할 수 있는지 검사한 순서 (밝은 화면·어두운 화면용)
private val SliceColorsLight = listOf(
    Color(0xFF257DE0), Color(0xFFF47230), Color(0xFF00B894), Color(0xFFF2A600), Color(0xFFEE7FAC)
)
private val SliceColorsDark = listOf(
    Color(0xFF338CED), Color(0xFFE76624), Color(0xFF00A888), Color(0xFFD28E05), Color(0xFFE24D8B)
)

/** 금액이 큰 순서로 [index]번째 분류의 색 ([DONUT_MAX_SLICES]개를 넘으면 회색) */
@Composable
internal fun sliceColor(index: Int): Color =
    (if (LocalIsDarkTheme.current) SliceColorsDark else SliceColorsLight).getOrElse(index) { IosSystemGray }

/** 영역의 색. 홈 합계 카드와 같음 */
@Composable
internal fun areaColor(area: SpendArea): Color = sliceColor(area.ordinal)

/** 저축의 색 (영역 색과 구분되는 보라) */
@Composable
internal fun savingColor(): Color = if (LocalIsDarkTheme.current) Color(0xFF9A6CE0) else Color(0xFF8E5BD9)

/**
 * 분류마다 그래프 색 ([categories]와 같은 순서)
 * - 공통 생활비의 지출은 영역 색을 따르고, 같은 영역의 분류는 금액이 큰 순서로 옅어짐
 * - 저축이면 [baseColor]에서 금액이 큰 순서로 옅어짐
 * - 영역을 나누지 않으면 (용돈, 수입) 금액이 큰 순서의 색
 */
@Composable
internal fun categoryColors(categories: List<CategoryAmount>, baseColor: Color? = null): List<Color> {
    val surface = MaterialTheme.colorScheme.surface
    if (baseColor != null) {
        return categories.indices.map { lerp(baseColor, surface, AreaTints.getOrElse(it) { AreaTints.last() }) }
    }
    if (categories.all { it.area == null }) return categories.indices.map { sliceColor(it) }
    val seen = mutableMapOf<SpendArea, Int>()
    return categories.mapIndexed { index, category ->
        val area = category.area
        if (area == null || index >= DONUT_MAX_SLICES) return@mapIndexed IosSystemGray
        val rank = seen.getOrElse(area) { 0 }
        seen[area] = rank + 1
        lerp(areaColor(area), surface, AreaTints.getOrElse(rank) { AreaTints.last() })
    }
}

/** 같은 영역의 두 번째 분류부터 바탕색을 섞는 정도 */
private val AreaTints = listOf(0f, 0.36f, 0.56f, 0.7f, 0.8f)

/** 쌓은 막대의 한 층. [amounts]는 달과 같은 순서 */
internal data class BarLayer(val label: String, val color: Color, val amounts: List<Long>)

internal data class DonutSlice(val label: String, val amount: Long, val color: Color)

/** 가운데에 합계를 적은 도넛. 조각 이름은 아래 목록에서 같은 색으로 보여줌 */
@Composable
internal fun CategoryDonut(
    title: String,
    total: Long,
    slices: List<DonutSlice>,
    modifier: Modifier = Modifier
) {
    val description = buildString {
        append("$title ${CurrencyAndDateFormatter.formatWon(total)}")
        slices.forEach { append(", ${it.label} ${percentLabel(it.amount * 100f / total.coerceAtLeast(1L))}") }
    }
    Box(
        modifier = modifier
            .size(176.dp)
            .clearAndSetSemantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = 22.dp.toPx()
            val diameter = size.minDimension - stroke
            val topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
            val gap = if (slices.size > 1) 2f else 0f
            var start = -90f
            slices.forEach { slice ->
                val sweep = (slice.amount.toDouble() / total.coerceAtLeast(1L) * 360.0).toFloat()
                drawArc(
                    color = slice.color,
                    startAngle = start + gap / 2f,
                    sweepAngle = (sweep - gap).coerceAtLeast(0.6f),
                    useCenter = false,
                    topLeft = topLeft,
                    size = Size(diameter, diameter),
                    style = Stroke(width = stroke)
                )
                start += sweep
            }
        }
        val amountText = CurrencyAndDateFormatter.formatWon(total)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(text = title, fontSize = 12.sp, color = IosSystemGray, maxLines = 1)
            Text(
                text = amountText,
                fontSize = if (amountText.length > 11) 13.sp else 17.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

/**
 * 달마다 금액 막대. 막대(칸 전체)를 누르면 그 달로 이동
 * - 진행 중인 이번 달은 옅게
 * - 6개월보다 길면 옆으로 밀어서 봄 (최근 달이 먼저 보이도록)
 */
@Composable
internal fun MonthlyBars(
    months: List<MonthAmount>,
    amounts: List<Long>,
    onMonthClick: (monthOffset: Int) -> Unit,
    modifier: Modifier = Modifier,
    barColor: Color = sliceColor(0),
    /** 있으면 한 가지 색 대신 아래부터 쌓아서 그림 (합은 [amounts]와 같아야 함) */
    layers: List<BarLayer> = emptyList()
) {
    val max = (amounts.maxOrNull() ?: 0L).coerceAtLeast(1L)
    val scrollable = months.size > MAX_FIXED_BARS
    val scrollState = rememberScrollState()
    LaunchedEffect(scrollable, scrollState.maxValue) {
        if (scrollable) scrollState.scrollTo(scrollState.maxValue)
    }
    val spansYears = months.map { it.startDate.year }.distinct().size > 1

    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (scrollable) Modifier.horizontalScroll(scrollState) else Modifier),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        months.forEachIndexed { index, month ->
            val amount = amounts.getOrElse(index) { 0L }
            val monthName = "${month.startDate.monthValue}월"
            val description = "${month.startDate.year}년 $monthName ${CurrencyAndDateFormatter.formatWon(amount)}" +
                layers.filter { it.amounts.getOrElse(index) { 0L } > 0L }
                    .joinToString("") { ", ${it.label} ${CurrencyAndDateFormatter.formatWon(it.amounts[index])}" } +
                if (month.isInProgress) ", 진행 중" else ""
            Column(
                modifier = Modifier
                    .then(if (scrollable) Modifier.width(62.dp) else Modifier.weight(1f))
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onMonthClick(month.monthOffset) }
                    .clearAndSetSemantics {
                        contentDescription = description
                        role = Role.Button
                        onClick(label = "$monthName 자세히 보기") {
                            onMonthClick(month.monthOffset)
                            true
                        }
                    }
                    .padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(text = compactWon(amount), fontSize = 12.sp, maxLines = 1, softWrap = false)
                Spacer(modifier = Modifier.height(3.dp))
                val parts = layers.filter { it.amounts.getOrElse(index) { 0L } > 0L }
                Column(
                    modifier = Modifier
                        .widthIn(max = 40.dp)
                        .fillMaxWidth(0.72f)
                        .height(if (amount > 0L) (amount.toDouble() / max * 110.0).coerceAtLeast(2.0).dp else 1.dp)
                        .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                        .then(
                            if (parts.isNotEmpty()) Modifier else Modifier.background(
                                when {
                                    amount <= 0L -> MaterialTheme.colorScheme.outlineVariant
                                    month.isInProgress -> barColor.copy(alpha = 0.45f)
                                    else -> barColor
                                }
                            )
                        )
                ) {
                    parts.asReversed().forEachIndexed { position, layer ->
                        if (position > 0) Spacer(modifier = Modifier.height(1.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(layer.amounts[index].toFloat())
                                .background(if (month.isInProgress) layer.color.copy(alpha = 0.45f) else layer.color)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (spansYears) "${month.startDate.year % 100}.${month.startDate.monthValue}" else monthName,
                    fontSize = 12.sp,
                    maxLines = 1,
                    softWrap = false
                )
                Text(
                    text = if (month.isInProgress) "진행 중" else " ",
                    fontSize = 11.sp,
                    color = IosSystemGray,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

/** 막대 위에 들어가는 짧은 금액: 6,500 / 1.2만 / 108만 / 1.3억 */
internal fun compactWon(amount: Long): String = when {
    amount < 10_000L -> String.format(Locale.KOREA, "%,d", amount)
    amount < 100_000L -> trimZero(amount / 10_000.0) + "만"
    amount < 99_995_000L -> String.format(Locale.KOREA, "%,d만", (amount / 10_000.0).roundToLong())
    else -> trimZero(amount / 100_000_000.0) + "억"
}

private fun trimZero(value: Double): String = String.format(Locale.KOREA, "%.1f", value).removeSuffix(".0")

internal fun percentLabel(percent: Float): String =
    if (percent > 0f && percent < 1f) "1% 미만" else "${percent.roundToInt()}%"
