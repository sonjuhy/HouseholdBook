package com.budget.householdbook.domain.usecase

import com.budget.householdbook.core.common.BillingPeriod
import com.budget.householdbook.core.common.CurrencyAndDateFormatter
import com.budget.householdbook.core.database.AppDatabase
import com.budget.householdbook.data.local.entity.CategoryEntity
import com.budget.householdbook.data.local.entity.MerchantCategoryRuleEntity
import com.budget.householdbook.data.local.entity.TransactionEntity
import com.budget.householdbook.domain.model.Saving
import com.budget.householdbook.domain.model.SavingEntry
import com.budget.householdbook.domain.model.SavingItem
import com.budget.householdbook.domain.model.SavingMove
import com.budget.householdbook.domain.model.SavingSummary
import com.budget.householdbook.domain.model.SyncStatus
import com.budget.householdbook.domain.model.TransactionType
import com.budget.householdbook.domain.model.isSavingRoot
import com.budget.householdbook.domain.model.savingCategories
import com.budget.householdbook.domain.model.savingItems
import com.budget.householdbook.domain.repository.CategoryRepository
import com.budget.householdbook.domain.repository.SettingsRepository
import com.budget.householdbook.domain.repository.TransactionRepository
import kotlinx.coroutines.flow.first
import java.util.UUID

/**
 * 저축 항목별로 쌓인 금액과 [period] 동안 넣고 꺼낸 돈 (순수 함수)
 * @param transactions 저축 분류의 거래 전체 (달과 상관없이)
 */
internal fun summarizeSaving(
    transactions: List<TransactionEntity>,
    categories: List<CategoryEntity>,
    merchantRules: List<MerchantCategoryRuleEntity>,
    period: BillingPeriod
): SavingSummary {
    val saving = categories.savingCategories()
    val records = transactions
        .filter { !it.isCanceled && saving.moveOf(it) != null }
        .sortedWith(compareByDescending<TransactionEntity> { it.transactionDate }.thenByDescending { it.id })
    val inPeriod = records.filter { it.transactionDate >= period.startMillis && it.transactionDate < period.endExclusiveMillis }
    val deposits = inPeriod.filter { saving.balanceChange(it) > 0L }

    fun balanceOf(itemId: Long?) = records.filter { saving.itemIdOf(it) == itemId }.sumOf { saving.balanceChange(it) }
    fun depositedOf(itemId: Long?) = deposits.filter { saving.itemIdOf(it) == itemId }.sumOf { it.amount }

    return SavingSummary(
        totalBalance = records.sumOf { saving.balanceChange(it) },
        depositedInPeriod = deposits.sumOf { it.amount },
        withdrawnInPeriod = inPeriod.filter { saving.balanceChange(it) < 0L }.sumOf { it.amount },
        items = categories.savingItems().map { category ->
            SavingItem(
                category = category,
                balance = balanceOf(category.id),
                depositedInPeriod = depositedOf(category.id),
                paymentNames = merchantRules.paymentNamesOf(category)
            )
        },
        otherBalance = balanceOf(null),
        otherDepositedInPeriod = depositedOf(null),
        entries = records.map { tx ->
            SavingEntry(
                id = tx.id,
                move = requireNotNull(saving.moveOf(tx)),
                itemId = saving.itemIdOf(tx),
                amount = tx.amount,
                title = tx.merchantOrTitle,
                occurredAt = tx.transactionDate,
                authorName = tx.authorName,
                isFromQueue = tx.originQueueId != null
            )
        }
    )
}

/**
 * 분류를 저축으로 고른 지출은 쓴 돈이 아니라 모은 돈이므로 이체/제외로 저장
 * (대기내역·직접 입력·수정·분할에서 함께 씀)
 */
internal suspend fun CategoryRepository.typeToSave(type: TransactionType, categoryId: Long): TransactionType =
    if (type == TransactionType.EXPENSE && getById(categoryId)?.isSavingRoot() == true) TransactionType.TRANSFER else type

/**
 * 저축 넣기·꺼내기 (직접 입력·수정). 삭제는 [DeleteTransactionUseCase]
 * - 처음 저장할 때 전용 공용 분류를 만듦
 * - 꺼낼 때는 그 항목에 모은 돈보다 많이 꺼낼 수 없음 (수정이면 고치기 전 기록을 뺀 금액 기준)
 */
class SaveSavingEntryUseCase(
    private val categoryRepository: CategoryRepository,
    private val transactionRepository: TransactionRepository,
    private val settingsRepository: SettingsRepository,
    private val syncSharedChanges: SyncSharedChangesUseCase
) {
    /**
     * @param id 0이면 새 기록, 아니면 그 거래를 수정
     * @param itemId 저축 항목 (null이면 '그 외')
     */
    suspend operator fun invoke(
        id: Long,
        move: SavingMove,
        itemId: Long?,
        amount: Long,
        title: String,
        occurredAt: Long,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        require(amount > 0L) { "금액을 입력해 주세요." }
        val existing = if (id == 0L) null else {
            requireNotNull(transactionRepository.getById(id)?.takeIf { it.syncStatus != SyncStatus.PENDING_DELETE }) {
                "이미 삭제된 기록이에요."
            }
        }
        val rootId = categoryRepository.ensureSavingRoot(nowMillis).id
        val moveIds = SavingMove.entries.associateWith { entry ->
            if (entry.categoryName == null) rootId else {
                categoryRepository.ensureSharedCategory(
                    parentId = rootId, remoteId = entry.remoteId, name = entry.categoryName, emoji = entry.emoji,
                    colorHex = SAVING_COLOR_HEX, type = TransactionType.TRANSFER, order = MOVE_SORT_ORDER + entry.ordinal, nowMillis = nowMillis
                ).id
            }
        }

        val categories = categoryRepository.getCategoriesBySpaceOnce(AppDatabase.SPACE_ID_SHARED)
        val saving = categories.savingCategories()
        val item = categories.savingItems().firstOrNull { it.id == itemId }
        require(itemId == null || item != null) { "저축 항목을 찾을 수 없어요. 다시 골라 주세요." }
        if (!move.isDeposit) {
            val available = transactionRepository.observeTransactionsInCategories(AppDatabase.SPACE_ID_SHARED, saving.moveIds).first()
                .filter { it.id != id && !it.isCanceled && saving.itemIdOf(it) == itemId }
                .sumOf { saving.balanceChange(it) }
            require(amount <= available) {
                "${item?.name ?: "그 외"}에 모은 돈(${CurrencyAndDateFormatter.formatWon(available)})보다 많이 꺼낼 수 없어요."
            }
        }

        val isShared = syncSharedChanges.isSharedSyncActive(AppDatabase.SPACE_ID_SHARED)
        val base = existing ?: TransactionEntity(
            remoteId = UUID.randomUUID().toString(),
            spaceId = AppDatabase.SPACE_ID_SHARED,
            type = TransactionType.TRANSFER,
            amount = amount,
            categoryId = rootId,
            merchantOrTitle = "",
            authorName = settingsRepository.userSettingsFlow.first().displayName,
            transactionDate = occurredAt
        )
        // 지운 항목의 기록을 항목 그대로 두고 고치면 원래 항목 이름이 장부에 계속 보이도록 남겨 둠
        val keepsDeletedItem = itemId == null && existing != null && saving.itemIdOf(existing) == null
        transactionRepository.insertTransaction(
            base.copy(
                type = TransactionType.TRANSFER,
                amount = amount,
                categoryId = moveIds.getValue(move),
                subCategoryId = if (keepsDeletedItem) existing?.subCategoryId else itemId,
                merchantOrTitle = title.trim().ifBlank {
                    (item?.let { "${it.name} " } ?: "저축 ") + if (move.isDeposit) "넣기" else "꺼내기"
                },
                transactionDate = occurredAt,
                updatedAt = nowMillis,
                syncStatus = if (isShared) SyncStatus.PENDING_UPLOAD else base.syncStatus
            )
        )
        if (isShared) syncSharedChanges()
    }

    private companion object {
        /** 항목보다 뒤에 */
        const val MOVE_SORT_ORDER = 1_000
    }
}

private const val SAVING_COLOR_HEX = "#8E5BD9"

/** 저축 대분류. 없으면 만들고 지워져 있었으면 되살림 */
internal suspend fun CategoryRepository.ensureSavingRoot(nowMillis: Long): CategoryEntity = ensureSharedCategory(
    parentId = null, remoteId = Saving.ROOT_REMOTE_ID, name = Saving.ROOT_NAME, emoji = "🏦",
    // 지출·수입의 기본 분류로 저절로 골라지지 않도록 이체/제외 분류로 만듦
    colorHex = SAVING_COLOR_HEX, type = TransactionType.TRANSFER, order = 0, nowMillis = nowMillis
)

/**
 * 앱이 관리하는 공용 분류를 찾고, 없으면 만들고, 지워져 있었으면 되살림
 * @param order 세부 분류의 순서. 대분류는 다른 분류를 고르는 데 방해되지 않도록 항상 맨 뒤에
 */
internal suspend fun CategoryRepository.ensureSharedCategory(
    parentId: Long?,
    remoteId: String,
    name: String,
    emoji: String,
    colorHex: String,
    type: TransactionType,
    order: Int,
    nowMillis: Long
): CategoryEntity {
    getByRemoteId(remoteId)?.let { existing ->
        if (!existing.isArchived) return existing
        return existing.copy(isArchived = false, syncStatus = SyncStatus.PENDING_UPLOAD, updatedAt = nowMillis)
            .also { updateCategory(it) }
    }
    val category = CategoryEntity(
        spaceId = AppDatabase.SPACE_ID_SHARED,
        parentId = parentId,
        transactionType = type,
        name = name,
        emoji = emoji,
        colorHex = colorHex,
        sortOrder = if (parentId != null) order else {
            (getCategoriesBySpaceOnce(AppDatabase.SPACE_ID_SHARED).filter { it.parentId == null }.maxOfOrNull { it.sortOrder } ?: 0) + 1
        },
        syncStatus = SyncStatus.PENDING_UPLOAD,
        remoteId = remoteId,
        updatedAt = nowMillis
    )
    return category.copy(id = insertCategory(category))
}
