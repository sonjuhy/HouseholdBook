package com.budget.householdbook.domain.usecase

import com.budget.householdbook.domain.model.CategoryDefaults
import com.budget.householdbook.core.common.CurrencyAndDateFormatter
import com.budget.householdbook.core.database.AppDatabase
import com.budget.householdbook.data.local.entity.IgnoredKeywordEntity
import com.budget.householdbook.data.local.entity.MerchantCategoryRuleEntity
import com.budget.householdbook.data.local.entity.PendingTransactionEntity
import com.budget.householdbook.data.local.entity.PocketEntryEntity
import com.budget.householdbook.data.local.entity.TransactionEntity
import com.budget.householdbook.domain.model.BulkApprovalResult
import com.budget.householdbook.domain.model.PocketDirection
import com.budget.householdbook.domain.model.QueueKind
import com.budget.householdbook.domain.model.SecondPocket
import com.budget.householdbook.domain.model.QueueStatus
import com.budget.householdbook.domain.model.SplitApprovalItem
import com.budget.householdbook.domain.model.SyncStatus
import com.budget.householdbook.domain.model.TransactionType
import com.budget.householdbook.domain.model.UserTier
import com.budget.householdbook.domain.model.isSavingRoot
import com.budget.householdbook.domain.model.isSharedPocketRoot
import com.budget.householdbook.domain.repository.AutomationRuleRepository
import com.budget.householdbook.domain.repository.CategoryRepository
import com.budget.householdbook.domain.repository.LedgerSpaceRepository
import com.budget.householdbook.domain.repository.PendingQueueRepository
import com.budget.householdbook.domain.repository.PocketRepository
import com.budget.householdbook.domain.repository.SettingsRepository
import com.budget.householdbook.domain.repository.SharedSyncRepository
import com.budget.householdbook.domain.repository.TransactionRepository
import com.budget.householdbook.domain.repository.TransactionRunner
import kotlinx.coroutines.flow.first
import java.util.UUID

/** 취소 원본 직접 선택: 취소 알림 기준 최근 60일 */
internal const val MANUAL_CANCEL_LOOKBACK_MILLIS = 60L * 24 * 3600 * 1000

/**
 * 대기 큐 단건 수정 및 승인(장부 저장)
 * - 이체 쌍으로 묶인 상대 항목도 함께 승인 처리
 * - 가맹점명 -> 공간/카테고리 자동 분류 규칙 학습
 */
class ApprovePendingItemUseCase(
    private val transactionRunner: TransactionRunner,
    private val pendingQueueRepository: PendingQueueRepository,
    private val transactionRepository: TransactionRepository,
    private val spaceRepository: LedgerSpaceRepository,
    private val ruleRepository: AutomationRuleRepository,
    private val settingsRepository: SettingsRepository,
    private val sharedSyncRepository: SharedSyncRepository,
    private val pocketRepository: PocketRepository,
    private val categoryRepository: CategoryRepository
) {
    suspend operator fun invoke(
        pendingId: Long,
        targetSpaceId: String,
        transactionType: TransactionType,
        amount: Long,
        merchantOrTitle: String,
        memo: String,
        categoryId: Long,
        subCategoryId: Long?
    ) {
        val pending = pendingQueueRepository.getById(pendingId) ?: return
        // 연속 터치 등으로 이미 처리된 항목이 다시 저장되는 것을 방지
        if (pending.status != QueueStatus.PENDING) return
        if (targetSpaceId == SecondPocket.DESTINATION_ID) {
            saveToPocket(pending, transactionType, amount, merchantOrTitle, memo)
            return
        }
        val settings = settingsRepository.userSettingsFlow.first()
        val space = spaceRepository.getSpaceById(targetSpaceId)
        val category = categoryRepository.getById(categoryId)
        val isSharedPocket = category?.isSharedPocketRoot() == true
        // 적금 이체처럼 저축으로 저장한 것은 매달 같으므로 이체여도 배움
        val isSaving = category?.isSavingRoot() == true && transactionType != TransactionType.INCOME
        val typeToSave = categoryRepository.typeToSave(transactionType, categoryId)

        transactionRunner.runInTransaction {
            transactionRepository.insertTransaction(
                TransactionEntity(
                    remoteId = UUID.randomUUID().toString(),
                    spaceId = targetSpaceId,
                    type = typeToSave,
                    amount = amount,
                    categoryId = categoryId,
                    subCategoryId = subCategoryId,
                    merchantOrTitle = merchantOrTitle.trim().ifBlank { pending.parsedMerchant },
                    memo = memo.trim(),
                    originQueueId = pending.id,
                    authorName = settings.displayName,
                    transactionDate = pending.occurredAt,
                    syncStatus = if (settings.userTier == UserTier.PRO && space?.isRemoteShared == true) {
                        SyncStatus.PENDING_UPLOAD
                    } else {
                        SyncStatus.SYNCED
                    }
                )
            )
            pendingQueueRepository.updateStatus(pending.id, QueueStatus.APPROVED)

            // 이체 쌍이 함께 묶여 있던 경우 파트너도 함께 승인 완료 처리
            // (어느 한쪽을 지출·수입으로 바꿨다면 실제 거래이므로 따로 저장하도록 남겨 둠)
            if (transactionType == TransactionType.TRANSFER) {
                pending.pairedQueueId
                    ?.let { partnerId -> pendingQueueRepository.getById(partnerId) }
                    ?.takeIf { partner -> partner.parsedType == TransactionType.TRANSFER }
                    ?.let { partner -> pendingQueueRepository.updateStatus(partner.id, QueueStatus.APPROVED) }
            }

            // 가맹점명 -> 세부 카테고리 학습 저장 (비상금으로 쓴 것은 그때뿐이라 배우지 않음)
            val cleanMerchant = merchantOrTitle.trim()
            if (cleanMerchant.length >= 2 && (transactionType != TransactionType.TRANSFER || isSaving) && !isSharedPocket) {
                ruleRepository.upsertMerchantRule(
                    MerchantCategoryRuleEntity(
                        merchantKeyword = cleanMerchant,
                        targetSpaceId = targetSpaceId,
                        categoryId = categoryId,
                        subCategoryId = subCategoryId
                    )
                )
            }
        }

        sharedSyncRepository.syncIfEligible(settings.userTier, space?.isRemoteShared == true)
    }

    /**
     * 비상금에 저장: 장부·예산·분류 학습에는 영향 없이 비상금 잔액만 바뀜
     * - 이미 결제한 돈이므로 잔액보다 커도 저장 (잔액은 마이너스로 보임)
     */
    private suspend fun saveToPocket(
        pending: PendingTransactionEntity,
        type: TransactionType,
        amount: Long,
        title: String,
        memo: String
    ) {
        val direction = when (SecondPocket.typeFor(type, pending.queueKind)) {
            TransactionType.INCOME -> PocketDirection.DEPOSIT
            else -> PocketDirection.WITHDRAW
        }
        transactionRunner.runInTransaction {
            pocketRepository.upsert(
                PocketEntryEntity(
                    direction = direction,
                    amount = amount,
                    title = title.trim().ifBlank { pending.parsedMerchant },
                    memo = memo.trim(),
                    originQueueId = pending.id,
                    occurredAt = pending.occurredAt
                )
            )
            pendingQueueRepository.updateStatus(pending.id, QueueStatus.APPROVED)
        }
    }
}

/**
 * 대기 큐 1건 결제를 '공통 생활비' + '개인 용돈' 등으로 금액을 쪼개어 분할 승인(Split Transaction)
 * - 분할 금액 합계가 원본 금액과 다르면 [IllegalArgumentException]
 * - 원격 업로드 대상(PENDING_UPLOAD)은 공유 중인 공통 생활비 분할분뿐
 */
class ApproveSplitPendingItemUseCase(
    private val transactionRunner: TransactionRunner,
    private val pendingQueueRepository: PendingQueueRepository,
    private val transactionRepository: TransactionRepository,
    private val spaceRepository: LedgerSpaceRepository,
    private val settingsRepository: SettingsRepository,
    private val sharedSyncRepository: SharedSyncRepository,
    private val categoryRepository: CategoryRepository
) {
    suspend operator fun invoke(
        pendingId: Long,
        merchantOrTitle: String,
        splits: List<SplitApprovalItem>
    ) {
        if (splits.isEmpty()) return
        val pending = pendingQueueRepository.getById(pendingId) ?: return
        if (pending.status != QueueStatus.PENDING) return
        // 분할 금액 합계는 원본 금액과 반드시 일치해야 함
        require(splits.sumOf { it.amount } == pending.parsedAmount) {
            "분할 금액 합계가 원본 금액과 다릅니다."
        }
        val settings = settingsRepository.userSettingsFlow.first()
        val sharedSpace = spaceRepository.getSpaceById(AppDatabase.SPACE_ID_SHARED)
        val isSharedSynced = settings.userTier == UserTier.PRO && sharedSpace?.isRemoteShared == true

        transactionRunner.runInTransaction {
            val entities = splits.filter { it.amount > 0L }.mapIndexed { index, split ->
                TransactionEntity(
                    remoteId = UUID.randomUUID().toString(),
                    spaceId = split.spaceId,
                    type = categoryRepository.typeToSave(pending.parsedType, split.categoryId),
                    amount = split.amount,
                    categoryId = split.categoryId,
                    subCategoryId = split.subCategoryId,
                    merchantOrTitle = "$merchantOrTitle (분할 ${index + 1})",
                    memo = split.memo.ifBlank { "원본 ${CurrencyAndDateFormatter.formatWon(pending.parsedAmount)} 분할 등록" },
                    originQueueId = pending.id,
                    authorName = settings.displayName,
                    transactionDate = pending.occurredAt,
                    syncStatus = if (isSharedSynced && split.spaceId == AppDatabase.SPACE_ID_SHARED) {
                        SyncStatus.PENDING_UPLOAD
                    } else {
                        SyncStatus.SYNCED
                    }
                )
            }
            transactionRepository.insertTransactions(entities)
            pendingQueueRepository.updateStatus(pending.id, QueueStatus.APPROVED)
        }

        sharedSyncRepository.syncIfEligible(settings.userTier, sharedSpace?.isRemoteShared == true)
    }
}

/**
 * 대기 큐의 결제 취소 매칭 항목을 원본 거래에 반영하여 취소(isCanceled = true) 처리
 */
class ApplyMatchedCancelUseCase(
    private val transactionRunner: TransactionRunner,
    private val pendingQueueRepository: PendingQueueRepository,
    private val transactionRepository: TransactionRepository,
    private val syncSharedChanges: SyncSharedChangesUseCase
) {
    suspend operator fun invoke(pendingId: Long) {
        val pending = pendingQueueRepository.getById(pendingId) ?: return
        if (pending.status != QueueStatus.PENDING) return
        transactionRunner.runInTransaction {
            pending.matchedTransactionId?.let { txId ->
                transactionRepository.markTransactionCanceled(txId)
            }
            pendingQueueRepository.updateStatus(pendingId, QueueStatus.APPROVED)
        }
        syncSharedChanges()
    }
}

/**
 * 원본을 자동으로 찾지 못한 취소 알림(CANCEL_UNMATCHED)에 연결할 수 있는 원본 지출 후보
 * - 취소 알림 발생 60일 전 이후의 미취소 지출 중, 환불 금액 이상인 거래 (같은 금액 우선)
 */
class GetManualCancelCandidatesUseCase(
    private val pendingQueueRepository: PendingQueueRepository,
    private val transactionRepository: TransactionRepository
) {
    suspend operator fun invoke(pendingId: Long): List<TransactionEntity> {
        val pending = pendingQueueRepository.getById(pendingId) ?: return emptyList()
        val since = pending.occurredAt - MANUAL_CANCEL_LOOKBACK_MILLIS
        return transactionRepository.findManualCancelCandidates(pending.parsedAmount, since)
    }
}

/**
 * 사용자가 직접 고른 원본 지출에 취소 알림을 반영합니다.
 * - 금액이 같으면 원본을 취소(isCanceled) 처리
 * - 부분 취소(환불 금액 < 원본 금액)면 원본 금액에서 환불 금액만큼 차감
 */
class LinkCancelToTransactionUseCase(
    private val transactionRunner: TransactionRunner,
    private val pendingQueueRepository: PendingQueueRepository,
    private val transactionRepository: TransactionRepository,
    private val syncSharedChanges: SyncSharedChangesUseCase
) {
    suspend operator fun invoke(pendingId: Long, transactionId: Long): Result<Unit> = runCatching {
        val pending = pendingQueueRepository.getById(pendingId) ?: error("대기 내역을 찾을 수 없습니다.")
        check(pending.status == QueueStatus.PENDING) { "이미 처리된 대기 내역입니다." }
        val original = transactionRepository.getById(transactionId) ?: error("원본 결제 내역을 찾을 수 없습니다.")
        check(!original.isCanceled) { "이미 취소된 결제입니다." }
        check(pending.parsedAmount <= original.amount) { "환불 금액이 원본 결제 금액보다 큽니다." }

        transactionRunner.runInTransaction {
            if (pending.parsedAmount == original.amount) {
                transactionRepository.markTransactionCanceled(original.id)
            } else {
                val partialMemo = listOf(
                    original.memo,
                    "부분 취소 ${CurrencyAndDateFormatter.formatWon(pending.parsedAmount)}"
                ).filter { it.isNotBlank() }.joinToString(" · ")
                transactionRepository.applyPartialCancel(
                    transactionId = original.id,
                    newAmount = original.amount - pending.parsedAmount,
                    memo = partialMemo
                )
            }
            pendingQueueRepository.markCancelLinkedAndApproved(pending.id, original.id)
        }
        syncSharedChanges()
    }
}

/**
 * 대기 큐 항목 삭제(무시) 및 선택적 키워드 영구 차단 등록
 */
class DismissPendingItemUseCase(
    private val transactionRunner: TransactionRunner,
    private val pendingQueueRepository: PendingQueueRepository,
    private val ruleRepository: AutomationRuleRepository
) {
    suspend operator fun invoke(pendingId: Long, ignoreKeyword: String? = null) {
        transactionRunner.runInTransaction {
            pendingQueueRepository.updateStatus(pendingId, QueueStatus.DISMISSED)
            if (!ignoreKeyword.isNullOrBlank()) {
                ruleRepository.insertIgnoredKeyword(IgnoredKeywordEntity(keyword = ignoreKeyword.trim()))
            }
        }
    }
}

/**
 * 대기 큐 전체 일괄 승인
 * - 원본이 매칭된 취소 알림은 취소 반영
 * - 원본을 못 찾은 취소 알림은 사용자가 직접 확인하도록 대기 목록에 남김
 * - 그 외는 추천 공간/카테고리로 승인 (이체 쌍 상대 항목은 함께 승인되므로 건너뜀)
 */
class ApproveAllPendingItemsUseCase(
    private val pendingQueueRepository: PendingQueueRepository,
    private val categoryRepository: CategoryRepository,
    private val approvePendingItem: ApprovePendingItemUseCase,
    private val applyMatchedCancel: ApplyMatchedCancelUseCase
) {
    suspend operator fun invoke(): BulkApprovalResult {
        val items = pendingQueueRepository.observePendingQueue().first()
        var processedCount = 0
        for (item in items) {
            // 이체 쌍의 상대 항목은 함께 승인되므로 최신 상태를 다시 확인
            if (pendingQueueRepository.getById(item.id)?.status != QueueStatus.PENDING) continue
            if (item.queueKind == QueueKind.CANCEL_MATCHED && item.matchedTransactionId != null) {
                applyMatchedCancel(item.id)
                processedCount++
            } else if (item.queueKind == QueueKind.CANCEL_UNMATCHED || item.queueKind == QueueKind.CANCEL_MATCHED) {
                // 원본을 못 찾은 취소 알림은 사용자가 직접 확인하도록 대기 목록에 남겨둠
                continue
            } else if (item.suggestedSpaceId == SecondPocket.DESTINATION_ID && item.parsedType == TransactionType.TRANSFER) {
                // 비상금을 고른 뒤 이체 쌍으로 묶인 항목: 넣기인지 꺼내기인지 알 수 없어 직접 확인하도록 남겨둠
                continue
            } else {
                // 저장 공간에 없는 카테고리가 남아 있지 않도록 공간 기준으로 다시 맞춤
                val (categoryId, subCategoryId) = CategoryDefaults.pick(
                    spaceCategories = categoryRepository.getCategoriesBySpaceOnce(item.suggestedSpaceId),
                    type = item.parsedType,
                    preferredCategoryId = item.suggestedCategoryId,
                    preferredSubCategoryId = item.suggestedSubCategoryId
                )
                approvePendingItem(
                    pendingId = item.id,
                    targetSpaceId = item.suggestedSpaceId,
                    transactionType = item.parsedType,
                    amount = item.parsedAmount,
                    merchantOrTitle = item.parsedMerchant,
                    memo = "",
                    categoryId = categoryId ?: 1L,
                    subCategoryId = subCategoryId
                )
                processedCount++
            }
        }
        return BulkApprovalResult(
            processedCount = processedCount,
            remainingCount = pendingQueueRepository.observePendingCount().first()
        )
    }
}

/**
 * 검수 카드에서 고른 공간·유형·분류를 대기 항목에 바로 저장
 * - 화면 상태에만 두면 일괄 승인·수정·분할이나 목록 스크롤 후에 처음 추천값으로 돌아가므로 DB에 반영
 * - 공간을 바꾸면 카테고리도 그 공간 것으로 맞춤
 */
class UpdatePendingClassificationUseCase(
    private val pendingQueueRepository: PendingQueueRepository,
    private val categoryRepository: CategoryRepository
) {
    suspend operator fun invoke(
        pendingId: Long,
        spaceId: String,
        type: TransactionType,
        categoryId: Long?,
        subCategoryId: Long?
    ) {
        val (pickedCategoryId, pickedSubId) = CategoryDefaults.pick(
            spaceCategories = categoryRepository.getCategoriesBySpaceOnce(spaceId),
            type = type,
            preferredCategoryId = categoryId,
            preferredSubCategoryId = subCategoryId
        )
        pendingQueueRepository.updateClassification(pendingId, spaceId, type, pickedCategoryId, pickedSubId)
    }
}
