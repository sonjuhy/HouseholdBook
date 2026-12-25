package com.budget.householdbook.domain.model

import com.budget.householdbook.core.database.AppDatabase
import com.budget.householdbook.data.local.entity.CategoryEntity
import com.budget.householdbook.data.local.entity.TransactionEntity
import java.time.LocalDate

/**
 * 고정비: 공통 생활비의 월세·관리비·통신비처럼 정해둔 항목에 쓴 돈
 * - 공용 분류의 '고정비' 대분류 하나와 그 아래 세부 분류(항목)로 저장 → 기존 공용 분류 동기화로 두 사람이 함께 봄
 * - 생활비 예산에서 빼지 않고 쓴 금액만 합산
 */
object FixedCost {
    const val ROOT_NAME = "고정비"

    /** 어느 휴대폰에서 만들어도 같은 값이라 하나로 합쳐짐 */
    val ROOT_REMOTE_ID: String = CategoryRemoteIds.named(AppDatabase.SPACE_ID_SHARED, null, ROOT_NAME)

    /** 자동으로 고를 결제 이름의 최소 길이 (가맹점 학습 규칙과 같음) */
    const val MIN_PAYMENT_NAME_LENGTH = 2

    /** 월별 그래프에 보여줄 달 수 (보고 있는 달 포함) */
    const val TREND_MONTHS = 3
}

/** 고정비 대분류인지 (분류 관리에서 같은 이름으로 직접 만들어 쓰던 대분류도 고정비로 봄) */
fun CategoryEntity.isFixedCostRoot(): Boolean =
    spaceId == AppDatabase.SPACE_ID_SHARED && parentId == null && transactionType == TransactionType.EXPENSE &&
        (remoteId == FixedCost.ROOT_REMOTE_ID || name.trim() == FixedCost.ROOT_NAME)

/** 고정비 대분류와 그 항목들의 분류 id */
fun List<CategoryEntity>.fixedCostCategoryIds(): Set<Long> {
    val rootIds = filter { it.isFixedCostRoot() }.mapTo(mutableSetOf()) { it.id }
    return rootIds + filter { it.parentId in rootIds }.map { it.id }
}

/** 고정비로 쓴 지출인지 ([fixedCostIds]는 [fixedCostCategoryIds]) */
fun TransactionEntity.isFixedCostSpend(fixedCostIds: Set<Long>): Boolean =
    type == TransactionType.EXPENSE && categoryId in fixedCostIds

/** 고정비 항목 하나와 이번 주기에 쓴 금액 */
data class FixedCostItem(
    val category: CategoryEntity,
    val amount: Long = 0L,
    val count: Int = 0,
    /** 이번 주기의 가장 최근 결제일 */
    val lastDate: LocalDate? = null,
    /** 이번 주기에 아직 없을 때, 앞선 달의 마지막 결제가 있던 날 (예: 27) */
    val usualDay: Int? = null,
    /** 이 이름의 결제가 들어오면 이 항목으로 미리 고름 (이 휴대폰에만 저장) */
    val paymentNames: List<String> = emptyList()
)

data class FixedCostSummary(
    val items: List<FixedCostItem> = emptyList(),
    val totalAmount: Long = 0L,
    /** 지운 항목이나 항목 없이 고정비로만 저장한 금액 */
    val otherAmount: Long = 0L,
    /** 보고 있는 달까지 최근 [FixedCost.TREND_MONTHS]개월 */
    val months: List<MonthAmount> = emptyList()
)
