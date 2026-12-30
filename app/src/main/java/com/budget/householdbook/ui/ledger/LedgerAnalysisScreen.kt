package com.budget.householdbook.ui.ledger

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.budget.householdbook.core.common.BillingCycleCalculator
import com.budget.householdbook.core.common.CurrencyAndDateFormatter
import com.budget.householdbook.core.designsystem.IosHairlineDivider
import com.budget.householdbook.core.designsystem.IosInsetGroupedCard
import com.budget.householdbook.core.designsystem.IosPillChip
import com.budget.householdbook.core.designsystem.IosSectionHeader
import com.budget.householdbook.core.designsystem.IosSegmentedControl
import com.budget.householdbook.core.designsystem.IosTintedButton
import com.budget.householdbook.data.local.entity.CategoryEntity
import com.budget.householdbook.data.local.entity.LedgerSpaceEntity
import com.budget.householdbook.data.local.entity.TransactionEntity
import com.budget.householdbook.domain.model.AnalysisQuery
import com.budget.householdbook.domain.model.CategoryAmount
import com.budget.householdbook.domain.model.ComparisonPeriod
import com.budget.householdbook.domain.model.LedgerAnalysis
import com.budget.householdbook.domain.model.SpaceType
import com.budget.householdbook.domain.model.SpendArea
import com.budget.householdbook.domain.model.SubCategoryAmount
import com.budget.householdbook.domain.model.TransactionType
import com.budget.householdbook.domain.model.analysisName
import com.budget.householdbook.ui.MonthStepperRow
import com.budget.householdbook.ui.settings.CSV_EXPORT_MIN_OFFSET
import com.budget.householdbook.ui.theme.ExpenseCoral
import com.budget.householdbook.ui.theme.IosSystemGray
import com.budget.householdbook.ui.theme.IosSystemGreenDark
import com.budget.householdbook.ui.theme.LocalIsDarkTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private enum class AnalysisPreset(val label: String) {
    THIS_MONTH("이번 달"),
    THREE_MONTHS("3개월"),
    SIX_MONTHS("6개월"),
    CUSTOM("직접")
}

private val ShortDate = DateTimeFormatter.ofPattern("M.d", Locale.KOREA)
private val ShortDateWithYear = DateTimeFormatter.ofPattern("yyyy.M.d", Locale.KOREA)

private const val TRANSACTIONS_PAGE = 20

/**
 * 장부 > 분석
 * - 여러 달: 달마다 금액 막대 + 분류 목록. 막대를 누르면 그 달 보기로 넘어감
 * - 한 달('이번 달' 또는 막대로 고른 달): 도넛 + 분류 목록
 * - 공통 생활비에서는 저축에 넣은 돈도 항목별로 볼 수 있음
 * - 공통 생활비의 지출은 생활비·고정비·비상금 영역을 골라서 볼 수 있음 (여러 개 가능)
 * - 검색어가 있으면 가게 이름·메모에 그 글자가 든 내역과 합계
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LedgerAnalysisScreen(
    analysis: LedgerAnalysis?,
    space: LedgerSpaceEntity,
    categories: List<CategoryEntity>,
    onQueryChange: (AnalysisQuery) -> Unit,
    onTransactionClick: (TransactionEntity) -> Unit,
    today: LocalDate = LocalDate.now()
) {
    var selectedType by rememberSaveable { mutableStateOf(TransactionType.EXPENSE) }
    // 저축은 공통 생활비에만 있음
    val types = listOfNotNull(
        TransactionType.EXPENSE, TransactionType.INCOME, TransactionType.TRANSFER.takeIf { space.type == SpaceType.SHARED }
    )
    val type = selectedType.takeIf { it in types } ?: TransactionType.EXPENSE
    var keyword by rememberSaveable { mutableStateOf("") }
    var preset by rememberSaveable { mutableStateOf(AnalysisPreset.THREE_MONTHS) }
    var customFrom by rememberSaveable { mutableIntStateOf(-2) }
    var customTo by rememberSaveable { mutableIntStateOf(0) }
    // 월별 비교에서 막대를 눌러 들어간 달 (null이면 비교 화면)
    var openedMonth by rememberSaveable { mutableStateOf<Int?>(null) }
    var selectedAreas by rememberSaveable { mutableStateOf(SpendArea.entries.toList()) }
    val usesAreas = space.type == SpaceType.SHARED && type == TransactionType.EXPENSE
    var selectedCategoryId by rememberSaveable(space.id, type, selectedAreas) { mutableStateOf<Long?>(null) }

    val (rangeFrom, rangeTo) = when (preset) {
        AnalysisPreset.THIS_MONTH -> 0 to 0
        AnalysisPreset.THREE_MONTHS -> -2 to 0
        AnalysisPreset.SIX_MONTHS -> -5 to 0
        AnalysisPreset.CUSTOM -> customFrom to customTo
    }
    val query = AnalysisQuery(
        type = type,
        fromMonthOffset = openedMonth ?: rangeFrom,
        toMonthOffset = openedMonth ?: rangeTo,
        keyword = keyword.trim(),
        areas = if (usesAreas) selectedAreas.toSet() else SpendArea.entries.toSet()
    )
    LaunchedEffect(query) { onQueryChange(query) }
    // 달을 보다가 뒤로 가면 월별 비교로
    BackHandler(enabled = openedMonth != null) { openedMonth = null }

    fun periodLabel(offset: Int) =
        BillingCycleCalculator.calculatePeriod(baseDate = today, billingStartDay = space.billingStartDay, monthOffset = offset).periodLabel

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "filters") {
            Column(
                modifier = Modifier.padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                KeywordField(value = keyword, onValueChange = { keyword = it.take(30) })
                IosSegmentedControl(
                    items = types,
                    selectedItem = type,
                    onItemSelected = { selectedType = it },
                    labelProvider = { it.analysisName }
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AnalysisPreset.entries.forEach { option ->
                        IosPillChip(
                            label = option.label,
                            selected = preset == option,
                            onClick = {
                                preset = option
                                openedMonth = null
                            }
                        )
                    }
                }
                if (usesAreas) AreaFilter(selected = selectedAreas, onSelect = { selectedAreas = it })
            }
        }

        if (openedMonth != null) {
            val month = openedMonth ?: rangeTo
            item(key = "opened-month") {
                IosInsetGroupedCard(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) {
                    IosTintedButton(
                        text = "월별 비교로 돌아가기",
                        onClick = { openedMonth = null },
                        icon = Icons.AutoMirrored.Filled.ArrowBack
                    )
                    MonthStepperRow(
                        title = "월",
                        label = periodLabel(month),
                        canPrev = month > rangeFrom,
                        canNext = month < rangeTo,
                        onPrev = { openedMonth = month - 1 },
                        onNext = { openedMonth = month + 1 }
                    )
                }
            }
        } else if (preset == AnalysisPreset.CUSTOM) {
            item(key = "custom-range") {
                IosInsetGroupedCard(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)) {
                    MonthStepperRow(
                        title = "시작",
                        label = periodLabel(customFrom),
                        canPrev = customFrom > CSV_EXPORT_MIN_OFFSET,
                        canNext = customFrom < 0,
                        onPrev = { customFrom -= 1 },
                        onNext = {
                            customFrom += 1
                            if (customTo < customFrom) customTo = customFrom
                        }
                    )
                    MonthStepperRow(
                        title = "끝",
                        label = periodLabel(customTo),
                        canPrev = customTo > CSV_EXPORT_MIN_OFFSET,
                        canNext = customTo < 0,
                        onPrev = {
                            customTo -= 1
                            if (customFrom > customTo) customFrom = customTo
                        },
                        onNext = { customTo += 1 }
                    )
                }
            }
        }

        // 장부를 바꾼 직후에는 이전 장부의 결과를 보여주지 않음
        val result = analysis?.takeIf { it.spaceId == space.id }
        if (result != null) {
            when {
                result.query.keyword.isNotEmpty() -> item(key = "search") {
                    SearchResult(result, categories, today, onTransactionClick)
                }
                result.query.isSingleMonth -> item(key = "month") {
                    SingleMonthResult(
                        analysis = result,
                        spaceType = space.type,
                        categories = categories,
                        today = today,
                        selectedCategoryId = selectedCategoryId,
                        onSelectCategory = { selectedCategoryId = it },
                        onTransactionClick = onTransactionClick
                    )
                }
                else -> item(key = "trend") {
                    TrendResult(
                        analysis = result,
                        spaceType = space.type,
                        categories = categories,
                        today = today,
                        selectedCategoryId = selectedCategoryId,
                        onSelectCategory = { selectedCategoryId = it },
                        onSelectArea = { selectedAreas = listOf(it) },
                        onOpenMonth = { openedMonth = it },
                        onTransactionClick = onTransactionClick
                    )
                }
            }
        }

        item(key = "bottom") { Spacer(modifier = Modifier.height(104.dp)) }
    }
}

@Composable
private fun KeywordField(value: String, onValueChange: (String) -> Unit) {
    val focusManager = LocalFocusManager.current
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = { Text("가게 이름이나 메모로 찾기", fontSize = 14.sp, color = IosSystemGray) },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = IosSystemGray) },
        trailingIcon = {
            if (value.isNotEmpty()) {
                IconButton(onClick = { onValueChange("") }) {
                    Icon(Icons.Default.Close, contentDescription = "검색어 지우기", tint = IosSystemGray)
                }
            }
        },
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
        modifier = Modifier.fillMaxWidth()
    )
}

/** `전체 | 생활비 | 고정비 | 비상금`. 전체에서 하나를 누르면 그것만, 그다음부터는 더하거나 뺌 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AreaFilter(selected: List<SpendArea>, onSelect: (List<SpendArea>) -> Unit) {
    val isAll = selected.size == SpendArea.entries.size
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        IosPillChip(label = "전체", selected = isAll, onClick = { onSelect(SpendArea.entries.toList()) })
        SpendArea.entries.forEach { area ->
            IosPillChip(
                label = area.label,
                selected = !isAll && area in selected,
                onClick = {
                    val next = when {
                        isAll -> listOf(area)
                        area in selected -> selected - area
                        else -> selected + area
                    }
                    onSelect(next.ifEmpty { SpendArea.entries.toList() })
                },
                dotColor = areaColor(area)
            )
        }
    }
}

/** 비상금만 볼 때: 나눌 분류가 없으므로 쓴 내역을 바로 보여줌 */
@Composable
private fun PocketSpendList(
    analysis: LedgerAnalysis,
    categories: List<CategoryEntity>,
    today: LocalDate,
    onTransactionClick: (TransactionEntity) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        IosSectionHeader(title = "비상금으로 쓴 내역")
        IosInsetGroupedCard(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
            PagedTransactions(analysis.transactions, analysis.query, categories, today, onTransactionClick)
        }
    }
}

private fun LedgerAnalysis.isPocketOnly(): Boolean = areas.isNotEmpty() && query.areas == setOf(SpendArea.POCKET)

/** 무엇의 합계인지: 지출 / 고정비 / 생활비 + 비상금 */
private fun AnalysisQuery.subjectName(spaceType: SpaceType): String =
    if (spaceType != SpaceType.SHARED || type != TransactionType.EXPENSE || areas.size == SpendArea.entries.size) {
        typeName
    } else {
        areas.sorted().joinToString(" + ") { it.label }
    }

// ---------------- 여러 달 ----------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrendResult(
    analysis: LedgerAnalysis,
    categories: List<CategoryEntity>,
    today: LocalDate,
    selectedCategoryId: Long?,
    onSelectCategory: (Long?) -> Unit,
    spaceType: SpaceType,
    onSelectArea: (SpendArea) -> Unit,
    onOpenMonth: (Int) -> Unit,
    onTransactionClick: (TransactionEntity) -> Unit
) {
    val selected = analysis.categories.firstOrNull { it.categoryId == selectedCategoryId }
    val typeName = analysis.query.subjectName(spaceType)
    // 영역이 둘 이상이면 영역별로 쌓은 막대와 영역 목록, 하나면 그 영역의 분류
    val areas = analysis.areas.takeIf { it.size > 1 }.orEmpty()

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        IosInsetGroupedCard(contentPadding = PaddingValues(16.dp)) {
            Text(
                text = "${analysis.months.size}개월 ${selected?.name ?: "$typeName 합계"}",
                fontSize = 13.sp,
                color = IosSystemGray
            )
            Text(
                text = CurrencyAndDateFormatter.formatWon(selected?.amount ?: analysis.totalAmount),
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            ComparisonText(
                comparison = analysis.comparison,
                change = selected?.change ?: analysis.change,
                type = analysis.query.type,
                today = today
            )
            Spacer(modifier = Modifier.height(12.dp))
            MonthlyBars(
                months = analysis.months,
                amounts = selected?.monthlyAmounts ?: analysis.months.map { it.amount },
                onMonthClick = onOpenMonth,
                barColor = if (analysis.query.type == TransactionType.TRANSFER) savingColor() else areaColor(analysis.areas.firstOrNull()?.area ?: SpendArea.LIVING),
                layers = areas.sortedBy { it.area }.map { BarLayer(it.area.label, areaColor(it.area), it.monthlyAmounts) }
            )
            Text(
                text = if (analysis.months.size > MAX_FIXED_BARS) {
                    "막대를 누르면 그 달을 자세히 볼 수 있어요. 옆으로 밀면 이전 달도 보여요."
                } else {
                    "막대를 누르면 그 달을 자세히 볼 수 있어요."
                },
                fontSize = 12.sp,
                color = IosSystemGray
            )
        }

        if (analysis.categories.isEmpty()) {
            EmptyResult("이 기간에는 $typeName 내역이 없어요.")
            return@Column
        }
        if (areas.isNotEmpty()) {
            IosInsetGroupedCard(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
                areas.forEachIndexed { index, item ->
                    if (index > 0) IosHairlineDivider()
                    AmountBarRow(
                        name = item.area.label,
                        amount = item.amount,
                        percent = item.percent,
                        change = item.change,
                        color = areaColor(item.area),
                        comparison = analysis.comparison,
                        type = analysis.query.type,
                        onClickLabel = "${item.area.label}만 보기",
                        onClick = { onSelectArea(item.area) }
                    )
                }
                IosHairlineDivider()
                TransactionsToggle(
                    label = "전체",
                    transactions = analysis.transactions,
                    stateKey = analysis.query,
                    categories = categories,
                    today = today,
                    onTransactionClick = onTransactionClick
                )
            }
            return@Column
        }
        if (analysis.isPocketOnly()) {
            PocketSpendList(analysis, categories, today, onTransactionClick)
            return@Column
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IosPillChip(label = "모든 분류", selected = selected == null, onClick = { onSelectCategory(null) })
            analysis.categories.forEach { category ->
                IosPillChip(
                    label = category.name,
                    selected = selected?.categoryId == category.categoryId,
                    onClick = { onSelectCategory(category.categoryId) }
                )
            }
        }

        IosInsetGroupedCard(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
            if (selected == null) {
                analysis.categories.forEachIndexed { index, category ->
                    if (index > 0) IosHairlineDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClickLabel = "${category.name}만 보기") { onSelectCategory(category.categoryId) }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${category.emoji} ${category.name} ${percentLabel(category.percent)}",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            ChangeText(analysis.comparison, category.change, analysis.query.type)
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        AmountText(category.amount)
                    }
                }
            } else {
                SubCategoryRows(selected.subCategories, Modifier.padding(vertical = 8.dp))
            }
            if (selected == null || selected.subCategories.isNotEmpty()) IosHairlineDivider()
            TransactionsToggle(
                label = selected?.name ?: "전체",
                transactions = analysis.transactionsOf(selected?.categoryId),
                stateKey = listOf(analysis.query, selected?.categoryId),
                categories = categories,
                today = today,
                onTransactionClick = onTransactionClick
            )
        }
    }
}

// ---------------- 한 달 ----------------

@Composable
private fun SingleMonthResult(
    analysis: LedgerAnalysis,
    spaceType: SpaceType,
    categories: List<CategoryEntity>,
    today: LocalDate,
    selectedCategoryId: Long?,
    onSelectCategory: (Long?) -> Unit,
    onTransactionClick: (TransactionEntity) -> Unit
) {
    val month = analysis.months.single()
    val typeName = analysis.query.subjectName(spaceType)
    val colors = categoryColors(analysis.categories, savingColor().takeIf { analysis.query.type == TransactionType.TRANSFER })
    val title = if (month.monthOffset == 0) "이번 달 $typeName" else "${month.startDate.monthValue}월 $typeName"

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (analysis.categories.isEmpty()) {
            EmptyResult("$title 내역이 없어요.")
            return@Column
        }
        IosInsetGroupedCard(contentPadding = PaddingValues(16.dp)) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                val main = analysis.categories.take(DONUT_MAX_SLICES)
                val rest = analysis.categories.drop(DONUT_MAX_SLICES)
                val slices = main.mapIndexed { index, c -> DonutSlice(c.name, c.amount, colors[index]) } +
                    if (rest.isEmpty()) emptyList() else listOf(DonutSlice("그 외", rest.sumOf { it.amount }, IosSystemGray))
                CategoryDonut(title = title, total = analysis.totalAmount, slices = slices)
                Spacer(modifier = Modifier.height(8.dp))
                ComparisonText(
                    comparison = analysis.comparison,
                    change = analysis.change,
                    type = analysis.query.type,
                    today = today,
                    textAlign = TextAlign.Center
                )
            }
        }

        if (analysis.isPocketOnly()) {
            PocketSpendList(analysis, categories, today, onTransactionClick)
            return@Column
        }

        IosInsetGroupedCard(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
            analysis.categories.forEachIndexed { index, category ->
                if (index > 0) IosHairlineDivider()
                val isOpen = category.categoryId == selectedCategoryId
                CategoryBarRow(
                    category = category,
                    color = colors[index],
                    comparison = analysis.comparison,
                    type = analysis.query.type,
                    isOpen = isOpen,
                    onClick = { onSelectCategory(if (isOpen) null else category.categoryId) }
                ) {
                    if (category.subCategories.isNotEmpty()) SubCategoryRows(
                        subs = category.subCategories,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                    TransactionsToggle(
                        label = category.name,
                        transactions = analysis.transactionsOf(category.categoryId),
                        stateKey = listOf(analysis.query, category.categoryId),
                        categories = categories,
                        today = today,
                        onTransactionClick = onTransactionClick
                    )
                }
            }
        }
    }
}

@Composable
private fun CategoryBarRow(
    category: CategoryAmount,
    color: Color,
    comparison: ComparisonPeriod,
    type: TransactionType,
    isOpen: Boolean,
    onClick: () -> Unit,
    openedContent: @Composable ColumnScope.() -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        AmountBarRow(
            name = category.name,
            amount = category.amount,
            percent = category.percent,
            change = category.change,
            color = color,
            comparison = comparison,
            type = type,
            onClickLabel = if (isOpen) "세부 분류 접기" else "세부 분류 보기",
            onClick = onClick
        )
        if (isOpen) openedContent()
    }
}

/** 이름·비율·금액 + 비율 막대 + 지난 기간과의 차이 */
@Composable
private fun AmountBarRow(
    name: String,
    amount: Long,
    percent: Float,
    change: Long,
    color: Color,
    comparison: ComparisonPeriod,
    type: TransactionType,
    onClickLabel: String,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = onClickLabel, onClick = onClick)
            .padding(vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(color)
            )
            Spacer(modifier = Modifier.width(7.dp))
            Text(
                text = "$name ${percentLabel(percent)}",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            AmountText(amount)
        }
        Spacer(modifier = Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(7.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth((percent / 100f).coerceIn(0.005f, 1f))
                    .height(7.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(color)
            )
        }
        Spacer(modifier = Modifier.height(3.dp))
        ChangeText(comparison, change, type)
    }
}

// ---------------- 검색 ----------------

@Composable
private fun SearchResult(
    analysis: LedgerAnalysis,
    categories: List<CategoryEntity>,
    today: LocalDate,
    onTransactionClick: (TransactionEntity) -> Unit
) {
    val typeName = analysis.query.typeName
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        IosInsetGroupedCard(contentPadding = PaddingValues(16.dp)) {
            Text(
                text = "'${analysis.query.keyword}' $typeName · ${analysis.transactions.size}건",
                fontSize = 13.sp,
                color = IosSystemGray
            )
            Text(
                text = CurrencyAndDateFormatter.formatWon(analysis.totalAmount),
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${analysis.startDate.format(ShortDateWithYear)} ~ ${analysis.endDateInclusive.format(ShortDateWithYear)}",
                fontSize = 12.sp,
                color = IosSystemGray
            )
        }
        if (analysis.transactions.isEmpty()) {
            EmptyResult("이 기간에는 '${analysis.query.keyword}'이(가) 들어간 $typeName 내역이 없어요. 기간을 늘려 보세요.")
        } else {
            IosInsetGroupedCard(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
                PagedTransactions(analysis.transactions, analysis.query, categories, today, onTransactionClick)
            }
        }
    }
}

// ---------------- 공통 조각 ----------------

private fun LedgerAnalysis.transactionsOf(categoryId: Long?): List<TransactionEntity> =
    if (categoryId == null) transactions else transactions.filter { categoryIdByTransaction[it.id] == categoryId }

@Composable
private fun AmountText(amount: Long) {
    Text(
        text = CurrencyAndDateFormatter.formatWon(amount),
        fontSize = 15.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        softWrap = false
    )
}

@Composable
private fun EmptyResult(message: String) {
    IosInsetGroupedCard(contentPadding = PaddingValues(24.dp)) {
        Text(
            text = message,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            color = IosSystemGray,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/** 지출은 늘면 빨강·줄면 초록, 수입과 저축은 반대 */
@Composable
private fun changeColor(change: Long, type: TransactionType): Color {
    val isGood = if (type != TransactionType.EXPENSE) change > 0L else change < 0L
    return when {
        !isGood -> ExpenseCoral
        LocalIsDarkTheme.current -> IosSystemGreenDark
        // 흰 배경에서 읽히도록 iOS 초록보다 진하게
        else -> Color(0xFF1C8A3C)
    }
}

private fun signedWon(change: Long): String =
    CurrencyAndDateFormatter.formatSignedWon(change, isIncome = change > 0L)

@Composable
private fun ComparisonText(
    comparison: ComparisonPeriod,
    change: Long,
    type: TransactionType,
    today: LocalDate,
    textAlign: TextAlign = TextAlign.Start
) {
    val color = changeColor(change, type)
    val format = if (comparison.startDate.year == today.year) ShortDate else ShortDateWithYear
    Text(
        text = buildAnnotatedString {
            if (!comparison.hasData) {
                append("비교할 지난 기간 내역이 없어요.")
                return@buildAnnotatedString
            }
            append("지난 기간(${comparison.startDate.format(format)} ~ ${comparison.endDateInclusive.format(format)})")
            if (change == 0L) {
                append("과 같아요")
            } else {
                append("보다 ")
                withStyle(SpanStyle(color = color, fontWeight = FontWeight.SemiBold)) { append(signedWon(change)) }
            }
        },
        fontSize = 12.sp,
        lineHeight = 17.sp,
        color = IosSystemGray,
        textAlign = textAlign
    )
}

@Composable
private fun ChangeText(comparison: ComparisonPeriod, change: Long, type: TransactionType) {
    if (!comparison.hasData) return
    Text(
        text = if (change == 0L) "변화 없음" else signedWon(change),
        fontSize = 12.sp,
        color = if (change == 0L) IosSystemGray else changeColor(change, type)
    )
}

@Composable
private fun SubCategoryRows(subs: List<SubCategoryAmount>, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        subs.forEach { sub ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${sub.name} ${percentLabel(sub.percent)}",
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = CurrencyAndDateFormatter.formatWon(sub.amount),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

/** '식비 내역 38건 보기'를 누르면 바로 아래에 펼침 */
@Composable
private fun TransactionsToggle(
    label: String,
    transactions: List<TransactionEntity>,
    stateKey: Any,
    categories: List<CategoryEntity>,
    today: LocalDate,
    onTransactionClick: (TransactionEntity) -> Unit
) {
    var isOpen by remember(stateKey) { mutableStateOf(false) }
    TextButton(
        onClick = { isOpen = !isOpen },
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = if (isOpen) "$label 내역 접기" else "$label 내역 ${transactions.size}건 보기",
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
    if (isOpen) PagedTransactions(transactions, stateKey, categories, today, onTransactionClick)
}

@Composable
private fun PagedTransactions(
    transactions: List<TransactionEntity>,
    stateKey: Any,
    categories: List<CategoryEntity>,
    today: LocalDate,
    onTransactionClick: (TransactionEntity) -> Unit
) {
    var visibleCount by remember(stateKey) { mutableIntStateOf(TRANSACTIONS_PAGE) }
    val names = remember(categories) { categories.associate { it.id to it.name } }
    Column(modifier = Modifier.fillMaxWidth()) {
        transactions.take(visibleCount).forEachIndexed { index, tx ->
            if (index > 0) IosHairlineDivider()
            val date = Instant.ofEpochMilli(tx.transactionDate).atZone(ZoneId.systemDefault()).toLocalDate()
            val dateText = date.format(if (date.year == today.year) ShortDate else ShortDateWithYear)
            val categoryName = tx.subCategoryId?.let { names[it] } ?: names[tx.categoryId]
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClickLabel = "내역 수정") { onTransactionClick(tx) }
                    .padding(vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tx.merchantOrTitle,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = listOfNotNull(dateText, categoryName, tx.memo.takeIf { it.isNotBlank() }).joinToString(" · "),
                        fontSize = 12.sp,
                        color = IosSystemGray,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = CurrencyAndDateFormatter.formatWon(tx.amount),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
        val remaining = transactions.size - visibleCount
        if (remaining > 0) {
            TextButton(
                onClick = { visibleCount += TRANSACTIONS_PAGE },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("${remaining}건 더 보기", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
