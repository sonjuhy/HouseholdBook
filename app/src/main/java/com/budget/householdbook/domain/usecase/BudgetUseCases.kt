package com.budget.householdbook.domain.usecase

import com.budget.householdbook.core.common.BillingCycleCalculator
import com.budget.householdbook.core.common.BillingPeriod
import com.budget.householdbook.data.local.entity.CategoryEntity
import com.budget.householdbook.data.local.entity.LedgerSpaceEntity
import com.budget.householdbook.data.local.entity.TransactionEntity
import com.budget.householdbook.domain.model.BudgetSummary
import com.budget.householdbook.domain.model.CategorySpendSummary
import com.budget.householdbook.domain.model.TransactionType
import com.budget.householdbook.domain.model.fixedCostCategoryIds
import com.budget.householdbook.domain.model.isFixedCostSpend
import com.budget.householdbook.domain.model.savingCategories
import com.budget.householdbook.domain.model.sharedPocketCategories
import com.budget.householdbook.domain.repository.LedgerSpaceRepository

/**
 * 공간별 전체 목표 금액 및 월 정산 시작 기준일(1일~28일 또는 말일) 변경
 */
class UpdateSpaceBudgetUseCase(private val spaceRepository: LedgerSpaceRepository) {
    suspend operator fun invoke(spaceId: String, targetBudgetAmount: Long, billingStartDay: Int) {
        spaceRepository.updateBudgetAndCycle(
            spaceId = spaceId,
            targetAmount = targetBudgetAmount.coerceAtLeast(0L),
            billingStartDay = BillingCycleCalculator.sanitizeStartDay(billingStartDay)
        )
    }
}

/**
 * 정산 주기 내 확정 거래로 목표 예산 대비 지출 요약을 계산합니다 (순수 함수).
 * - 지출 합계는 취소되지 않은 EXPENSE만 (TRANSFER·미승인 대기 항목 제외)
 * - 고정비와 공용 비상금으로 쓴 돈은 예산에서 빼지 않고 [BudgetSummary.fixedCostAmount], [BudgetSummary.pocketSpentAmount]에 따로 합산
 * - 생활비에서 공용 비상금·저축으로 넣은 돈은 쓸 수 있는 금액에서 뺌 (지출·이체 합계에는 넣지 않음)
 * - 오늘 권장 지출액 = 남은 금액 ÷ 정산일까지 남은 일수
 * - 현재 공간의 지출 상위 카테고리별 비중과 세부 카테고리 내역 (지출 큰 순)
 */
class CalculateBudgetSummaryUseCase {
    operator fun invoke(
        space: LedgerSpaceEntity,
        period: BillingPeriod,
        transactions: List<TransactionEntity>,
        allCategories: List<CategoryEntity>,
        /** 이번 주기에 개인 용돈에서 내 비상금으로 옮긴 금액 (음수면 비상금에서 받은 돈) */
        movedToPersonalPocket: Long = 0L
    ): BudgetSummary {
        val activeTxs = transactions.filter { !it.isCanceled }
        val fixedCostIds = allCategories.fixedCostCategoryIds()
        val sharedPocket = allCategories.sharedPocketCategories()
        val saving = allCategories.savingCategories()
        val (pocketTxs, ledgerTxs) = activeTxs
            .filter { it.type == TransactionType.EXPENSE }
            .partition { sharedPocket.isSpend(it) }
        val (fixedCostTxs, expenseTxs) = ledgerTxs.partition { it.isFixedCostSpend(fixedCostIds) }
        val movedToPocket = movedToPersonalPocket + activeTxs.sumOf { sharedPocket.movedFromLiving(it) }
        val movedToSaving = activeTxs.sumOf { saving.movedFromLiving(it) }
        val spent = expenseTxs.sumOf { it.amount }
        val income = activeTxs.filter { it.type == TransactionType.INCOME }.sumOf { it.amount }
        val transfer = activeTxs
            .filter { it.type == TransactionType.TRANSFER && sharedPocket.moveOf(it) == null && saving.moveOf(it) == null }
            .sumOf { it.amount }

        // 이번 주기에 들어온 수입만큼 쓸 수 있는 돈이 늘어남 (이체·제외는 영향 없음)
        // 비상금·저축으로 옮긴 돈은 지출이 아니라 쓸 수 있는 금액에서 뺌
        val available = space.targetBudgetAmount + income - movedToPocket - movedToSaving
        val remaining = available - spent
        val usageRatio = when {
            available > 0L -> spent.toFloat() / available.toFloat()
            // 예산을 모두 비상금·저축으로 옮긴 뒤 쓴 경우
            movedToPocket + movedToSaving > 0L && spent > 0L -> 1f
            else -> 0f
        }
        val dailyRecommended = if (remaining > 0L && period.remainingDays > 0) {
            remaining / period.remainingDays
        } else {
            0L
        }

        val catMap = allCategories.associateBy { it.id }
        val summaries = allCategories
            .filter { it.spaceId == space.id && it.parentId == null && it.transactionType == TransactionType.EXPENSE }
            .mapNotNull { parent ->
                val parentTxs = expenseTxs.filter { it.categoryId == parent.id }
                val sum = parentTxs.sumOf { it.amount }
                if (sum <= 0L) return@mapNotNull null
                val pct = if (spent > 0L) (sum.toFloat() / spent.toFloat()) * 100f else 0f
                val subBreakdown = parentTxs
                    .groupBy { it.subCategoryId }
                    .map { (subId, list) ->
                        val subName = subId?.let { catMap[it]?.name } ?: "기타(${parent.name})"
                        subName to list.sumOf { it.amount }
                    }
                    .sortedByDescending { it.second }
                CategorySpendSummary(
                    parentCategory = parent,
                    totalSpent = sum,
                    percentageOfTotal = pct,
                    subBreakdown = subBreakdown
                )
            }
            .sortedByDescending { it.totalSpent }

        return BudgetSummary(
            totalSpentAmount = spent,
            fixedCostAmount = fixedCostTxs.sumOf { it.amount },
            pocketSpentAmount = pocketTxs.sumOf { it.amount },
            totalIncomeAmount = income,
            totalTransferAmount = transfer,
            movedToPocketAmount = movedToPocket,
            movedToSavingAmount = movedToSaving,
            availableBudgetAmount = available,
            remainingBudgetAmount = remaining,
            budgetUsageRatio = usageRatio,
            recommendedDailyBudget = dailyRecommended,
            categorySpendSummaries = summaries
        )
    }
}
