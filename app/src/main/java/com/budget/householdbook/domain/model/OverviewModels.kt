package com.budget.householdbook.domain.model

import com.budget.householdbook.core.common.BillingPeriod
import com.budget.householdbook.core.database.AppDatabase
import com.budget.householdbook.core.datastore.AppUserSettings
import com.budget.householdbook.data.local.entity.CategoryEntity
import com.budget.householdbook.data.local.entity.IgnoredKeywordEntity
import com.budget.householdbook.data.local.entity.LedgerSpaceEntity
import com.budget.householdbook.data.local.entity.MealSavingLogEntity
import com.budget.householdbook.data.local.entity.PendingTransactionEntity
import com.budget.householdbook.data.local.entity.PocketEntryEntity
import com.budget.householdbook.data.local.entity.TransactionEntity

/**
 * 공간 목록이 아직 비어 있을 때(최초 실행 직후) 사용하는 기본 공통 생활비 공간
 */
val FALLBACK_SHARED_SPACE = LedgerSpaceEntity(
    id = AppDatabase.SPACE_ID_SHARED,
    name = "우리집 공통 생활비",
    type = SpaceType.SHARED,
    billingStartDay = 1,
    targetBudgetAmount = 1_500_000L
)

/**
 * 상위 카테고리와 그에 속한 세부 카테고리 묶음
 */
data class CategoryGroup(
    val parent: CategoryEntity,
    val subCategories: List<CategoryEntity>
)

/** 한 공간의 분류만 대분류 → 세부 분류로 묶음 (공용·개인 분류는 서로 섞이지 않음) */
fun List<CategoryEntity>.groupedForSpace(spaceId: String): List<CategoryGroup> {
    val spaceCats = filter { it.spaceId == spaceId && !it.isArchived }
        .sortedWith(compareBy({ it.sortOrder }, { it.id }))
    return spaceCats.filter { it.parentId == null }.map { parent ->
        CategoryGroup(parent = parent, subCategories = spaceCats.filter { it.parentId == parent.id })
    }
}

/**
 * 상위 카테고리별 지출 합계 및 세부 카테고리 내역 요약
 */
data class CategorySpendSummary(
    val parentCategory: CategoryEntity,
    val totalSpent: Long,
    val percentageOfTotal: Float,
    val subBreakdown: List<Pair<String, Long>>
)

/**
 * 정산 주기 기준 목표 예산 대비 지출 요약 (대시보드 핵심 지표)
 * - 쓸 수 있는 금액 = 목표 예산 + 이번 주기 수입 - 비상금·저축으로 옮긴 금액, 남은 예산 = 쓸 수 있는 금액 - 지출
 */
data class BudgetSummary(
    /** 예산에서 빼는 지출 (고정비·공용 비상금 제외) */
    val totalSpentAmount: Long = 0L,
    /** 고정비로 쓴 금액 (공통 생활비만, 예산에서 빼지 않음) */
    val fixedCostAmount: Long = 0L,
    /** 공용 비상금으로 쓴 금액 (공통 생활비만, 예산에서 빼지 않음) */
    val pocketSpentAmount: Long = 0L,
    val totalIncomeAmount: Long = 0L,
    val totalTransferAmount: Long = 0L,
    /** 비상금으로 옮긴 금액 (용돈 → 내 비상금, 생활비 → 공용 비상금. 음수면 비상금에서 받은 돈이 더 많음) */
    val movedToPocketAmount: Long = 0L,
    /** 생활비에서 저축으로 옮긴 금액 (공통 생활비만. 음수면 저축에서 받은 돈이 더 많음) */
    val movedToSavingAmount: Long = 0L,
    /** 목표 예산 + 수입 - 비상금·저축으로 옮긴 금액 */
    val availableBudgetAmount: Long = 0L,
    val remainingBudgetAmount: Long = 0L,
    val budgetUsageRatio: Float = 0f,
    val recommendedDailyBudget: Long = 0L,
    val categorySpendSummaries: List<CategorySpendSummary> = emptyList()
)

/**
 * 현재 공간·정산 주기 기준으로 화면에 필요한 모든 데이터를 묶은 스냅샷
 */
data class HouseholdOverview(
    val settings: AppUserSettings,
    val spaces: List<LedgerSpaceEntity>,
    val currentSpace: LedgerSpaceEntity,
    val monthOffset: Int,
    val billingPeriod: BillingPeriod,
    val allCategories: List<CategoryEntity>,
    val currentSpaceCategoryGroups: List<CategoryGroup>,
    /** 공간 id → 그 공간의 분류 (설정에서 공용·개인 분류를 따로 관리) */
    val categoryGroupsBySpace: Map<String, List<CategoryGroup>>,
    val pendingQueue: List<PendingTransactionEntity>,
    val transactions: List<TransactionEntity>,
    val mealLogs: List<MealSavingLogEntity>,
    val ignoredKeywords: List<IgnoredKeywordEntity>,
    val syncStatusMessage: String,
    val budget: BudgetSummary,
    /** 고정비 항목별 금액 (공통 생활비를 볼 때만 채움) */
    val fixedCost: FixedCostSummary,
    /** 공용 비상금 (공통 생활비를 볼 때만 채움) */
    val sharedPocket: SharedPocketSummary,
    /** 저축 (공통 생활비를 볼 때만 채움) */
    val saving: SavingSummary,
    /** 내 비상금 기록 (최근 순, 월과 상관없이 전체) */
    val pocketEntries: List<PocketEntryEntity>,
    val totalMealCount: Int,
    val totalMealSavedAmount: Long
)

/**
 * 대기 큐 일괄 승인 결과
 * @property processedCount 이번에 저장(또는 취소 반영)한 건수
 * @property remainingCount 직접 확인이 필요해 대기 목록에 남은 건수 (원본을 못 찾은 취소 알림 등)
 */
data class BulkApprovalResult(
    val processedCount: Int,
    val remainingCount: Int
)
