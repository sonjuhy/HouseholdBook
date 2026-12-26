package com.budget.householdbook.domain.usecase

import com.budget.householdbook.core.common.BillingCycleCalculator
import com.budget.householdbook.core.database.AppDatabase
import com.budget.householdbook.core.datastore.AppUserSettings
import com.budget.householdbook.data.local.entity.CategoryEntity
import com.budget.householdbook.data.local.entity.LedgerSpaceEntity
import com.budget.householdbook.data.local.entity.PendingTransactionEntity
import com.budget.householdbook.data.local.entity.PocketEntryEntity
import com.budget.householdbook.data.local.entity.TransactionEntity
import com.budget.householdbook.domain.model.BudgetAlertLevel
import com.budget.householdbook.domain.model.IngestionSource
import com.budget.householdbook.domain.model.PocketDirection
import com.budget.householdbook.domain.model.QueueKind
import com.budget.householdbook.domain.model.QueueStatus
import com.budget.householdbook.domain.model.SecondPocket
import com.budget.householdbook.domain.model.SpaceType
import com.budget.householdbook.domain.model.TransactionType
import com.budget.householdbook.domain.model.pocketBalance
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** 비상금: 넣기·꺼내기, 개인 용돈 예산과의 연결, 대기내역에서 저장 */
class PocketUseCasesTest {

    private val shared = AppDatabase.SPACE_ID_SHARED
    private val personal = AppDatabase.SPACE_ID_PERSONAL
    private val zone = ZoneId.systemDefault()
    private val today = LocalDate.of(2026, 12, 22)

    private val sharedSpace = LedgerSpaceEntity(id = shared, name = "공통", type = SpaceType.SHARED, billingStartDay = 1, targetBudgetAmount = 100_000)
    private val personalSpace = LedgerSpaceEntity(id = personal, name = "용돈", type = SpaceType.PERSONAL, billingStartDay = 1, targetBudgetAmount = 100_000)

    private val settings = FakeSettingsRepository(AppUserSettings(currentSpaceId = shared))
    private val spaces = FakeLedgerSpaceRepository(listOf(sharedSpace, personalSpace))
    private val categories = FakeCategoryRepository(listOf(CategoryEntity(id = 1, spaceId = shared, name = "식비")))
    private val transactions = FakeTransactionRepository()
    private val pending = FakePendingQueueRepository()
    private val rules = FakeAutomationRuleRepository()
    private val sync = FakeSharedSyncRepository()
    private val pocket = FakePocketRepository()
    private val save = SavePocketEntryUseCase(pocket)

    private fun millis(date: LocalDate) = date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
    private fun entry(direction: PocketDirection, amount: Long, linked: Boolean, date: LocalDate = today) =
        PocketEntryEntity(direction = direction, amount = amount, linkedToPersonal = linked, title = "", occurredAt = millis(date))

    private fun expense(id: Long, amount: Long, spaceId: String = personal) = TransactionEntity(
        id = id, remoteId = "r$id", spaceId = spaceId, type = TransactionType.EXPENSE, amount = amount, categoryId = 1,
        merchantOrTitle = "가게", transactionDate = millis(today)
    )

    private suspend fun assertRejected(block: suspend () -> Unit) {
        try {
            block()
        } catch (_: IllegalArgumentException) {
            return
        }
        fail("거절되어야 함")
    }

    @Test
    fun `잔액은 달이 바뀌어도 이어지고 잔액보다 많이 꺼낼 수 없다`() = runTest {
        save(0, PocketDirection.DEPOSIT, 300_000, false, "처음", millis(today.minusMonths(5)))
        save(0, PocketDirection.WITHDRAW, 100_000, false, " 병원 ", millis(today))
        assertEquals(200_000L, pocket.state.value.pocketBalance())
        assertEquals("병원", pocket.state.value.last().title)

        assertRejected { save(0, PocketDirection.WITHDRAW, 200_001, false, "", millis(today)) }
        assertRejected { save(0, PocketDirection.DEPOSIT, 0, false, "", millis(today)) }
        assertRejected { save(99, PocketDirection.DEPOSIT, 1_000, false, "", millis(today)) }

        // 수정은 고치기 전 기록을 뺀 잔액(300,000)까지
        val withdrawId = pocket.state.value.last().id
        save(withdrawId, PocketDirection.WITHDRAW, 300_000, false, "병원", millis(today))
        assertEquals(0L, pocket.state.value.pocketBalance())
        assertEquals(2, pocket.state.value.size)
    }

    @Test
    fun `용돈에서 옮긴 돈은 그 주기의 개인 용돈에서만 빠진다`() {
        val period = BillingCycleCalculator.calculatePeriod(today, 1, 0, zone)
        val entries = listOf(
            entry(PocketDirection.DEPOSIT, 30_000, linked = true),
            entry(PocketDirection.WITHDRAW, 10_000, linked = true),
            entry(PocketDirection.DEPOSIT, 500_000, linked = false),
            entry(PocketDirection.DEPOSIT, 70_000, linked = true, date = LocalDate.of(2026, 11, 30))
        )
        assertEquals(20_000L, entries.movedToPocketFrom(personalSpace, period))
        assertEquals(0L, entries.movedToPocketFrom(sharedSpace, period))

        val budget = CalculateBudgetSummaryUseCase()(personalSpace, period, listOf(expense(1, 40_000)), emptyList(), movedToPersonalPocket = 20_000)
        assertEquals(80_000L, budget.availableBudgetAmount)
        assertEquals(40_000L, budget.remainingBudgetAmount)
        // 옮긴 돈은 지출이 아님
        assertEquals(40_000L, budget.totalSpentAmount)
        assertEquals(0.5f, budget.budgetUsageRatio, 0.001f)
    }

    @Test
    fun `비상금으로 옮기면 예산 알림도 줄어든 금액을 기준으로 온다`() = runTest {
        val notifier = FakeAppNotifier()
        val check = CheckBudgetAlertUseCase(spaces, transactions, pocket, FakeAlertStateRepository(), notifier, FakeCategoryRepository())
        transactions.state.value = listOf(expense(1, 50_000))
        check(personal, today)
        assertTrue(notifier.budgets.isEmpty())

        pocket.state.value = listOf(entry(PocketDirection.DEPOSIT, 40_000, linked = true))
        check(personal, today)
        assertEquals(BudgetAlertLevel.WARNING, notifier.budgets.single().level)
        assertEquals(10_000L, notifier.budgets.single().remaining)

        // 예산을 모두 옮겼으면 쓴 돈은 전부 초과
        pocket.state.value = listOf(entry(PocketDirection.DEPOSIT, 100_000, linked = true))
        check(personal, today)
        assertEquals(BudgetAlertLevel.EXCEEDED, notifier.budgets.last().level)
    }

    @Test
    fun `대기내역에서 비상금으로 저장하면 장부에 남지 않고 잔액만 바뀐다`() = runTest {
        val approve = ApprovePendingItemUseCase(ImmediateTransactionRunner(), pending, transactions, spaces, rules, settings, sync, pocket, categories)
        fun item(id: Long, kind: QueueKind = QueueKind.NORMAL, type: TransactionType = TransactionType.EXPENSE) = PendingTransactionEntity(
            id = id, sourceType = IngestionSource.APP_NOTIFICATION, sourceAppName = "KB Pay", rawText = "안과",
            parsedAmount = 42_000, parsedType = type, parsedMerchant = "안과", occurredAt = millis(today), queueKind = kind,
            suggestedSpaceId = SecondPocket.DESTINATION_ID, dedupHash = "h$id"
        )
        pending.state.value = listOf(
            item(1),
            item(2, QueueKind.CANCEL_UNMATCHED, TransactionType.TRANSFER),
            item(3, type = TransactionType.TRANSFER)
        )

        approve(1, SecondPocket.DESTINATION_ID, TransactionType.EXPENSE, 42_000, "안과", "", 0L, null)
        assertEquals(-42_000L, pocket.state.value.pocketBalance())
        approve(2, SecondPocket.DESTINATION_ID, TransactionType.TRANSFER, 42_000, "안과", "", 0L, null)
        assertEquals(0L, pocket.state.value.pocketBalance())

        assertTrue(transactions.state.value.isEmpty())
        assertTrue(sync.syncCalls.isEmpty())
        assertEquals(listOf(QueueStatus.APPROVED, QueueStatus.APPROVED), pending.state.value.filter { it.id != 3L }.map { it.status })

        // 일괄 승인은 넣기인지 꺼내기인지 모르는 이체 항목을 남겨둠
        val approveAll = ApproveAllPendingItemsUseCase(
            pending, categories, approve,
            ApplyMatchedCancelUseCase(ImmediateTransactionRunner(), pending, transactions, SyncSharedChangesUseCase(settings, spaces, sync))
        )
        approveAll()
        assertEquals(QueueStatus.PENDING, pending.state.value.first { it.id == 3L }.status)
        assertEquals(2, pocket.state.value.size)
    }
}
