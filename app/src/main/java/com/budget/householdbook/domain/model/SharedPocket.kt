package com.budget.householdbook.domain.model

import com.budget.householdbook.core.database.AppDatabase
import com.budget.householdbook.data.local.entity.CategoryEntity
import com.budget.householdbook.data.local.entity.PocketEntryEntity
import com.budget.householdbook.data.local.entity.TransactionEntity

/**
 * 공용 비상금: 두 사람이 함께 보는, 달이 바뀌어도 잔액이 이어지는 돈 (나만 보는 비상금은 [SecondPocket])
 * - 공통 생활비 거래로 저장하고 전용 공용 분류로 구분 → 기존 거래·분류 동기화로 두 휴대폰이 맞춰짐
 * - 쓴 돈: 지출 + 이 대분류. 생활비 예산에서 빼지 않고 비상금 지출로 따로 합산
 * - 넣은 돈·생활비로 옮긴 돈: 이체/제외 + [SharedPocketMove] 세부 분류. 지출로 세지 않음
 */
object SharedPocket {
    /** 직접 만든 '비상금' 분류와 이름이 겹쳐 합쳐지지 않도록 '공용'을 붙임 */
    const val ROOT_NAME = "공용 비상금"

    /** 어느 휴대폰에서 만들어도 같은 값이라 하나로 합쳐짐 */
    val ROOT_REMOTE_ID: String = CategoryRemoteIds.named(AppDatabase.SPACE_ID_SHARED, null, ROOT_NAME)
}

enum class SharedPocketMove(val categoryName: String, val emoji: String) {
    /** 생활비의 남은 예산에서 비상금으로 */
    FROM_LIVING("생활비에서 넣기", "📥"),

    /** 예산과 상관없이 넣기 */
    FROM_OUTSIDE("따로 넣기", "➕"),

    /** 비상금을 생활비의 남은 예산으로 */
    TO_LIVING("생활비로 옮기기", "📤");

    val remoteId: String = CategoryRemoteIds.named(AppDatabase.SPACE_ID_SHARED, SharedPocket.ROOT_NAME, categoryName)
}

fun CategoryEntity.isSharedPocketRoot(): Boolean = remoteId == SharedPocket.ROOT_REMOTE_ID

/** 넣기·옮기기를 구분하는 세부 분류인지 (분류를 고르는 화면에는 보이지 않음) */
fun CategoryEntity.isSharedPocketMove(): Boolean = SharedPocketMove.entries.any { it.remoteId == remoteId }

/** 이 휴대폰에서 공용 비상금 분류들의 로컬 id */
class SharedPocketCategories(val rootId: Long?, private val moves: Map<Long, SharedPocketMove>) {

    fun isSpend(tx: TransactionEntity): Boolean =
        rootId != null && tx.categoryId == rootId && tx.type == TransactionType.EXPENSE

    fun moveOf(tx: TransactionEntity): SharedPocketMove? =
        if (rootId != null && tx.categoryId == rootId && tx.type == TransactionType.TRANSFER) moves[tx.subCategoryId] else null

    /** 비상금 잔액에 더해지는 금액 (쓴 돈은 음수). 비상금 기록이 아니면 null */
    fun balanceChange(tx: TransactionEntity): Long? = when {
        isSpend(tx) -> -tx.amount
        else -> when (moveOf(tx)) {
            SharedPocketMove.FROM_LIVING, SharedPocketMove.FROM_OUTSIDE -> tx.amount
            SharedPocketMove.TO_LIVING -> -tx.amount
            null -> null
        }
    }

    /** 생활비의 남은 예산에서 비상금으로 빠진 금액 (생활비로 옮긴 돈은 음수) */
    fun movedFromLiving(tx: TransactionEntity): Long = when (moveOf(tx)) {
        SharedPocketMove.FROM_LIVING -> tx.amount
        SharedPocketMove.TO_LIVING -> -tx.amount
        else -> 0L
    }
}

fun List<CategoryEntity>.sharedPocketCategories(): SharedPocketCategories = SharedPocketCategories(
    rootId = firstOrNull { it.isSharedPocketRoot() }?.id,
    moves = mapNotNull { category ->
        SharedPocketMove.entries.firstOrNull { it.remoteId == category.remoteId }?.let { category.id to it }
    }.toMap()
)

/**
 * 공용 비상금 기록 한 건
 * @property entry 넣기·꺼내기 화면을 내 비상금과 같이 쓰기 위한 모양.
 *   id는 거래 id, [PocketEntryEntity.linkedToPersonal]은 '생활비의 남은 예산과 오간 돈'이라는 뜻
 */
data class SharedPocketEntry(val entry: PocketEntryEntity, val authorName: String)

data class SharedPocketSummary(
    val balance: Long = 0L,
    /** 보고 있는 주기에 넣은 돈 */
    val depositedInPeriod: Long = 0L,
    /** 보고 있는 주기에 비상금으로 쓴 돈 */
    val spentInPeriod: Long = 0L,
    /** 보고 있는 주기에 생활비로 옮긴 돈 */
    val movedToLivingInPeriod: Long = 0L,
    /** 최근 순, 달과 상관없이 전체 (취소된 내역 제외) */
    val entries: List<SharedPocketEntry> = emptyList()
)
