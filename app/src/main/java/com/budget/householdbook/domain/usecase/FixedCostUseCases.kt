package com.budget.householdbook.domain.usecase

import com.budget.householdbook.core.common.BillingPeriod
import com.budget.householdbook.core.database.AppDatabase
import com.budget.householdbook.data.local.entity.CategoryEntity
import com.budget.householdbook.data.local.entity.MerchantCategoryRuleEntity
import com.budget.householdbook.data.local.entity.TransactionEntity
import com.budget.householdbook.domain.model.FixedCost
import com.budget.householdbook.domain.model.FixedCostItem
import com.budget.householdbook.domain.model.FixedCostSummary
import com.budget.householdbook.domain.model.MAX_CATEGORY_NAME_LENGTH
import com.budget.householdbook.domain.model.MonthAmount
import com.budget.householdbook.domain.model.SyncStatus
import com.budget.householdbook.domain.model.TransactionType
import com.budget.householdbook.domain.model.fixedCostCategoryIds
import com.budget.householdbook.domain.model.isFixedCostRoot
import com.budget.householdbook.domain.model.isFixedCostSpend
import com.budget.householdbook.domain.repository.AutomationRuleRepository
import com.budget.householdbook.domain.repository.CategoryRepository
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** [item]으로 미리 고르도록 적어둔 결제 이름 (적은 순서) */
internal fun List<MerchantCategoryRuleEntity>.paymentNamesOf(item: CategoryEntity): List<String> =
    filter { it.targetSpaceId == AppDatabase.SPACE_ID_SHARED && it.subCategoryId == item.id }
        .sortedBy { it.id }
        .map { it.merchantKeyword }

/**
 * 고정비 항목별로 쓴 금액과 월별 합계 (순수 함수)
 * @param periods 오래된 달부터, 마지막이 보고 있는 달
 * @param lastMonthOffset 보고 있는 달의 월 이동 값 (0 = 이번 주기)
 * @param transactions [periods] 전체 기간의 공통 생활비 거래
 */
class CalculateFixedCostUseCase {
    operator fun invoke(
        periods: List<BillingPeriod>,
        lastMonthOffset: Int,
        transactions: List<TransactionEntity>,
        categories: List<CategoryEntity>,
        merchantRules: List<MerchantCategoryRuleEntity>,
        today: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): FixedCostSummary {
        val rootIds = categories.filter { it.isFixedCostRoot() }.map { it.id }.toSet()
        if (rootIds.isEmpty() || periods.isEmpty()) return FixedCostSummary()

        val fixedIds = categories.fixedCostCategoryIds()
        val fixedTxs = transactions.filter { !it.isCanceled && it.isFixedCostSpend(fixedIds) }
        // 대분류 자리에 항목이 들어 있어도 그 항목으로 모음
        fun itemIdOf(tx: TransactionEntity): Long? = tx.subCategoryId ?: tx.categoryId.takeIf { it !in rootIds }
        fun dateOf(tx: TransactionEntity) = Instant.ofEpochMilli(tx.transactionDate).atZone(zoneId).toLocalDate()
        fun inPeriod(period: BillingPeriod) =
            fixedTxs.filter { it.transactionDate >= period.startMillis && it.transactionDate < period.endExclusiveMillis }

        val shown = periods.last()
        val current = inPeriod(shown)
        val before = fixedTxs.filter { it.transactionDate < shown.startMillis }

        val items = categories.filter { it.parentId in rootIds }.map { category ->
            val spent = current.filter { itemIdOf(it) == category.id }
            FixedCostItem(
                category = category,
                amount = spent.sumOf { it.amount },
                count = spent.size,
                lastDate = spent.maxOfOrNull { it.transactionDate }?.let { millis ->
                    Instant.ofEpochMilli(millis).atZone(zoneId).toLocalDate()
                },
                usualDay = if (spent.isNotEmpty()) null else {
                    before.filter { itemIdOf(it) == category.id }.maxByOrNull { it.transactionDate }?.let { dateOf(it).dayOfMonth }
                },
                paymentNames = merchantRules.paymentNamesOf(category)
            )
        }
        val total = current.sumOf { it.amount }

        return FixedCostSummary(
            items = items,
            totalAmount = total,
            otherAmount = total - items.sumOf { it.amount },
            months = periods.mapIndexed { index, period ->
                MonthAmount(
                    monthOffset = lastMonthOffset - (periods.size - 1 - index),
                    startDate = period.startDate,
                    amount = inPeriod(period).sumOf { it.amount },
                    isInProgress = !today.isBefore(period.startDate) && !today.isAfter(period.endDateInclusive)
                )
            }
        )
    }
}

/** 항목을 직접 정해 두 사람이 함께 쓰는 영역 */
enum class SharedItemKind(val label: String) { FIXED("고정비"), SAVING("저축") }

enum class SaveSharedItemResult { SAVED, BLANK_NAME, DUPLICATE_NAME, NOT_FOUND }

/**
 * 고정비·저축 항목 추가·수정
 * - 처음 추가할 때 그 영역의 대분류를 만듦 (지워져 있었으면 되살림)
 * - 결제 이름은 가맹점 학습 규칙으로 저장해, 그 결제가 들어오면 이 항목으로 미리 고름
 */
class SaveSharedItemUseCase(
    private val categoryRepository: CategoryRepository,
    private val ruleRepository: AutomationRuleRepository,
    private val addCategory: AddCategoryUseCase,
    private val updateCategory: UpdateCategoryUseCase
) {
    suspend operator fun invoke(
        itemId: Long?,
        name: String,
        emoji: String,
        paymentNames: List<String>,
        nowMillis: Long = System.currentTimeMillis(),
        kind: SharedItemKind = SharedItemKind.FIXED
    ): SaveSharedItemResult {
        val cleanName = name.trim().take(MAX_CATEGORY_NAME_LENGTH)
        if (cleanName.isBlank()) return SaveSharedItemResult.BLANK_NAME

        val item = if (itemId == null) {
            val root = when (kind) {
                SharedItemKind.FIXED -> ensureFixedCostRoot(nowMillis)
                SharedItemKind.SAVING -> categoryRepository.ensureSavingRoot(nowMillis)
            }
            when (addCategory(root.spaceId, root.id, root.transactionType, cleanName, emoji, root.colorHex, nowMillis)) {
                AddCategoryResult.ADDED -> Unit
                AddCategoryResult.DUPLICATE_NAME -> return SaveSharedItemResult.DUPLICATE_NAME
                AddCategoryResult.BLANK_NAME -> return SaveSharedItemResult.BLANK_NAME
                AddCategoryResult.PARENT_NOT_FOUND -> return SaveSharedItemResult.NOT_FOUND
            }
            sharedCategories().first { it.parentId == root.id && it.name == cleanName }
        } else {
            val shared = sharedCategories()
            val existing = shared.firstOrNull { it.id == itemId } ?: return SaveSharedItemResult.NOT_FOUND
            if (shared.any { it.id != itemId && it.parentId == existing.parentId && it.name.equals(cleanName, ignoreCase = true) }) {
                return SaveSharedItemResult.DUPLICATE_NAME
            }
            val updated = existing.copy(name = cleanName, emoji = emoji.trim().ifBlank { existing.emoji })
            if (updated != existing) updateCategory(updated, nowMillis)
            updated
        }

        savePaymentNames(item, paymentNames)
        return SaveSharedItemResult.SAVED
    }

    private suspend fun savePaymentNames(item: CategoryEntity, paymentNames: List<String>) {
        val wanted = paymentNames.map { it.trim() }
            .filter { it.length >= FixedCost.MIN_PAYMENT_NAME_LENGTH }
            .distinct()
        val current = ruleRepository.getAllMerchantRules().filter { it.subCategoryId == item.id }
        current.filter { it.merchantKeyword !in wanted }.forEach { ruleRepository.deleteMerchantRule(it.id) }
        val known = current.map { it.merchantKeyword }
        wanted.filter { it !in known }.forEach { keyword ->
            ruleRepository.upsertMerchantRule(
                MerchantCategoryRuleEntity(
                    merchantKeyword = keyword,
                    targetSpaceId = item.spaceId,
                    categoryId = requireNotNull(item.parentId),
                    subCategoryId = item.id
                )
            )
        }
    }

    private suspend fun ensureFixedCostRoot(nowMillis: Long): CategoryEntity {
        val shared = sharedCategories()
        val roots = shared.filter { it.isFixedCostRoot() }
        (roots.firstOrNull { it.remoteId == FixedCost.ROOT_REMOTE_ID } ?: roots.firstOrNull())?.let { return it }

        val archived = categoryRepository.getByRemoteId(FixedCost.ROOT_REMOTE_ID)
        if (archived != null) {
            val restored = archived.copy(
                name = FixedCost.ROOT_NAME,
                isArchived = false,
                syncStatus = SyncStatus.PENDING_UPLOAD,
                updatedAt = nowMillis
            )
            categoryRepository.updateCategory(restored)
            return restored
        }
        val root = CategoryEntity(
            spaceId = AppDatabase.SPACE_ID_SHARED,
            transactionType = TransactionType.EXPENSE,
            name = FixedCost.ROOT_NAME,
            emoji = "📌",
            colorHex = "#F47230",
            sortOrder = (shared.filter { it.parentId == null }.maxOfOrNull { it.sortOrder } ?: 0) + 1,
            syncStatus = SyncStatus.PENDING_UPLOAD,
            remoteId = FixedCost.ROOT_REMOTE_ID,
            updatedAt = nowMillis
        )
        return root.copy(id = categoryRepository.insertCategory(root))
    }

    private suspend fun sharedCategories() = categoryRepository.getCategoriesBySpaceOnce(AppDatabase.SPACE_ID_SHARED)
}

/** 고정비·저축 항목 삭제: 이미 저장한 금액은 '그 외'로 남고, 결제 이름은 더 이상 이 항목으로 고르지 않음 */
class DeleteSharedItemUseCase(
    private val ruleRepository: AutomationRuleRepository,
    private val deleteCategory: DeleteCategoryUseCase
) {
    suspend operator fun invoke(itemId: Long) {
        ruleRepository.getAllMerchantRules()
            .filter { it.subCategoryId == itemId }
            .forEach { ruleRepository.deleteMerchantRule(it.id) }
        deleteCategory(itemId)
    }
}
