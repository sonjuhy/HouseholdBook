package com.budget.householdbook.domain.model

import com.budget.householdbook.core.database.AppDatabase
import com.budget.householdbook.data.local.entity.CategoryEntity
import com.budget.householdbook.data.local.entity.TransactionEntity

/**
 * 저축: 두 사람이 함께 보는, 적금·청약 같은 항목별로 달마다 쌓이는 돈
 * - 공통 생활비 거래로 저장하고 전용 공용 분류로 구분 → 기존 거래·분류 동기화로 두 휴대폰이 맞춰짐
 * - 모두 이체/제외 거래라 쓴 돈·수입으로 세지 않음. 생활비와 오간 돈만 남은 예산에 반영
 * - 대분류 자리에 방식([SavingMove]), 세부 분류 자리에 항목이 들어감
 */
object Saving {
    /** 직접 만든 '저축' 분류와 이름이 겹쳐 합쳐지지 않도록 '공용'을 붙임 */
    const val ROOT_NAME = "공용 저축"

    /** 어느 휴대폰에서 만들어도 같은 값이라 하나로 합쳐짐 */
    val ROOT_REMOTE_ID: String = CategoryRemoteIds.named(AppDatabase.SPACE_ID_SHARED, null, ROOT_NAME)
}

/** @property categoryName 방식을 구분하는 분류 이름. null이면 저축 대분류를 그대로 씀 */
enum class SavingMove(val categoryName: String?, val emoji: String, val label: String, val isDeposit: Boolean) {
    /** 예산과 상관없이 넣기 (대기내역·장부에서 분류를 저축으로 고른 것도 여기) */
    FROM_OUTSIDE(null, "🏦", "따로 넣기", true),

    /** 생활비의 남은 예산에서 저축으로 */
    FROM_LIVING("생활비에서 저축", "📥", "생활비에서", true),

    /** 만기·해지처럼 예산과 상관없이 꺼내기 */
    TO_OUTSIDE("저축 꺼내기", "📤", "따로 꺼냄", false),

    /** 저축을 생활비의 남은 예산으로 */
    TO_LIVING("저축을 생활비로", "↩️", "생활비로 옮김", false);

    val isLinkedToLiving: Boolean get() = this == FROM_LIVING || this == TO_LIVING

    val remoteId: String = if (categoryName == null) Saving.ROOT_REMOTE_ID else {
        CategoryRemoteIds.named(AppDatabase.SPACE_ID_SHARED, Saving.ROOT_NAME, categoryName)
    }

    companion object {
        fun of(isDeposit: Boolean, isLinkedToLiving: Boolean): SavingMove =
            entries.first { it.isDeposit == isDeposit && it.isLinkedToLiving == isLinkedToLiving }
    }
}

fun CategoryEntity.isSavingRoot(): Boolean = remoteId == Saving.ROOT_REMOTE_ID

/** 방식을 구분하는 분류인지 (항목이 아니므로 분류를 고르는 화면에는 보이지 않음) */
fun CategoryEntity.isSavingMove(): Boolean =
    SavingMove.entries.any { it.categoryName != null && it.remoteId == remoteId }

/** 이 휴대폰에서 저축 분류들의 로컬 id */
class SavingCategories(val rootId: Long?, private val moves: Map<Long, SavingMove>, private val itemIds: Set<Long>) {

    /** 저축 거래의 대분류 자리에 올 수 있는 분류 id */
    val moveIds: List<Long> get() = moves.keys.sorted()

    /** 저축 기록이 아니면 null */
    fun moveOf(tx: TransactionEntity): SavingMove? =
        if (tx.type == TransactionType.TRANSFER) moves[tx.categoryId] else null

    /** 지운 항목이거나 항목을 고르지 않았으면 null */
    fun itemIdOf(tx: TransactionEntity): Long? = tx.subCategoryId?.takeIf { it in itemIds }

    /** 모은 돈에 더해지는 금액 (꺼낸 돈은 음수). 저축 기록이 아니면 0 */
    fun balanceChange(tx: TransactionEntity): Long = when (moveOf(tx)?.isDeposit) {
        true -> tx.amount
        false -> -tx.amount
        null -> 0L
    }

    /** 생활비의 남은 예산에서 저축으로 빠진 금액 (생활비로 옮긴 돈은 음수) */
    fun movedFromLiving(tx: TransactionEntity): Long =
        if (moveOf(tx)?.isLinkedToLiving == true) balanceChange(tx) else 0L
}

fun List<CategoryEntity>.savingCategories(): SavingCategories {
    val rootId = firstOrNull { it.isSavingRoot() }?.id
    return SavingCategories(
        rootId = rootId,
        moves = if (rootId == null) emptyMap() else mapNotNull { category ->
            SavingMove.entries.firstOrNull { it.remoteId == category.remoteId }?.let { category.id to it }
        }.toMap(),
        itemIds = if (rootId == null) emptySet() else savingItems().mapTo(mutableSetOf()) { it.id }
    )
}

/** 적금·청약 같은 저축 항목들 */
fun List<CategoryEntity>.savingItems(): List<CategoryEntity> {
    val rootId = firstOrNull { it.isSavingRoot() }?.id ?: return emptyList()
    return filter { it.parentId == rootId && !it.isSavingMove() }
}

/** 저축 항목 하나와 쌓인 금액 */
data class SavingItem(
    val category: CategoryEntity,
    val balance: Long = 0L,
    /** 보고 있는 주기에 넣은 돈 */
    val depositedInPeriod: Long = 0L,
    /** 이 이름의 결제가 들어오면 이 항목으로 미리 고름 (이 휴대폰에만 저장) */
    val paymentNames: List<String> = emptyList()
)

/** @property itemId 지운 항목이거나 항목 없이 저장한 기록이면 null */
data class SavingEntry(
    val id: Long,
    val move: SavingMove,
    val itemId: Long?,
    val amount: Long,
    val title: String,
    val occurredAt: Long,
    val authorName: String = "",
    val isFromQueue: Boolean = false
) {
    val signedAmount: Long get() = if (move.isDeposit) amount else -amount
}

data class SavingSummary(
    val totalBalance: Long = 0L,
    val depositedInPeriod: Long = 0L,
    val withdrawnInPeriod: Long = 0L,
    val items: List<SavingItem> = emptyList(),
    /** 지운 항목이나 항목 없이 저장한 금액 */
    val otherBalance: Long = 0L,
    val otherDepositedInPeriod: Long = 0L,
    /** 최근 순, 달과 상관없이 전체 (취소된 내역 제외) */
    val entries: List<SavingEntry> = emptyList()
) {
    /** 항목을 정했거나 한 번이라도 기록했는지 */
    val isInUse: Boolean get() = items.isNotEmpty() || entries.isNotEmpty()

    /** @param itemId null이면 '그 외' */
    fun balanceOf(itemId: Long?): Long =
        if (itemId == null) otherBalance else items.firstOrNull { it.category.id == itemId }?.balance ?: 0L
}
