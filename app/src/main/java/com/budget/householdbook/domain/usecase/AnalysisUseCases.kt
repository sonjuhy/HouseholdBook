package com.budget.householdbook.domain.usecase

import com.budget.householdbook.core.common.BillingCycleCalculator
import com.budget.householdbook.core.common.BillingPeriod
import com.budget.householdbook.data.local.entity.CategoryEntity
import com.budget.householdbook.data.local.entity.LedgerSpaceEntity
import com.budget.householdbook.data.local.entity.TransactionEntity
import com.budget.householdbook.domain.model.AnalysisQuery
import com.budget.householdbook.domain.model.AreaAmount
import com.budget.householdbook.domain.model.CategoryAmount
import com.budget.householdbook.domain.model.ComparisonPeriod
import com.budget.householdbook.domain.model.FALLBACK_SHARED_SPACE
import com.budget.householdbook.domain.model.LedgerAnalysis
import com.budget.householdbook.domain.model.MonthAmount
import com.budget.householdbook.domain.model.SpaceType
import com.budget.householdbook.domain.model.SpendArea
import com.budget.householdbook.domain.model.SubCategoryAmount
import com.budget.householdbook.domain.model.TransactionType
import com.budget.householdbook.domain.model.fixedCostCategoryIds
import com.budget.householdbook.domain.model.isFixedCostRoot
import com.budget.householdbook.domain.model.isFixedCostSpend
import com.budget.householdbook.domain.model.isSavingRoot
import com.budget.householdbook.domain.model.savingCategories
import com.budget.householdbook.domain.model.sharedPocketCategories
import com.budget.householdbook.domain.repository.CategoryRepository
import com.budget.householdbook.domain.repository.LedgerSpaceRepository
import com.budget.householdbook.domain.repository.SettingsRepository
import com.budget.householdbook.domain.repository.TransactionRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** 분석할 기간과, 같은 길이의 지난 기간 */
internal data class AnalysisRange(
    val periods: List<BillingPeriod>,
    val previousStart: LocalDate,
    val previousEndInclusive: LocalDate,
    val previousStartMillis: Long,
    val previousEndExclusiveMillis: Long
) {
    val startMillis: Long get() = periods.first().startMillis
    val endExclusiveMillis: Long get() = periods.last().endExclusiveMillis

    companion object {
        /**
         * 이번 주기가 아직 끝나지 않았으면 지난 기간도 같은 날짜까지만 비교
         * (12.1 ~ 12.22를 11.1 ~ 11.22와). 지난 주기가 더 짧으면 그 주기의 마지막 날까지
         */
        fun of(query: AnalysisQuery, billingStartDay: Int, today: LocalDate, zoneId: ZoneId): AnalysisRange {
            val from = minOf(query.fromMonthOffset, query.toMonthOffset)
            val to = maxOf(query.fromMonthOffset, query.toMonthOffset)
            val length = to - from + 1
            fun period(offset: Int) = BillingCycleCalculator.calculatePeriod(today, billingStartDay, offset, zoneId)

            val periods = (from..to).map(::period)
            val last = periods.last()
            val previousStart = period(from - length).startDate
            val previousLast = period(to - length)
            val isInProgress = !today.isBefore(last.startDate) && today.isBefore(last.endDateInclusive)
            val previousEnd = if (isInProgress) {
                val sameDay = previousLast.startDate.plusDays(ChronoUnit.DAYS.between(last.startDate, today))
                minOf(sameDay, previousLast.endDateInclusive)
            } else {
                previousLast.endDateInclusive
            }
            return AnalysisRange(
                periods = periods,
                previousStart = previousStart,
                previousEndInclusive = previousEnd,
                previousStartMillis = previousStart.atStartOfDay(zoneId).toInstant().toEpochMilli(),
                previousEndExclusiveMillis = previousEnd.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
            )
        }
    }
}

/**
 * 고른 유형·기간·검색어로 분류별 금액, 달마다 금액, 지난 기간과의 차이를 계산 (순수 함수)
 * - 취소된 거래와 고른 유형이 아닌 거래(이체/제외 포함)는 뺌
 * - 공통 생활비의 지출은 생활비·고정비·비상금 영역으로 나누고 고른 영역만 셈. 고정비만 고르면 항목별로 보여줌
 * - 유형이 이체/제외면 저축에 넣은 돈만 항목별로 셈 (꺼낸 돈은 빼지 않음)
 * - 지운 분류도 이름이 보이도록 [categories]에는 숨긴 분류까지 넣어야 함
 * @param transactions 지난 기간 시작부터 고른 기간 끝까지의 거래
 */
class CalculateLedgerAnalysisUseCase {
    operator fun invoke(
        query: AnalysisQuery,
        space: LedgerSpaceEntity,
        transactions: List<TransactionEntity>,
        categories: List<CategoryEntity>,
        today: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): LedgerAnalysis {
        val range = AnalysisRange.of(query, space.billingStartDay, today, zoneId)
        val categoriesById = categories.associateBy { it.id }
        val usesAreas = space.type == SpaceType.SHARED && query.type == TransactionType.EXPENSE
        val fixedIds = categories.fixedCostCategoryIds()
        val sharedPocket = categories.sharedPocketCategories()
        val saving = categories.savingCategories()
        val isSaving = query.type == TransactionType.TRANSFER
        fun areaOf(tx: TransactionEntity): SpendArea = when {
            sharedPocket.isSpend(tx) -> SpendArea.POCKET
            tx.isFixedCostSpend(fixedIds) -> SpendArea.FIXED
            else -> SpendArea.LIVING
        }
        // 고정비만 볼 때는 '고정비' 하나로 묶지 않고 월세·관리비 같은 항목별로
        val byFixedItem = usesAreas && query.areas == setOf(SpendArea.FIXED)

        // 대분류 자리에 세부 분류가 들어 있어도 그 대분류로 모음
        fun parentIdOf(tx: TransactionEntity): Long {
            if (isSaving) return tx.subCategoryId?.takeIf { it in categoriesById } ?: saving.rootId ?: CategoryAmount.UNCATEGORIZED_ID
            if (byFixedItem) return tx.subCategoryId?.takeIf { it in categoriesById } ?: tx.categoryId
            val category = categoriesById[tx.categoryId] ?: return CategoryAmount.UNCATEGORIZED_ID
            return category.parentId ?: category.id
        }

        val keyword = query.keyword.trim()
        val matching = transactions.filter { tx ->
            !tx.isCanceled && tx.type == query.type && (!usesAreas || areaOf(tx) in query.areas) &&
                (!isSaving || saving.moveOf(tx)?.isDeposit == true) &&
                (keyword.isEmpty() || tx.merchantOrTitle.contains(keyword, ignoreCase = true) || tx.memo.contains(keyword, ignoreCase = true))
        }
        val current = matching
            .filter { it.transactionDate >= range.startMillis && it.transactionDate < range.endExclusiveMillis }
            .sortedWith(compareByDescending<TransactionEntity> { it.transactionDate }.thenByDescending { it.id })
        val previous = matching
            .filter { it.transactionDate >= range.previousStartMillis && it.transactionDate < range.previousEndExclusiveMillis }

        val total = current.sumOf { it.amount }
        val previousByCategory = previous.groupBy(::parentIdOf).mapValues { (_, list) -> list.sumOf { it.amount } }
        val from = minOf(query.fromMonthOffset, query.toMonthOffset)

        fun monthly(list: List<TransactionEntity>) = range.periods.map { period ->
            list.filter { it.transactionDate >= period.startMillis && it.transactionDate < period.endExclusiveMillis }.sumOf { it.amount }
        }

        val categoryAmounts = current.groupBy(::parentIdOf).map { (id, list) ->
            val amount = list.sumOf { it.amount }
            val category = categoriesById[id]
            val name = when {
                category == null -> "미분류"
                (byFixedItem && category.isFixedCostRoot()) || (isSaving && category.isSavingRoot()) -> "그 외"
                else -> category.name
            }
            CategoryAmount(
                categoryId = id,
                name = name,
                emoji = category?.emoji ?: "🏷️",
                amount = amount,
                percent = percentOf(amount, total),
                count = list.size,
                change = amount - (previousByCategory[id] ?: 0L),
                monthlyAmounts = monthly(list),
                area = if (usesAreas) areaOf(list.first()) else null,
                subCategories = if (byFixedItem || isSaving) emptyList() else list
                    .groupBy { it.subCategoryId ?: it.categoryId.takeIf { catId -> catId != id && id != CategoryAmount.UNCATEGORIZED_ID } }
                    .map { (subId, subList) ->
                        val subAmount = subList.sumOf { it.amount }
                        SubCategoryAmount(
                            name = subId?.let { categoriesById[it]?.name } ?: "기타($name)",
                            amount = subAmount,
                            percent = percentOf(subAmount, amount)
                        )
                    }
                    .sortedByDescending { it.amount }
            )
        }.sortedWith(compareByDescending<CategoryAmount> { it.amount }.thenBy { it.categoryId })

        val previousByArea = previous.groupBy(::areaOf).mapValues { (_, list) -> list.sumOf { it.amount } }
        val areaAmounts = if (!usesAreas) emptyList() else {
            current.groupBy(::areaOf).map { (area, list) ->
                val amount = list.sumOf { it.amount }
                AreaAmount(
                    area = area,
                    amount = amount,
                    percent = percentOf(amount, total),
                    change = amount - (previousByArea[area] ?: 0L),
                    monthlyAmounts = monthly(list)
                )
            }.sortedWith(compareByDescending<AreaAmount> { it.amount }.thenBy { it.area })
        }

        return LedgerAnalysis(
            query = query,
            spaceId = space.id,
            startDate = range.periods.first().startDate,
            endDateInclusive = range.periods.last().endDateInclusive,
            totalAmount = total,
            comparison = ComparisonPeriod(
                startDate = range.previousStart,
                endDateInclusive = range.previousEndInclusive,
                amount = previous.sumOf { it.amount },
                hasData = previous.isNotEmpty()
            ),
            months = monthly(current).mapIndexed { index, amount ->
                val period = range.periods[index]
                MonthAmount(
                    monthOffset = from + index,
                    startDate = period.startDate,
                    amount = amount,
                    isInProgress = !today.isBefore(period.startDate) && !today.isAfter(period.endDateInclusive)
                )
            },
            categories = categoryAmounts,
            transactions = current,
            categoryIdByTransaction = current.associate { it.id to parentIdOf(it) },
            areas = areaAmounts
        )
    }

    private fun percentOf(part: Long, whole: Long): Float =
        if (whole > 0L) (part.toDouble() / whole.toDouble() * 100.0).toFloat() else 0f
}

/** 지금 보고 있는 장부에서 [query] 조건의 분석을 구독 (거래나 분류가 바뀌면 다시 계산) */
@OptIn(ExperimentalCoroutinesApi::class)
class ObserveLedgerAnalysisUseCase(
    private val settingsRepository: SettingsRepository,
    private val spaceRepository: LedgerSpaceRepository,
    private val transactionRepository: TransactionRepository,
    private val categoryRepository: CategoryRepository,
    private val calculate: CalculateLedgerAnalysisUseCase
) {
    operator fun invoke(query: Flow<AnalysisQuery>): Flow<LedgerAnalysis> =
        combine(settingsRepository.userSettingsFlow, spaceRepository.observeAllSpaces(), query) { settings, spaces, q ->
            val space = spaces.firstOrNull { it.id == settings.currentSpaceId } ?: spaces.firstOrNull() ?: FALLBACK_SHARED_SPACE
            space to q
        }
            .distinctUntilChanged()
            .flatMapLatest { (space, q) ->
                val today = LocalDate.now()
                val range = AnalysisRange.of(q, space.billingStartDay, today, ZoneId.systemDefault())
                combine(
                    transactionRepository.observeTransactionsInPeriod(space.id, range.previousStartMillis, range.endExclusiveMillis),
                    categoryRepository.observeAllActiveCategories()
                ) { transactions, _ ->
                    calculate(q, space, transactions, categoryRepository.getAllBySpaceIncludingArchived(space.id), today)
                }
            }
}
