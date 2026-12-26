package com.budget.householdbook.domain.usecase

import com.budget.householdbook.core.common.BillingCycleCalculator
import com.budget.householdbook.core.database.AppDatabase
import com.budget.householdbook.core.datastore.AppUserSettings
import com.budget.householdbook.data.local.entity.CategoryEntity
import com.budget.householdbook.data.local.entity.LedgerSpaceEntity
import com.budget.householdbook.data.local.entity.PendingTransactionEntity
import com.budget.householdbook.data.local.entity.TransactionEntity
import com.budget.householdbook.domain.model.AnalysisQuery
import com.budget.householdbook.domain.model.CategoryDefaults
import com.budget.householdbook.domain.model.FixedCost
import com.budget.householdbook.domain.model.IngestionSource
import com.budget.householdbook.domain.model.PocketDirection
import com.budget.householdbook.domain.model.SharedPocket
import com.budget.householdbook.domain.model.SharedPocketMove
import com.budget.householdbook.domain.model.SpaceType
import com.budget.householdbook.domain.model.SpendArea
import com.budget.householdbook.domain.model.SyncStatus
import com.budget.householdbook.domain.model.TransactionType
import com.budget.householdbook.domain.model.UserTier
import com.budget.householdbook.domain.model.isSharedPocketRoot
import com.budget.householdbook.domain.model.sharedPocketCategories
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** 공용 비상금: 달이 바뀌어도 이어지는 잔액, 생활비 예산과의 관계, 분석의 영역 필터 */
class SharedPocketTest {

    private val shared = AppDatabase.SPACE_ID_SHARED
    private val zone = ZoneId.systemDefault()
    private val today = LocalDate.of(2026, 12, 25)
    private val space = LedgerSpaceEntity(
        id = shared, name = "공통 생활비", type = SpaceType.SHARED, targetBudgetAmount = 1_000_000L, isRemoteShared = true
    )
    private val period = BillingCycleCalculator.calculatePeriod(baseDate = today, billingStartDay = 1, monthOffset = 0)

    private val food = CategoryEntity(id = 1, spaceId = shared, name = "식비", sortOrder = 1, remoteId = "cat-food")
    private val grocery = CategoryEntity(id = 2, spaceId = shared, parentId = 1, name = "식재료", sortOrder = 1, remoteId = "cat-grocery")
    private val fixed = CategoryEntity(id = 20, spaceId = shared, name = "고정비", sortOrder = 9, remoteId = FixedCost.ROOT_REMOTE_ID)
    private val rent = CategoryEntity(id = 21, spaceId = shared, parentId = 20, name = "월세", sortOrder = 1, remoteId = "cat-rent")
    private val root = CategoryEntity(id = 30, spaceId = shared, name = SharedPocket.ROOT_NAME, sortOrder = 10, remoteId = SharedPocket.ROOT_REMOTE_ID)
    private val moves = SharedPocketMove.entries.mapIndexed { index, move ->
        CategoryEntity(
            id = 31L + index, spaceId = shared, parentId = 30, name = move.categoryName,
            transactionType = TransactionType.TRANSFER, sortOrder = index + 1, remoteId = move.remoteId
        )
    }
    private val all = listOf(food, grocery, fixed, rent, root) + moves
    private fun moveId(move: SharedPocketMove) = 31L + move.ordinal

    private fun millis(date: LocalDate) = date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

    private fun tx(
        id: Long, amount: Long, categoryId: Long, subCategoryId: Long? = null,
        type: TransactionType = TransactionType.EXPENSE, date: LocalDate = LocalDate.of(2026, 12, 5), canceled: Boolean = false
    ) = TransactionEntity(
        id = id, remoteId = "r$id", spaceId = shared, type = type, amount = amount, categoryId = categoryId,
        subCategoryId = subCategoryId, merchantOrTitle = "t$id", isCanceled = canceled, transactionDate = millis(date)
    )

    private fun move(id: Long, amount: Long, move: SharedPocketMove, date: LocalDate = LocalDate.of(2026, 12, 5)) =
        tx(id, amount, 30, moveId(move), TransactionType.TRANSFER, date)

    private inner class Fixture(initial: List<CategoryEntity> = listOf(food, grocery)) {
        val categories = FakeCategoryRepository(initial)
        val transactions = FakeTransactionRepository()
        val sync = FakeSharedSyncRepository()
        val settings = FakeSettingsRepository(AppUserSettings(currentSpaceId = shared, userTier = UserTier.PRO))
        val spaces = FakeLedgerSpaceRepository(listOf(space))
        val syncShared = SyncSharedChangesUseCase(settings, spaces, sync)
        val save = SaveSharedPocketEntryUseCase(categories, transactions, settings, syncShared)
        fun summary() = summarizeSharedPocket(transactions.state.value, categories.state.value, period)
        suspend fun add(direction: PocketDirection, amount: Long, linked: Boolean, title: String = "", id: Long = 0L) =
            save(id, direction, amount, linked, title, millis(today), 100)
    }

    private suspend fun assertRejected(block: suspend () -> Unit) {
        try {
            block()
        } catch (_: IllegalArgumentException) {
            return
        }
        fail("거절되어야 함")
    }

    @Test
    fun `잔액은 지난달 기록까지 이어지고 이번 달에 넣고 쓴 돈은 따로 센다`() {
        val november = LocalDate.of(2026, 11, 10)
        val summary = summarizeSharedPocket(
            listOf(
                move(1, 500_000, SharedPocketMove.FROM_OUTSIDE, november),
                tx(2, 80_000, 30, date = november),
                move(3, 100_000, SharedPocketMove.FROM_LIVING),
                tx(4, 42_000, 30),
                move(5, 30_000, SharedPocketMove.TO_LIVING),
                tx(6, 10_000, 30, canceled = true),
                // 유형과 세부 분류가 맞지 않는 거래는 비상금 기록이 아님
                tx(7, 9_999, 30, type = TransactionType.TRANSFER)
            ),
            all, period
        )

        assertEquals(500_000L - 80_000 + 100_000 - 42_000 - 30_000, summary.balance)
        assertEquals(100_000L, summary.depositedInPeriod)
        assertEquals(42_000L, summary.spentInPeriod)
        assertEquals(30_000L, summary.movedToLivingInPeriod)
        assertEquals(listOf(5L, 4L, 3L, 2L, 1L), summary.entries.map { it.entry.id })
        assertEquals(listOf(true, false, true, false, false), summary.entries.map { it.entry.linkedToPersonal })
    }

    @Test
    fun `비상금으로 쓴 돈은 예산에서 빠지지 않고 생활비에서 넣은 돈만 남은 예산을 줄인다`() {
        val summary = CalculateBudgetSummaryUseCase()(
            space, period,
            listOf(
                tx(1, 100_000, 1, 2),
                tx(2, 700_000, 20, 21),
                tx(3, 42_000, 30),
                move(4, 200_000, SharedPocketMove.FROM_LIVING),
                move(5, 300_000, SharedPocketMove.FROM_OUTSIDE),
                move(6, 50_000, SharedPocketMove.TO_LIVING),
                tx(7, 5_000, 1, type = TransactionType.TRANSFER)
            ),
            all
        )

        assertEquals(100_000L, summary.totalSpentAmount)
        assertEquals(700_000L, summary.fixedCostAmount)
        assertEquals(42_000L, summary.pocketSpentAmount)
        assertEquals(150_000L, summary.movedToPocketAmount)
        assertEquals(1_000_000L - 150_000 - 100_000, summary.remainingBudgetAmount)
        assertEquals(5_000L, summary.totalTransferAmount)
        assertEquals(listOf("식비"), summary.categorySpendSummaries.map { it.parentCategory.name })
    }

    @Test
    fun `예산 알림은 비상금으로 쓴 돈을 세지 않고 생활비에서 넣은 돈만큼 예산을 줄여 본다`() = runTest {
        val notifier = FakeAppNotifier()
        val transactions = FakeTransactionRepository(listOf(tx(1, 990_000, 30), tx(2, 500_000, 1, 2)))
        val check = CheckBudgetAlertUseCase(
            FakeLedgerSpaceRepository(listOf(space)), transactions, FakePocketRepository(),
            FakeAlertStateRepository(), notifier, FakeCategoryRepository(all)
        )

        check(shared, today)
        assertTrue(notifier.budgets.isEmpty())

        transactions.insertTransaction(move(3, 400_000, SharedPocketMove.FROM_LIVING))
        check(shared, today)
        assertEquals(500_000L, notifier.budgets.single().spent)
        assertEquals(100_000L, notifier.budgets.single().remaining)
    }

    @Test
    fun `처음 넣을 때 분류가 한 번만 생기고 함께 쓰는 사람에게 올릴 표시가 된다`() = runTest {
        val f = Fixture()
        f.add(PocketDirection.DEPOSIT, 300_000, linked = false)
        f.add(PocketDirection.DEPOSIT, 50_000, linked = true)
        f.add(PocketDirection.WITHDRAW, 42_000, linked = false, title = " 안과 ")
        f.add(PocketDirection.WITHDRAW, 8_000, linked = true)

        val created = f.categories.state.value.single { it.isSharedPocketRoot() }
        assertEquals(4, f.categories.state.value.count { it.id == created.id || it.parentId == created.id })
        assertEquals(SyncStatus.PENDING_UPLOAD, created.syncStatus)
        assertTrue(f.transactions.state.value.all { it.syncStatus == SyncStatus.PENDING_UPLOAD && it.spaceId == shared })
        assertEquals(4, f.sync.syncCalls.size)

        val summary = f.summary()
        assertEquals(300_000L, summary.balance)
        assertEquals(42_000L, summary.spentInPeriod)
        assertEquals(setOf("비상금 넣기", "안과", "생활비로 옮기기"), summary.entries.map { it.entry.title }.toSet())
    }

    @Test
    fun `잔액보다 많이 꺼낼 수 없고 고칠 때는 고치기 전 기록을 뺀 잔액으로 본다`() = runTest {
        val f = Fixture()
        f.add(PocketDirection.DEPOSIT, 100_000, linked = false)
        assertRejected { f.add(PocketDirection.WITHDRAW, 100_001, linked = false) }
        assertRejected { f.add(PocketDirection.DEPOSIT, 0, linked = false) }

        f.add(PocketDirection.WITHDRAW, 60_000, linked = false, title = "안과")
        val spent = f.transactions.state.value.single { it.type == TransactionType.EXPENSE }
        f.add(PocketDirection.WITHDRAW, 100_000, linked = true, title = "안과", id = spent.id)

        val edited = f.transactions.getById(spent.id)!!
        assertEquals(spent.remoteId, edited.remoteId)
        assertEquals(TransactionType.TRANSFER, edited.type)
        assertEquals(0L, f.summary().balance)
        assertEquals(2, f.transactions.state.value.size)
        assertRejected { f.add(PocketDirection.WITHDRAW, 1, linked = false, id = 999) }
    }

    @Test
    fun `두 휴대폰에서 따로 시작한 공용 비상금은 동기화하면 하나로 합쳐진다`() = runTest {
        val a = Fixture()
        val b = Fixture()
        a.add(PocketDirection.DEPOSIT, 100_000, linked = false)
        b.add(PocketDirection.DEPOSIT, 50_000, linked = true)

        val fromA = SharedCategorySync(a.categories).toUpload(emptyMap()).map { it.second }
        SharedCategorySync(b.categories).applyRemote(fromA, isFullSnapshot = true)

        val merged = b.categories.state.value.filter { !it.isArchived }.single { it.isSharedPocketRoot() }
        assertEquals(3, b.categories.state.value.count { !it.isArchived && it.parentId == merged.id })
        assertEquals(50_000L, b.summary().balance)
    }

    @Test
    fun `비상금 분류는 저절로 골라지지 않고 넣기용 세부 분류는 고르지 않는다`() {
        val onlyPocketLast = listOf(root.copy(sortOrder = 0), food, grocery) + moves
        assertEquals(1L, CategoryDefaults.pick(onlyPocketLast, TransactionType.EXPENSE, null, null).first)
        assertEquals(30L to null, CategoryDefaults.pick(all, TransactionType.EXPENSE, 30, null))
    }

    @Test
    fun `대기내역에서 공용 비상금으로 저장하면 잔액에서 빠지고 가게 분류로 배우지 않는다`() = runTest {
        val f = Fixture(all)
        val pending = FakePendingQueueRepository()
        val rules = FakeAutomationRuleRepository()
        val approve = ApprovePendingItemUseCase(
            ImmediateTransactionRunner(), pending, f.transactions, f.spaces, rules, f.settings, f.sync, FakePocketRepository(), f.categories
        )
        fun item(id: Long) = PendingTransactionEntity(
            id = id, sourceType = IngestionSource.APP_NOTIFICATION, sourceAppName = "신한카드", rawText = "안과",
            parsedAmount = 42_000, parsedType = TransactionType.EXPENSE, parsedMerchant = "안과", occurredAt = millis(today),
            suggestedSpaceId = shared, dedupHash = "h$id"
        )
        pending.state.value = listOf(item(1), item(2))

        approve(1, shared, TransactionType.EXPENSE, 42_000, "안과", "", 30, null)
        // 이미 결제한 돈이라 잔액보다 커도 저장하고 마이너스로 보여줌
        assertEquals(-42_000L, f.summary().balance)
        assertTrue(rules.getAllMerchantRules().isEmpty())

        approve(2, shared, TransactionType.EXPENSE, 42_000, "안과", "", 1, 2)
        assertEquals(1, rules.getAllMerchantRules().size)
    }

    @Test
    fun `홈 구독은 공통 생활비에서만 공용 비상금을 채운다`() = runTest {
        val personal = LedgerSpaceEntity(id = AppDatabase.SPACE_ID_PERSONAL, name = "용돈", type = SpaceType.PERSONAL)
        fun observe(spaceId: String) = ObserveHouseholdOverviewUseCase(
            FakeSettingsRepository(AppUserSettings(currentSpaceId = spaceId)), FakeLedgerSpaceRepository(listOf(space, personal)),
            FakeCategoryRepository(all), FakePendingQueueRepository(), FakeAutomationRuleRepository(),
            // 1년 전 기록도 잔액에 들어감
            FakeTransactionRepository(listOf(move(1, 500_000, SharedPocketMove.FROM_OUTSIDE, LocalDate.now().minusYears(1)))),
            FakeMealRepository(), FakePocketRepository(), FakeKbQuickInquiryRepository(), FakeSharedSyncRepository(),
            CalculateBudgetSummaryUseCase(), CalculateFixedCostUseCase()
        )

        assertEquals(500_000L, observe(shared)(flowOf(0)).first().sharedPocket.balance)
        assertEquals(0L, observe(personal.id)(flowOf(0)).first().sharedPocket.balance)
    }

    // ---- 분석의 영역 필터 ----

    private val analysisTxs = listOf(
        tx(1, 100_000, 1, 2),
        tx(2, 700_000, 20, 21),
        tx(3, 10_000, 20, null),
        tx(4, 40_000, 30),
        move(5, 300_000, SharedPocketMove.FROM_LIVING),
        tx(6, 700_000, 20, 21, date = LocalDate.of(2026, 11, 5)),
        tx(7, 60_000, 30, date = LocalDate.of(2026, 11, 5))
    )

    private fun analyze(areas: Set<SpendArea>, type: TransactionType = TransactionType.EXPENSE, target: LedgerSpaceEntity = space, from: Int = 0) =
        CalculateLedgerAnalysisUseCase()(AnalysisQuery(type, from, 0, areas = areas), target, analysisTxs, all, today)

    @Test
    fun `전체는 세 영역으로 나뉘고 비상금에 넣은 돈은 지출이 아니다`() {
        val result = analyze(SpendArea.entries.toSet(), from = -1)

        assertEquals(1_610_000L, result.totalAmount)
        assertEquals(listOf(SpendArea.FIXED, SpendArea.LIVING, SpendArea.POCKET), result.areas.map { it.area })
        assertEquals(listOf(1_410_000L, 100_000L, 100_000L), result.areas.map { it.amount })
        assertEquals(listOf(60_000L, 40_000L), result.areas.last().monthlyAmounts)
        // 월별 합계는 영역을 더한 것과 같음
        assertEquals(result.months.map { it.amount }, result.months.indices.map { i -> result.areas.sumOf { it.monthlyAmounts[i] } })
    }

    @Test
    fun `고른 영역만 세고 고정비만 고르면 항목별로 보여준다`() {
        val mixed = analyze(setOf(SpendArea.LIVING, SpendArea.POCKET))
        assertEquals(140_000L, mixed.totalAmount)
        assertEquals(setOf(SpendArea.LIVING, SpendArea.POCKET), mixed.categories.map { it.area }.toSet())

        val fixedOnly = analyze(setOf(SpendArea.FIXED))
        assertEquals(710_000L, fixedOnly.totalAmount)
        assertEquals(listOf("월세" to 700_000L, "그 외" to 10_000L), fixedOnly.categories.map { it.name to it.amount })
        assertEquals(21L, fixedOnly.categoryIdByTransaction[2L])

        val pocketOnly = analyze(setOf(SpendArea.POCKET))
        assertEquals(listOf(4L), pocketOnly.transactions.map { it.id })
        assertFalse(pocketOnly.transactions.any { it.type == TransactionType.TRANSFER })
    }

    @Test
    fun `수입과 개인 용돈에는 영역 필터를 적용하지 않는다`() {
        assertTrue(analyze(setOf(SpendArea.FIXED), type = TransactionType.INCOME).areas.isEmpty())

        val personal = analyze(setOf(SpendArea.FIXED), target = space.copy(type = SpaceType.PERSONAL))
        assertEquals(850_000L, personal.totalAmount)
        assertTrue(personal.areas.isEmpty())
        assertNull(personal.categories.first().area)
    }

    @Test
    fun `비상금 분류가 없으면 어떤 거래도 비상금이 아니다`() {
        val none = listOf(food, grocery).sharedPocketCategories()
        assertNull(none.rootId)
        assertFalse(none.isSpend(tx(1, 1_000, 1)))
        assertNull(none.balanceChange(tx(1, 1_000, 30)))
    }
}
