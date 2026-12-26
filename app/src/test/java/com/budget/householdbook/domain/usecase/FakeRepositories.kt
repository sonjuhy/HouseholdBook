package com.budget.householdbook.domain.usecase

import com.budget.householdbook.core.datastore.AppUserSettings
import com.budget.householdbook.data.ingestion.parser.ParsedNotificationDraft
import com.budget.householdbook.data.local.entity.CategoryEntity
import com.budget.householdbook.data.local.entity.IgnoredKeywordEntity
import com.budget.householdbook.data.local.entity.LedgerSpaceEntity
import com.budget.householdbook.data.local.entity.MealSavingLogEntity
import com.budget.householdbook.data.local.entity.MerchantCategoryRuleEntity
import com.budget.householdbook.data.local.entity.PendingTransactionEntity
import com.budget.householdbook.data.local.entity.PocketEntryEntity
import com.budget.householdbook.data.local.entity.TransactionEntity
import com.budget.householdbook.data.sync.GoogleLoginResult
import com.budget.householdbook.domain.model.QuickInquiryCredentials
import com.budget.householdbook.domain.model.SharedRoomInfo
import com.budget.householdbook.domain.model.MealPeriodTotal
import com.budget.householdbook.domain.model.MealPriceConfig
import com.budget.householdbook.domain.model.QueueKind
import com.budget.householdbook.domain.model.QueueStatus
import com.budget.householdbook.domain.model.SyncStatus
import com.budget.householdbook.domain.model.ThemeMode
import com.budget.householdbook.domain.model.TransactionType
import com.budget.householdbook.domain.model.UserTier
import com.budget.householdbook.domain.repository.AutomationRuleRepository
import com.budget.householdbook.domain.repository.CategoryRepository
import com.budget.householdbook.domain.repository.KbQuickInquiryRepository
import com.budget.householdbook.domain.repository.LedgerSpaceRepository
import com.budget.householdbook.domain.repository.MealRepository
import com.budget.householdbook.domain.repository.MealWidgetRefresher
import com.budget.householdbook.domain.repository.PendingQueueRepository
import com.budget.householdbook.domain.repository.PocketRepository
import com.budget.householdbook.domain.repository.SettingsRepository
import com.budget.householdbook.domain.repository.LocalDataResetter
import com.budget.householdbook.domain.repository.AppNotifier
import com.budget.householdbook.domain.repository.BackgroundTaskScheduler
import com.budget.householdbook.domain.repository.CsvScheduleRepository
import com.budget.householdbook.domain.model.CsvSchedule
import com.budget.householdbook.domain.repository.AlertStateRepository
import com.budget.householdbook.domain.model.PendingPaymentAlert
import com.budget.householdbook.domain.model.BudgetAlert
import com.budget.householdbook.domain.model.BudgetAlertRecord
import com.budget.householdbook.domain.model.CollectionAlertState
import com.budget.householdbook.domain.model.CollectionStopReason
import com.budget.householdbook.domain.repository.SharedSyncRepository
import com.budget.householdbook.domain.repository.TransactionRepository
import com.budget.householdbook.domain.repository.TransactionRunner
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map

/*
 * UseCase 단위 테스트용 메모리 저장소 (Room·DataStore·Firebase 없이 JVM에서 실행)
 */

class ImmediateTransactionRunner : TransactionRunner {
    var transactionCount = 0
    override suspend fun <R> runInTransaction(block: suspend () -> R): R {
        transactionCount++
        return block()
    }
}

class FakeSettingsRepository(initial: AppUserSettings = AppUserSettings()) : SettingsRepository {
    val state = MutableStateFlow(initial)
    override val userSettingsFlow: Flow<AppUserSettings> = state
    override suspend fun setCurrentSpaceId(spaceId: String) { state.value = state.value.copy(currentSpaceId = spaceId) }
    override suspend fun setUserTier(tier: UserTier) { state.value = state.value.copy(userTier = tier) }
    override suspend fun setThemeMode(themeMode: ThemeMode) { state.value = state.value.copy(themeMode = themeMode) }
    override suspend fun setUserRealName(name: String) { state.value = state.value.copy(userRealName = name) }
    override suspend fun saveGoogleLoginProfile(uid: String, email: String, displayName: String, resolvedTier: UserTier) {
        state.value = state.value.copy(isLoggedIn = true, userUid = uid, userEmail = email, userRealName = displayName, userTier = resolvedTier)
    }
    override suspend fun clearGoogleLogin() {
        state.value = state.value.copy(isLoggedIn = false, userUid = "", userEmail = "", userTier = UserTier.FREE)
    }
    override suspend fun updateMealPriceConfig(config: MealPriceConfig) { state.value = state.value.copy(mealPriceConfig = config) }
    override suspend fun setKbAutoInquiry(enabled: Boolean, intervalHours: Int) {
        state.value = state.value.copy(kbAutoInquiryEnabled = enabled, kbAutoInquiryIntervalHours = intervalHours)
    }
    override suspend fun setExcludedSources(ids: Set<String>) {
        state.value = state.value.copy(excludedSourceIds = ids)
    }
    override suspend fun recordSeenSource(sourceId: String, label: String) {
        state.value = state.value.copy(seenSources = state.value.seenSources + (sourceId to label))
    }
    override suspend fun setAutoFilterDuplicateAlerts(enabled: Boolean) {
        state.value = state.value.copy(autoFilterDuplicateAlerts = enabled)
    }
    override suspend fun setDefaultIngestSpaceId(spaceId: String?) {
        state.value = state.value.copy(defaultIngestSpaceId = spaceId)
    }
    override suspend fun setEnabledInstitutions(ids: Set<String>) {
        state.value = state.value.copy(enabledInstitutionIds = ids)
    }
    override suspend fun setOnboardingSeen(seen: Boolean) {
        state.value = state.value.copy(hasSeenOnboarding = seen)
    }
    override suspend fun setNotificationPermissionAsked() {
        state.value = state.value.copy(notificationPermissionAsked = true)
    }
    override suspend fun markSeedCompleted() { state.value = state.value.copy(isSeedCompleted = true) }
}

class FakeLedgerSpaceRepository(spaces: List<LedgerSpaceEntity> = emptyList()) : LedgerSpaceRepository {
    val state = MutableStateFlow(spaces)
    override fun observeAllSpaces(): Flow<List<LedgerSpaceEntity>> = state
    override suspend fun getSpaceById(spaceId: String) = state.value.firstOrNull { it.id == spaceId }
    override suspend fun insertSpacesIfEmpty(spaces: List<LedgerSpaceEntity>) {
        val existing = state.value.map { it.id }.toSet()
        state.value = state.value + spaces.filter { it.id !in existing }
    }
    override suspend fun updateBudgetAndCycle(spaceId: String, targetAmount: Long, billingStartDay: Int) = update(spaceId) {
        it.copy(targetBudgetAmount = targetAmount, billingStartDay = billingStartDay)
    }
    override suspend fun updateShareConfig(spaceId: String, memberNamesCsv: String, inviteCode: String?, isShared: Boolean) = update(spaceId) {
        it.copy(memberNamesCsv = memberNamesCsv, inviteCode = inviteCode, isRemoteShared = isShared)
    }
    private fun update(spaceId: String, transform: (LedgerSpaceEntity) -> LedgerSpaceEntity) {
        state.value = state.value.map { if (it.id == spaceId) transform(it) else it }
    }
}

class FakeCategoryRepository(categories: List<CategoryEntity> = emptyList()) : CategoryRepository {
    val state = MutableStateFlow(categories)
    private var nextId = (categories.maxOfOrNull { it.id } ?: 0L) + 1
    override fun observeAllActiveCategories(): Flow<List<CategoryEntity>> = state.map { list -> list.filter { !it.isArchived } }
    override suspend fun getCategoriesBySpaceOnce(spaceId: String) =
        state.value.filter { it.spaceId == spaceId && !it.isArchived }.sortedWith(compareBy({ it.sortOrder }, { it.id }))
    override suspend fun insertCategory(category: CategoryEntity): Long {
        check(state.value.none { it.remoteId == category.remoteId && it.id != category.id }) { "remoteId 중복: ${category.remoteId}" }
        val id = if (category.id == 0L) nextId++ else category.id
        state.value = state.value.filter { it.id != id } + category.copy(id = id)
        return id
    }
    override suspend fun updateCategory(category: CategoryEntity) {
        check(state.value.none { it.remoteId == category.remoteId && it.id != category.id }) { "remoteId 중복: ${category.remoteId}" }
        state.value = state.value.map { if (it.id == category.id) category else it }
    }
    override suspend fun archiveCategoryAndSubs(categoryId: Long, updatedAt: Long, syncStatus: SyncStatus) {
        state.value = state.value.map {
            if (it.id == categoryId || it.parentId == categoryId) it.copy(isArchived = true, updatedAt = updatedAt, syncStatus = syncStatus) else it
        }
    }
    override suspend fun getById(id: Long) = state.value.firstOrNull { it.id == id }
    override suspend fun getByRemoteId(remoteId: String) = state.value.firstOrNull { it.remoteId == remoteId }
    override suspend fun getAllBySpaceIncludingArchived(spaceId: String) =
        state.value.filter { it.spaceId == spaceId }.sortedWith(compareBy({ it.sortOrder }, { it.id }))
    override suspend fun countPendingUploads(spaceId: String) =
        state.value.count { it.spaceId == spaceId && it.syncStatus == SyncStatus.PENDING_UPLOAD }
    override suspend fun markSynced(ids: List<Long>) {
        state.value = state.value.map { if (it.id in ids) it.copy(syncStatus = SyncStatus.SYNCED) else it }
    }
}

class FakePendingQueueRepository(items: List<PendingTransactionEntity> = emptyList()) : PendingQueueRepository {
    val state = MutableStateFlow(items)
    private var nextId = (items.maxOfOrNull { it.id } ?: 0L) + 1
    override fun observePendingQueue(): Flow<List<PendingTransactionEntity>> = state.map { list ->
        list.filter { it.status == QueueStatus.PENDING }.sortedWith(compareByDescending<PendingTransactionEntity> { it.occurredAt }.thenByDescending { it.id })
    }
    override fun observePendingCount(): Flow<Int> = state.map { list -> list.count { it.status == QueueStatus.PENDING } }
    override suspend fun getById(id: Long) = state.value.firstOrNull { it.id == id }
    override suspend fun getRecentPendingSince(sinceMillis: Long) =
        state.value.filter { it.status == QueueStatus.PENDING && it.occurredAt >= sinceMillis }.sortedByDescending { it.occurredAt }
    override suspend fun getRecentSince(sinceMillis: Long) =
        state.value.filter { it.occurredAt >= sinceMillis }.sortedByDescending { it.occurredAt }
    override suspend fun updateClassification(id: Long, spaceId: String, type: TransactionType, categoryId: Long?, subCategoryId: Long?) =
        update(id) {
            if (it.status != QueueStatus.PENDING) it
            else it.copy(suggestedSpaceId = spaceId, parsedType = type, suggestedCategoryId = categoryId, suggestedSubCategoryId = subCategoryId)
        }
    override suspend fun insertIgnoreDuplicate(item: PendingTransactionEntity): Long {
        if (state.value.any { it.dedupHash == item.dedupHash }) return -1L
        val id = nextId++
        state.value = state.value + item.copy(id = id)
        return id
    }
    override suspend fun updateStatus(id: Long, status: QueueStatus) = update(id) { it.copy(status = status) }
    override suspend fun markCancelLinkedAndApproved(id: Long, transactionId: Long) = update(id) {
        it.copy(queueKind = QueueKind.CANCEL_MATCHED, matchedTransactionId = transactionId, status = QueueStatus.APPROVED)
    }
    override suspend fun markAsTransferPair(id: Long, partnerId: Long) = update(id) {
        it.copy(queueKind = QueueKind.TRANSFER_PAIR, pairedQueueId = partnerId, parsedType = TransactionType.TRANSFER)
    }
    private fun update(id: Long, transform: (PendingTransactionEntity) -> PendingTransactionEntity) {
        state.value = state.value.map { if (it.id == id) transform(it) else it }
    }
}

class FakeTransactionRepository(transactions: List<TransactionEntity> = emptyList()) : TransactionRepository {
    val state = MutableStateFlow(transactions)
    private var nextId = (transactions.maxOfOrNull { it.id } ?: 0L) + 1
    override fun observeTransactionsInPeriod(spaceId: String, startMillis: Long, endExclusiveMillis: Long) = state.map { list ->
        list.filter {
            it.spaceId == spaceId && it.transactionDate >= startMillis && it.transactionDate < endExclusiveMillis &&
                it.syncStatus != SyncStatus.PENDING_DELETE
        }
    }
    override fun observeTransactionsInCategory(spaceId: String, categoryId: Long) = state.map { list ->
        list.filter { it.spaceId == spaceId && it.categoryId == categoryId && it.syncStatus != SyncStatus.PENDING_DELETE }
            .sortedWith(compareByDescending<TransactionEntity> { it.transactionDate }.thenByDescending { it.id })
    }
    override suspend fun getById(transactionId: Long) = state.value.firstOrNull { it.id == transactionId }
    override suspend fun getByRemoteId(remoteId: String) = state.value.firstOrNull { it.remoteId == remoteId }
    override suspend fun findCancelCandidatesByAmount(amount: Long, sinceMillis: Long) =
        state.value.filter { !it.isCanceled && it.amount == amount && it.transactionDate >= sinceMillis }
    override suspend fun findManualCancelCandidates(refundAmount: Long, sinceMillis: Long) =
        state.value.filter {
            !it.isCanceled && it.type == TransactionType.EXPENSE && it.syncStatus != SyncStatus.PENDING_DELETE &&
                it.amount >= refundAmount && it.transactionDate >= sinceMillis
        }.sortedWith(compareByDescending<TransactionEntity> { it.amount == refundAmount }.thenByDescending { it.transactionDate })
    override suspend fun insertTransaction(transaction: TransactionEntity): Long {
        val id = if (transaction.id == 0L) nextId++ else transaction.id
        state.value = state.value.filter { it.id != id } + transaction.copy(id = id)
        return id
    }
    override suspend fun insertTransactions(transactions: List<TransactionEntity>) {
        transactions.forEach { insertTransaction(it) }
    }
    override suspend fun markTransactionCanceled(transactionId: Long) = update(transactionId) {
        it.copy(isCanceled = true, syncStatus = SyncStatus.PENDING_UPLOAD)
    }
    override suspend fun restoreTransactionCanceled(transactionId: Long) = update(transactionId) {
        it.copy(isCanceled = false, syncStatus = SyncStatus.PENDING_UPLOAD)
    }
    override suspend fun applyPartialCancel(transactionId: Long, newAmount: Long, memo: String) = update(transactionId) {
        it.copy(amount = newAmount, memo = memo, syncStatus = SyncStatus.PENDING_UPLOAD)
    }
    override suspend fun markPendingDelete(transactionId: Long) = update(transactionId) { it.copy(syncStatus = SyncStatus.PENDING_DELETE) }
    override suspend fun renameAuthor(spaceId: String, oldName: String, newName: String) {
        state.value = state.value.map { if (it.spaceId == spaceId && it.authorName == oldName) it.copy(authorName = newName) else it }
    }
    override suspend fun deleteById(transactionId: Long) {
        state.value = state.value.filter { it.id != transactionId }
    }
    override suspend fun countUnsyncedInSpace(spaceId: String) =
        state.value.count { it.spaceId == spaceId && it.syncStatus != SyncStatus.SYNCED }
    private fun update(id: Long, transform: (TransactionEntity) -> TransactionEntity) {
        state.value = state.value.map { if (it.id == id) transform(it) else it }
    }
}

class FakeMealRepository : MealRepository {
    val state = MutableStateFlow<List<MealSavingLogEntity>>(emptyList())
    private var nextId = 1L
    private fun inPeriod(spaceId: String, start: Long, end: Long) =
        state.value.filter { it.spaceId == spaceId && it.occurredAt >= start && it.occurredAt < end }
    override fun observeMealLogsInPeriod(spaceId: String, startMillis: Long, endExclusiveMillis: Long) =
        state.map { inPeriod(spaceId, startMillis, endExclusiveMillis) }
    override suspend fun sumMealsInPeriod(spaceId: String, startMillis: Long, endExclusiveMillis: Long): MealPeriodTotal {
        val logs = inPeriod(spaceId, startMillis, endExclusiveMillis)
        return MealPeriodTotal(totalCount = logs.sumOf { it.count }, totalSaved = logs.sumOf { it.savedAmount })
    }
    override suspend fun insertMealLog(log: MealSavingLogEntity): Long {
        val id = nextId++
        state.value = state.value + log.copy(id = id)
        return id
    }
    override suspend fun deleteMealLog(id: Long) {
        state.value = state.value.filter { it.id != id }
    }
}

class FakeAutomationRuleRepository(
    ignored: List<IgnoredKeywordEntity> = emptyList(),
    merchantRules: List<MerchantCategoryRuleEntity> = emptyList()
) : AutomationRuleRepository {
    val ignoredState = MutableStateFlow(ignored)
    val merchantRuleState = MutableStateFlow(merchantRules)
    override fun observeIgnoredKeywords(): Flow<List<IgnoredKeywordEntity>> = ignoredState
    override suspend fun getIgnoredKeywordsOnce() = ignoredState.value
    override suspend fun insertIgnoredKeyword(entity: IgnoredKeywordEntity) {
        ignoredState.value = ignoredState.value + entity.copy(id = ignoredState.value.size + 1L)
    }
    override suspend fun deleteIgnoredKeyword(id: Long) {
        ignoredState.value = ignoredState.value.filter { it.id != id }
    }
    override suspend fun getAllMerchantRules() = merchantRuleState.value
    override fun observeMerchantRules() = merchantRuleState
    override suspend fun deleteMerchantRule(id: Long) {
        merchantRuleState.value = merchantRuleState.value.filter { it.id != id }
    }
    private var nextRuleId = (merchantRuleState.value.maxOfOrNull { it.id } ?: 0L) + 1
    // Room의 REPLACE처럼 같은 키워드는 지우고 새 ID로 다시 넣음 (최근 학습일수록 ID가 큼)
    override suspend fun upsertMerchantRule(rule: MerchantCategoryRuleEntity) {
        merchantRuleState.value = merchantRuleState.value.filter { it.merchantKeyword != rule.merchantKeyword } +
            rule.copy(id = nextRuleId++)
    }
}

/** 동기화 호출 기록용 */
class FakeSharedSyncRepository : SharedSyncRepository {
    val syncCalls = mutableListOf<Pair<UserTier, Boolean>>()
    var syncResult = true
    var canSync = true
    var sharingApproved: Boolean? = true
    override val syncStatusMessage: StateFlow<String> = MutableStateFlow("")
    override suspend fun syncIfEligible(userTier: UserTier, isRemoteShared: Boolean): Boolean {
        syncCalls += userTier to isRemoteShared
        return syncResult
    }
    override fun canSyncNow() = canSync
    override suspend fun isSharingApproved() = sharingApproved
    override suspend fun signInWithGoogleAccount(uiHost: Any?, manualGoogleEmail: String?, manualDisplayName: String?): Result<GoogleLoginResult> =
        Result.failure(UnsupportedOperationException())
    var pendingInvitation: GoogleLoginResult? = null
    var acceptInvitationName: String? = null
    override suspend fun acceptPendingInvitationIfSignedIn(preferredName: String?): Result<GoogleLoginResult?> {
        acceptInvitationName = preferredName
        return Result.success(pendingInvitation.also { pendingInvitation = null })
    }
    override suspend fun sendGoogleAccountInvitation(
        inviterEmail: String,
        inviterName: String,
        partnerGoogleEmail: String,
        partnerName: String,
        inviteCode: String
    ): Result<String> = Result.success(inviteCode)
    override suspend fun signOutGoogleAccount() = Unit
    override suspend fun syncUserProfileTierToCloud(email: String, displayName: String, tier: UserTier, inviteCode: String?, memberNamesCsv: String) = Unit
    override fun isValidInviteCode(code: String?) = code != null && code.matches(Regex("HB-[A-Z2-9]{4}-[A-Z2-9]{4}"))
    override fun generateInviteCode() = "HB-TEST-CODE"

    var roomInfo: SharedRoomInfo? = null
    val removedEmails = mutableListOf<String>()
    var left = false
    override suspend fun loadRoomMembers(): Result<SharedRoomInfo> =
        roomInfo?.let { Result.success(it) } ?: Result.failure(IllegalStateException("no room"))
    override suspend fun cancelInvitation(partnerEmail: String): Result<SharedRoomInfo> {
        removedEmails += partnerEmail
        return loadRoomMembers()
    }
    override suspend fun removeMember(memberEmail: String): Result<SharedRoomInfo> {
        removedEmails += memberEmail
        return loadRoomMembers()
    }
    override suspend fun leaveRoom(): Result<Unit> {
        left = true
        return Result.success(Unit)
    }
    var googleDisplayName: String? = null
    override fun currentGoogleDisplayName(): String? = googleDisplayName
    var updatedDisplayName: String? = null
    override suspend fun updateDisplayName(name: String): Result<Unit> {
        updatedDisplayName = name
        return Result.success(Unit)
    }
    var newOwnerEmail: String? = null
    override suspend fun transferOwnership(newOwnerEmail: String): Result<SharedRoomInfo> {
        this.newOwnerEmail = newOwnerEmail
        return loadRoomMembers()
    }
    var deleteAccountResult: Result<Unit> = Result.success(Unit)
    var deleteAccountCalls = 0
    override suspend fun deleteAccount(uiHost: Any?): Result<Unit> {
        deleteAccountCalls++
        return deleteAccountResult
    }
}

class FakeLocalDataResetter : LocalDataResetter {
    var wiped = false
    override fun wipeAllLocalData() { wiped = true }
}

class FakeKbQuickInquiryRepository(
    credentials: QuickInquiryCredentials = QuickInquiryCredentials(),
    var drafts: Result<List<ParsedNotificationDraft>> = Result.success(emptyList())
) : KbQuickInquiryRepository {
    override val credentialsFlow = MutableStateFlow(credentials)
    override fun saveCredentials(credentials: QuickInquiryCredentials) { credentialsFlow.value = credentials }
    override suspend fun fetchRecentTransactions(userRealName: String) = drafts
}

class CountingWidgetRefresher : MealWidgetRefresher {
    var count = 0
    override fun refresh() { count++ }
}

/** 보낸 알림을 기록만 하는 가짜 알림 */
class FakeAppNotifier : AppNotifier {
    val payments = mutableListOf<PendingPaymentAlert>()
    val batches = mutableListOf<Int>()
    val budgets = mutableListOf<BudgetAlert>()
    val stopped = mutableListOf<CollectionStopReason>()
    val canceledStops = mutableListOf<CollectionStopReason>()
    var activePendingIds: Set<Long>? = null
    /** false면 알림이 꺼진 휴대폰처럼 보내지 못함 */
    var canDeliver = true
    override fun notifyPendingPayment(alert: PendingPaymentAlert) { payments += alert }
    override fun notifyPendingBatch(count: Int) { batches += count }
    override fun cancelPendingExcept(activePendingIds: Set<Long>) { this.activePendingIds = activePendingIds }
    override fun notifyBudget(alert: BudgetAlert): Boolean {
        if (canDeliver) budgets += alert
        return canDeliver
    }
    override fun notifyCollectionStopped(reason: CollectionStopReason): Boolean {
        if (canDeliver) stopped += reason
        return canDeliver
    }
    override fun cancelCollectionStopped(reason: CollectionStopReason) { canceledStops += reason }
    var csvFailures = 0
    override fun notifyCsvExportFailed() { csvFailures++ }
    override fun cancelCsvExportFailed() = Unit
}

class FakeCsvScheduleRepository(schedule: CsvSchedule = CsvSchedule()) : CsvScheduleRepository {
    override val scheduleFlow = MutableStateFlow(schedule)
    override suspend fun update(transform: (CsvSchedule) -> CsvSchedule): CsvSchedule {
        scheduleFlow.value = transform(scheduleFlow.value)
        return scheduleFlow.value
    }
}

class FakeBackgroundTaskScheduler : BackgroundTaskScheduler {
    /** 마지막으로 예약한 CSV 저장 시각 (null이면 취소) */
    var csvRunAt: Long? = null
    override fun applyCsvSchedule(runAtMillis: Long?) { csvRunAt = runAtMillis }
    override fun ensureCsvSchedule(runAtMillis: Long) { if (csvRunAt == null) csvRunAt = runAtMillis }
    override fun ensurePeriodicSync() = Unit
    override fun applyKbAutoInquiry(enabled: Boolean, intervalHours: Int) = Unit
    override fun ensurePeriodicStatusCheck() = Unit
}

class FakeAlertStateRepository : AlertStateRepository {
    val budget = mutableMapOf<String, BudgetAlertRecord>()
    var collection = CollectionAlertState()
    override suspend fun getLastBudgetAlert(spaceId: String) = budget[spaceId]
    override suspend fun setLastBudgetAlert(spaceId: String, record: BudgetAlertRecord) { budget[spaceId] = record }
    override suspend fun getCollectionState() = collection
    override suspend fun setCollectionState(state: CollectionAlertState) { collection = state }
}

class FakePocketRepository(entries: List<PocketEntryEntity> = emptyList()) : PocketRepository {
    val state = MutableStateFlow(entries)
    private var nextId = (entries.maxOfOrNull { it.id } ?: 0L) + 1
    override fun observeEntries(): Flow<List<PocketEntryEntity>> =
        state.map { list -> list.sortedWith(compareByDescending<PocketEntryEntity> { it.occurredAt }.thenByDescending { it.id }) }
    override suspend fun upsert(entry: PocketEntryEntity): Long {
        val id = if (entry.id == 0L) nextId++ else entry.id
        state.value = state.value.filter { it.id != id } + entry.copy(id = id)
        return id
    }
    override suspend fun delete(id: Long) {
        state.value = state.value.filter { it.id != id }
    }
}
