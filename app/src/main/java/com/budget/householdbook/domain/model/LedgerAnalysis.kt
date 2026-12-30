package com.budget.householdbook.domain.model

import com.budget.householdbook.data.local.entity.TransactionEntity
import java.time.LocalDate

/** 공통 생활비 지출의 영역 (장부 > 분석의 필터) */
enum class SpendArea(val label: String) { LIVING("생활비"), FIXED("고정비"), POCKET("비상금") }

/**
 * 장부 > 분석에서 고른 조건
 * @property type 이체/제외([TransactionType.TRANSFER])는 저축에 넣은 돈만 봄 (공통 생활비만)
 * @property fromMonthOffset 시작 정산 주기 (0 = 이번 주기, -1 = 지난 주기)
 * @property toMonthOffset 끝 정산 주기 (같으면 한 달 보기)
 * @property areas 볼 영역. 공통 생활비의 지출에만 적용
 * @property keyword 가게 이름·메모에 들어 있는 글자 (비어 있으면 전체)
 */
data class AnalysisQuery(
    val type: TransactionType = TransactionType.EXPENSE,
    val fromMonthOffset: Int = -2,
    val toMonthOffset: Int = 0,
    val keyword: String = "",
    val areas: Set<SpendArea> = SpendArea.entries.toSet()
) {
    val typeName: String get() = type.analysisName
    val isSingleMonth: Boolean get() = fromMonthOffset == toMonthOffset
}

/** 분석에서 부르는 유형 이름 */
val TransactionType.analysisName: String
    get() = if (this == TransactionType.TRANSFER) "저축" else displayName

data class MonthAmount(
    val monthOffset: Int,
    /** 정산 주기 시작일 (이 날짜의 달이 이름이 됨) */
    val startDate: LocalDate,
    val amount: Long,
    /** 아직 끝나지 않은 이번 주기 */
    val isInProgress: Boolean
)

/** 영역 하나의 금액. [monthlyAmounts]는 [LedgerAnalysis.months]와 같은 순서 */
data class AreaAmount(
    val area: SpendArea,
    val amount: Long,
    val percent: Float,
    val change: Long,
    val monthlyAmounts: List<Long>
)

data class SubCategoryAmount(val name: String, val amount: Long, val percent: Float)

data class CategoryAmount(
    /** 분류를 찾을 수 없는 내역은 [UNCATEGORIZED_ID] */
    val categoryId: Long,
    val name: String,
    val emoji: String,
    val amount: Long,
    val percent: Float,
    val count: Int,
    /** 지난 기간보다 늘어난 금액 (줄었으면 음수) */
    val change: Long,
    /** [LedgerAnalysis.months]와 같은 순서의 달마다 금액 */
    val monthlyAmounts: List<Long>,
    val subCategories: List<SubCategoryAmount>,
    /** 공통 생활비 지출일 때만 */
    val area: SpendArea? = null
) {
    companion object {
        const val UNCATEGORIZED_ID = -1L
    }
}

/** 비교한 지난 기간 (이번 주기가 진행 중이면 같은 날짜까지만) */
data class ComparisonPeriod(
    val startDate: LocalDate,
    val endDateInclusive: LocalDate,
    val amount: Long,
    /** 지난 기간에 내역이 하나도 없으면 비교하지 않음 */
    val hasData: Boolean
)

data class LedgerAnalysis(
    val query: AnalysisQuery,
    val spaceId: String,
    val startDate: LocalDate,
    val endDateInclusive: LocalDate,
    val totalAmount: Long,
    val comparison: ComparisonPeriod,
    val months: List<MonthAmount>,
    /** 금액이 큰 순 */
    val categories: List<CategoryAmount>,
    /** 조건에 맞는 내역 (최근 순) */
    val transactions: List<TransactionEntity>,
    /** 거래 id → [CategoryAmount.categoryId] (분류를 고르면 그 내역만 보여주기 위함) */
    val categoryIdByTransaction: Map<Long, Long>,
    /** 고른 영역 중 금액이 있는 것 (금액이 큰 순, 공통 생활비 지출이 아니면 비어 있음) */
    val areas: List<AreaAmount> = emptyList()
) {
    val change: Long get() = totalAmount - comparison.amount
}
