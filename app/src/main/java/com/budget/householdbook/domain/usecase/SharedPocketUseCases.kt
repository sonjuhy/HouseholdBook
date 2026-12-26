package com.budget.householdbook.domain.usecase

import com.budget.householdbook.core.common.BillingPeriod
import com.budget.householdbook.core.common.CurrencyAndDateFormatter
import com.budget.householdbook.core.database.AppDatabase
import com.budget.householdbook.data.local.entity.CategoryEntity
import com.budget.householdbook.data.local.entity.PocketEntryEntity
import com.budget.householdbook.data.local.entity.TransactionEntity
import com.budget.householdbook.domain.model.PocketDirection
import com.budget.householdbook.domain.model.SharedPocket
import com.budget.householdbook.domain.model.SharedPocketEntry
import com.budget.householdbook.domain.model.SharedPocketMove
import com.budget.householdbook.domain.model.SharedPocketSummary
import com.budget.householdbook.domain.model.SyncStatus
import com.budget.householdbook.domain.model.TransactionType
import com.budget.householdbook.domain.model.sharedPocketCategories
import com.budget.householdbook.domain.repository.CategoryRepository
import com.budget.householdbook.domain.repository.SettingsRepository
import com.budget.householdbook.domain.repository.TransactionRepository
import kotlinx.coroutines.flow.first
import java.util.UUID

/**
 * 공용 비상금 잔액과 [period] 동안 넣고 쓴 돈 (순수 함수)
 * @param transactions 공용 비상금 분류의 거래 전체 (달과 상관없이)
 */
internal fun summarizeSharedPocket(
    transactions: List<TransactionEntity>,
    categories: List<CategoryEntity>,
    period: BillingPeriod
): SharedPocketSummary {
    val pocket = categories.sharedPocketCategories()
    val records = transactions
        .filter { !it.isCanceled && pocket.balanceChange(it) != null }
        .sortedWith(compareByDescending<TransactionEntity> { it.transactionDate }.thenByDescending { it.id })
    val inPeriod = records.filter { it.transactionDate >= period.startMillis && it.transactionDate < period.endExclusiveMillis }

    return SharedPocketSummary(
        balance = records.sumOf { pocket.balanceChange(it) ?: 0L },
        depositedInPeriod = inPeriod
            .filter { pocket.moveOf(it) == SharedPocketMove.FROM_LIVING || pocket.moveOf(it) == SharedPocketMove.FROM_OUTSIDE }
            .sumOf { it.amount },
        spentInPeriod = inPeriod.filter { pocket.isSpend(it) }.sumOf { it.amount },
        movedToLivingInPeriod = inPeriod.filter { pocket.moveOf(it) == SharedPocketMove.TO_LIVING }.sumOf { it.amount },
        entries = records.map { tx ->
            SharedPocketEntry(
                entry = PocketEntryEntity(
                    id = tx.id,
                    direction = if ((pocket.balanceChange(tx) ?: 0L) > 0L) PocketDirection.DEPOSIT else PocketDirection.WITHDRAW,
                    amount = tx.amount,
                    linkedToPersonal = pocket.movedFromLiving(tx) != 0L,
                    title = tx.merchantOrTitle,
                    memo = tx.memo,
                    originQueueId = tx.originQueueId,
                    occurredAt = tx.transactionDate
                ),
                authorName = tx.authorName
            )
        }
    )
}

/**
 * 공용 비상금 넣기·꺼내기 (직접 입력·수정). 삭제는 [DeleteTransactionUseCase]
 * - 처음 저장할 때 전용 공용 분류를 만듦
 * - 꺼낼 때는 잔액보다 많이 꺼낼 수 없음 (수정이면 고치기 전 기록을 뺀 잔액 기준)
 */
class SaveSharedPocketEntryUseCase(
    private val categoryRepository: CategoryRepository,
    private val transactionRepository: TransactionRepository,
    private val settingsRepository: SettingsRepository,
    private val syncSharedChanges: SyncSharedChangesUseCase
) {
    /**
     * @param id 0이면 새 기록, 아니면 그 거래를 수정
     * @param linkedToLiving 생활비의 남은 예산에서 넣거나, 생활비로 옮기는 돈인지
     */
    suspend operator fun invoke(
        id: Long,
        direction: PocketDirection,
        amount: Long,
        linkedToLiving: Boolean,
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
        val rootId = ensureCategory(null, SharedPocket.ROOT_REMOTE_ID, SharedPocket.ROOT_NAME, "🐷", TransactionType.EXPENSE, 0, nowMillis)
        val moveIds = SharedPocketMove.entries.associateWith { move ->
            ensureCategory(rootId, move.remoteId, move.categoryName, move.emoji, TransactionType.TRANSFER, move.ordinal + 1, nowMillis)
        }

        if (direction == PocketDirection.WITHDRAW) {
            val pocket = sharedCategories().sharedPocketCategories()
            val available = transactionRepository.observeTransactionsInCategory(AppDatabase.SPACE_ID_SHARED, rootId).first()
                .filter { it.id != id && !it.isCanceled }
                .sumOf { pocket.balanceChange(it) ?: 0L }
            require(amount <= available) {
                "비상금 잔액(${CurrencyAndDateFormatter.formatWon(available)})보다 많이 꺼낼 수 없어요."
            }
        }

        val move = when {
            direction == PocketDirection.DEPOSIT -> if (linkedToLiving) SharedPocketMove.FROM_LIVING else SharedPocketMove.FROM_OUTSIDE
            linkedToLiving -> SharedPocketMove.TO_LIVING
            else -> null
        }
        val isShared = syncSharedChanges.isSharedSyncActive(AppDatabase.SPACE_ID_SHARED)
        val base = existing ?: TransactionEntity(
            remoteId = UUID.randomUUID().toString(),
            spaceId = AppDatabase.SPACE_ID_SHARED,
            type = TransactionType.EXPENSE,
            amount = amount,
            categoryId = rootId,
            merchantOrTitle = "",
            authorName = settingsRepository.userSettingsFlow.first().displayName,
            transactionDate = occurredAt
        )
        transactionRepository.insertTransaction(
            base.copy(
                type = if (move == null) TransactionType.EXPENSE else TransactionType.TRANSFER,
                amount = amount,
                categoryId = rootId,
                subCategoryId = move?.let { moveIds.getValue(it) },
                merchantOrTitle = title.trim().ifBlank {
                    when {
                        direction == PocketDirection.DEPOSIT -> "비상금 넣기"
                        linkedToLiving -> "생활비로 옮기기"
                        else -> "비상금 쓰기"
                    }
                },
                transactionDate = occurredAt,
                updatedAt = nowMillis,
                syncStatus = if (isShared) SyncStatus.PENDING_UPLOAD else base.syncStatus
            )
        )
        if (isShared) syncSharedChanges()
    }

    private suspend fun ensureCategory(
        parentId: Long?,
        remoteId: String,
        name: String,
        emoji: String,
        type: TransactionType,
        order: Int,
        nowMillis: Long
    ): Long {
        val existing = categoryRepository.getByRemoteId(remoteId)
        if (existing != null) {
            if (existing.isArchived) {
                categoryRepository.updateCategory(
                    existing.copy(isArchived = false, syncStatus = SyncStatus.PENDING_UPLOAD, updatedAt = nowMillis)
                )
            }
            return existing.id
        }
        return categoryRepository.insertCategory(
            CategoryEntity(
                spaceId = AppDatabase.SPACE_ID_SHARED,
                parentId = parentId,
                transactionType = type,
                name = name,
                emoji = emoji,
                colorHex = "#00B894",
                // 대분류는 다른 분류를 고르는 데 방해되지 않도록 맨 뒤에
                sortOrder = if (parentId != null) order else {
                    (sharedCategories().filter { it.parentId == null }.maxOfOrNull { it.sortOrder } ?: 0) + 1
                },
                syncStatus = SyncStatus.PENDING_UPLOAD,
                remoteId = remoteId,
                updatedAt = nowMillis
            )
        )
    }

    private suspend fun sharedCategories() = categoryRepository.getCategoriesBySpaceOnce(AppDatabase.SPACE_ID_SHARED)
}
