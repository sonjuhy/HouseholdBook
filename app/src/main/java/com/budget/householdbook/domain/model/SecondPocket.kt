package com.budget.householdbook.domain.model

import com.budget.householdbook.data.local.entity.PocketEntryEntity

/**
 * 비상금(second pocket): 월 기준일과 상관없이 잔액이 계속 이어지는 별도 주머니
 * - 이 휴대폰에만 저장하고 함께 쓰는 상대에게 보내지 않음
 * - 장부(LedgerSpace)가 아니므로 예산·분석·CSV 내보내기에 들어가지 않음
 */
object SecondPocket {
    /** 대기내역의 '저장할 곳'에서 비상금을 고를 때 쓰는 값 (장부 공간이 아님) */
    const val DESTINATION_ID = "second_pocket"

    /** 비상금은 넣기·꺼내기만 있으므로 이체/제외로 들어온 내역은 방향을 정해 줌 (취소 알림 → 넣기, 그 외 → 꺼내기) */
    fun typeFor(type: TransactionType, queueKind: QueueKind): TransactionType = when {
        type != TransactionType.TRANSFER -> type
        queueKind == QueueKind.CANCEL_UNMATCHED || queueKind == QueueKind.CANCEL_MATCHED -> TransactionType.INCOME
        else -> TransactionType.EXPENSE
    }
}

enum class PocketDirection {
    /** 넣기 */
    DEPOSIT,

    /** 꺼내기 */
    WITHDRAW
}

/** 잔액에 더해지는 금액 (꺼내기는 음수) */
val PocketEntryEntity.signedAmount: Long
    get() = if (direction == PocketDirection.DEPOSIT) amount else -amount

fun List<PocketEntryEntity>.pocketBalance(): Long = sumOf { it.signedAmount }

/** 내 용돈에서 비상금으로 옮긴 금액 (용돈으로 되돌린 금액은 뺌, 음수면 받은 돈이 더 많음) */
fun List<PocketEntryEntity>.movedFromPersonal(): Long = filter { it.linkedToPersonal }.sumOf { it.signedAmount }
