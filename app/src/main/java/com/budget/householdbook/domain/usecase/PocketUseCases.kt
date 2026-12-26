package com.budget.householdbook.domain.usecase

import com.budget.householdbook.core.common.BillingPeriod
import com.budget.householdbook.core.common.CurrencyAndDateFormatter
import com.budget.householdbook.data.local.entity.LedgerSpaceEntity
import com.budget.householdbook.data.local.entity.PocketEntryEntity
import com.budget.householdbook.domain.model.PocketDirection
import com.budget.householdbook.domain.model.SpaceType
import com.budget.householdbook.domain.model.movedFromPersonal
import com.budget.householdbook.domain.model.pocketBalance
import com.budget.householdbook.domain.repository.PocketRepository
import kotlinx.coroutines.flow.first

/**
 * 비상금 넣기·꺼내기 기록 (직접 입력·수정)
 * - 꺼낼 때는 잔액보다 많이 꺼낼 수 없음 (수정이면 고치기 전 기록을 뺀 잔액 기준)
 * - [linkedToPersonal]이면 그 날짜가 속한 주기의 개인 용돈 남은 예산도 함께 바뀜
 * @param id 0이면 새 기록, 아니면 그 기록을 수정
 */
class SavePocketEntryUseCase(private val pocketRepository: PocketRepository) {
    suspend operator fun invoke(
        id: Long,
        direction: PocketDirection,
        amount: Long,
        linkedToPersonal: Boolean,
        title: String,
        occurredAt: Long
    ) {
        require(amount > 0L) { "금액을 입력해 주세요." }
        val entries = pocketRepository.observeEntries().first()
        val existing = if (id == 0L) null else {
            requireNotNull(entries.firstOrNull { it.id == id }) { "이미 삭제된 기록이에요." }
        }
        if (direction == PocketDirection.WITHDRAW) {
            val available = entries.filter { it.id != id }.pocketBalance()
            require(amount <= available) {
                "비상금 잔액(${CurrencyAndDateFormatter.formatWon(available)})보다 많이 꺼낼 수 없어요."
            }
        }
        val base = existing ?: PocketEntryEntity(direction = direction, amount = amount, title = "", occurredAt = occurredAt)
        pocketRepository.upsert(
            base.copy(
                direction = direction,
                amount = amount,
                linkedToPersonal = linkedToPersonal,
                title = title.trim(),
                occurredAt = occurredAt
            )
        )
    }
}

class DeletePocketEntryUseCase(private val pocketRepository: PocketRepository) {
    suspend operator fun invoke(id: Long) = pocketRepository.delete(id)
}

/** [period] 동안 [space] 장부에서 내 비상금으로 옮긴 금액. 내 비상금은 개인 용돈과만 오가므로 공통 생활비는 항상 0 */
internal fun List<PocketEntryEntity>.movedToPocketFrom(space: LedgerSpaceEntity, period: BillingPeriod): Long =
    if (space.type != SpaceType.PERSONAL) 0L
    else filter { it.occurredAt >= period.startMillis && it.occurredAt < period.endExclusiveMillis }.movedFromPersonal()
