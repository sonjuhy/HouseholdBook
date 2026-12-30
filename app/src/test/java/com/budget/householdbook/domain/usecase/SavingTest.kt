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
import com.budget.householdbook.domain.model.IngestionSource
import com.budget.householdbook.domain.model.Saving
import com.budget.householdbook.domain.model.SavingMove
import com.budget.householdbook.domain.model.SpaceType
import com.budget.householdbook.domain.model.SyncStatus
import com.budget.householdbook.domain.model.TransactionType
import com.budget.householdbook.domain.model.UserTier
import com.budget.householdbook.domain.model.isSavingRoot
import com.budget.householdbook.domain.model.savingCategories
import com.budget.householdbook.domain.model.savingItems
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

/** 저축: 항목별로 달마다 쌓이는 돈, 쓴 돈·예산과의 관계, 대기내역과 분석 */
class SavingTest {

    private val shared = AppDatabase.SPACE_ID_SHARED
    private val today = LocalDate.of(2026, 12, 25)
    private val november = LocalDate.of(2026, 11, 10)
    private val space = LedgerSpaceEntity(
        id = shared, name = "공통 생활비", type = SpaceType.SHARED, targetBudgetAmount = 1_000_000L, isRemoteShared = true
    )
    private val period = BillingCycleCalculator.calculatePeriod(baseDate = today, billingStartDay = 1, monthOffset = 0)

    private val food = CategoryEntity(id = 1, spaceId = shared, name = "식비", sortOrder = 1, remoteId = "cat-food")
    private val grocery = CategoryEntity(id = 2, spaceId = shared, parentId = 1, name = "식재료", sortOrder = 1, remoteId = "cat-grocery")
    private val root = CategoryEntity(
        id = 40, spaceId = shared, name = Saving.ROOT_NAME, transactionType = TransactionType.TRANSFER, sortOrder = 11, remoteId = Saving.ROOT_REMOTE_ID
    )
    private val deposit = CategoryEntity(
        id = 41, spaceId = shared, parentId = 40, name = "적금", transactionType = TransactionType.TRANSFER, sortOrder = 1, remoteId = "cat-deposit"
    )
    private val trip = deposit.copy(id = 42, name = "여행", sortOrder = 2, remoteId = "cat-trip")
    private val moves = SavingMove.entries.filter { it.categoryName != null }.map { move ->
        CategoryEntity(
            id = moveId(move), spaceId = shared, parentId = 40, name = move.categoryName!!,
            transactionType = TransactionType.TRANSFER, sortOrder = 1_000 + move.ordinal, remoteId = move.remoteId
        )
    }
    private val all = listOf(food, grocery, root, deposit, trip) + moves
    private fun moveId(move: SavingMove) = if (move == SavingMove.FROM_OUTSIDE) 40L else 50L + move.ordinal

    private fun millis(date: LocalDate) = date.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun tx(
        id: Long, amount: Long, categoryId: Long, subCategoryId: Long? = null,
        type: TransactionType = TransactionType.EXPENSE, date: LocalDate = LocalDate.of(2026, 12, 5), canceled: Boolean = false
    ) = TransactionEntity(
        id = id, remoteId = "r$id", spaceId = shared, type = type, amount = amount, categoryId = categoryId,
        subCategoryId = subCategoryId, merchantOrTitle = "t$id", isCanceled = canceled, transactionDate = millis(date)
    )

    private fun move(id: Long, amount: Long, move: SavingMove, itemId: Long? = 41, date: LocalDate = LocalDate.of(2026, 12, 5), canceled: Boolean = false) =
        tx(id, amount, moveId(move), itemId, TransactionType.TRANSFER, date, canceled)

    private inner class Fixture(initial: List<CategoryEntity> = all) {
        val categories = FakeCategoryRepository(initial)
        val transactions = FakeTransactionRepository()
        val sync = FakeSharedSyncRepository()
        val rules = FakeAutomationRuleRepository()
        val pending = FakePendingQueueRepository()
        val settings = FakeSettingsRepository(AppUserSettings(currentSpaceId = shared, userTier = UserTier.PRO))
        val spaces = FakeLedgerSpaceRepository(listOf(space))
        val syncShared = SyncSharedChangesUseCase(settings, spaces, sync)
        val save = SaveSavingEntryUseCase(categories, transactions, settings, syncShared)
        val saveItem = SaveSharedItemUseCase(
            categories, rules, AddCategoryUseCase(categories, syncShared), UpdateCategoryUseCase(categories, syncShared)
        )
        val approve = ApprovePendingItemUseCase(
            ImmediateTransactionRunner(), pending, transactions, spaces, rules, settings, sync, FakePocketRepository(), categories
        )
        fun summary() = summarizeSaving(transactions.state.value, categories.state.value, emptyList(), period)
        suspend fun add(move: SavingMove, amount: Long, itemId: Long? = 41, title: String = "", id: Long = 0L) =
            save(id, move, itemId, amount, title, millis(today), 100)
    }

    private fun item(id: Long, type: TransactionType, merchant: String = "정기적금") = PendingTransactionEntity(
        id = id, sourceType = IngestionSource.APP_NOTIFICATION, sourceAppName = "KB", rawText = merchant,
        parsedAmount = 500_000, parsedType = type, parsedMerchant = merchant, occurredAt = millis(today),
        suggestedSpaceId = shared, suggestedCategoryId = 40, suggestedSubCategoryId = 41, dedupHash = "h$id"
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
    fun `항목별로 지난달까지 모은 돈이 쌓이고 이번 달에 넣은 돈은 따로 센다`() {
        val summary = summarizeSaving(
            listOf(
                move(1, 5_000_000, SavingMove.FROM_OUTSIDE, date = november),
                move(2, 500_000, SavingMove.FROM_OUTSIDE),
                move(3, 100_000, SavingMove.FROM_LIVING, itemId = 42),
                move(4, 30_000, SavingMove.TO_LIVING, itemId = 42),
                move(5, 1_000_000, SavingMove.TO_OUTSIDE),
                move(6, 70_000, SavingMove.FROM_OUTSIDE, itemId = null),
                // 지운 항목의 기록은 '그 외'로 남음
                move(7, 20_000, SavingMove.FROM_OUTSIDE, itemId = 999, date = november),
                move(8, 9_999, SavingMove.FROM_OUTSIDE, canceled = true),
                tx(9, 8_888, 40, 41, TransactionType.INCOME),
                tx(10, 7_777, 1, 2)
            ),
            all, emptyList(), period
        )

        assertEquals(listOf("적금" to 4_500_000L, "여행" to 70_000L), summary.items.map { it.category.name to it.balance })
        assertEquals(listOf(500_000L, 100_000L), summary.items.map { it.depositedInPeriod })
        assertEquals(90_000L, summary.otherBalance)
        assertEquals(70_000L, summary.otherDepositedInPeriod)
        assertEquals(4_660_000L, summary.totalBalance)
        assertEquals(670_000L, summary.depositedInPeriod)
        assertEquals(1_030_000L, summary.withdrawnInPeriod)
        assertEquals(listOf(6L, 5L, 4L, 3L, 2L, 7L, 1L), summary.entries.map { it.id })
        assertTrue(summary.isInUse)
    }

    @Test
    fun `저축은 쓴 돈이 아니고 생활비에서 넣은 돈만 남은 예산을 줄인다`() {
        val summary = CalculateBudgetSummaryUseCase()(
            space, period,
            listOf(
                tx(1, 100_000, 1, 2),
                move(2, 500_000, SavingMove.FROM_OUTSIDE),
                move(3, 200_000, SavingMove.FROM_LIVING),
                move(4, 50_000, SavingMove.TO_LIVING),
                move(5, 300_000, SavingMove.TO_OUTSIDE),
                tx(6, 5_000, 1, type = TransactionType.TRANSFER)
            ),
            all
        )

        assertEquals(100_000L, summary.totalSpentAmount)
        assertEquals(150_000L, summary.movedToSavingAmount)
        assertEquals(0L, summary.movedToPocketAmount)
        assertEquals(1_000_000L - 150_000 - 100_000, summary.remainingBudgetAmount)
        assertEquals(5_000L, summary.totalTransferAmount)
        assertEquals(0L, summary.totalIncomeAmount)
    }

    @Test
    fun `예산 알림도 생활비에서 저축한 만큼만 예산을 줄여 본다`() = runTest {
        val notifier = FakeAppNotifier()
        val transactions = FakeTransactionRepository(listOf(tx(1, 500_000, 1, 2), move(2, 990_000, SavingMove.FROM_OUTSIDE)))
        val check = CheckBudgetAlertUseCase(
            FakeLedgerSpaceRepository(listOf(space)), transactions, FakePocketRepository(),
            FakeAlertStateRepository(), notifier, FakeCategoryRepository(all)
        )

        check(shared, today)
        assertTrue(notifier.budgets.isEmpty())

        transactions.insertTransaction(move(3, 400_000, SavingMove.FROM_LIVING))
        check(shared, today)
        assertEquals(500_000L, notifier.budgets.single().spent)
        assertEquals(100_000L, notifier.budgets.single().remaining)
    }

    @Test
    fun `항목을 정하고 모으면 함께 쓰는 사람에게 올릴 표시가 되고 방식 분류는 항목에 보이지 않는다`() = runTest {
        val f = Fixture(listOf(food, grocery))
        assertEquals(SaveSharedItemResult.SAVED, f.saveItem(null, "적금", "🏦", listOf("정기적금"), 100, SharedItemKind.SAVING))
        assertEquals(SaveSharedItemResult.DUPLICATE_NAME, f.saveItem(null, "적금", "🏦", emptyList(), 100, SharedItemKind.SAVING))
        val itemId = f.categories.state.value.savingItems().single().id

        f.add(SavingMove.FROM_OUTSIDE, 500_000, itemId)
        f.add(SavingMove.FROM_LIVING, 100_000, itemId, title = " 보너스 ")
        f.add(SavingMove.TO_LIVING, 50_000, itemId)
        f.add(SavingMove.TO_OUTSIDE, 200_000, itemId)

        val list = f.categories.state.value
        assertEquals(1, list.count { it.isSavingRoot() })
        assertEquals(listOf("적금"), list.savingItems().map { it.name })
        assertEquals(4, list.savingCategories().moveIds.size)
        assertEquals(itemId, f.rules.getAllMerchantRules().single().subCategoryId)
        assertTrue(f.transactions.state.value.all {
            it.type == TransactionType.TRANSFER && it.syncStatus == SyncStatus.PENDING_UPLOAD && it.spaceId == shared
        })
        assertEquals(350_000L, f.summary().totalBalance)
        assertEquals(setOf("적금 넣기", "보너스", "적금 꺼내기"), f.summary().entries.map { it.title }.toSet())
    }

    @Test
    fun `그 항목에 모은 돈보다 많이 꺼낼 수 없고 고칠 때는 고치기 전 기록을 뺀다`() = runTest {
        val f = Fixture()
        f.add(SavingMove.FROM_OUTSIDE, 100_000)
        f.add(SavingMove.FROM_OUTSIDE, 900_000, itemId = 42)
        assertRejected { f.add(SavingMove.TO_OUTSIDE, 100_001) }
        assertRejected { f.add(SavingMove.FROM_OUTSIDE, 0) }
        assertRejected { f.add(SavingMove.FROM_OUTSIDE, 1_000, itemId = 999) }
        assertRejected { f.add(SavingMove.TO_OUTSIDE, 1, id = 999) }

        f.add(SavingMove.TO_OUTSIDE, 60_000)
        val taken = f.transactions.state.value.single { it.amount == 60_000L }
        f.add(SavingMove.TO_LIVING, 100_000, id = taken.id, title = "만기")

        val edited = f.transactions.getById(taken.id)!!
        assertEquals(taken.remoteId, edited.remoteId)
        assertEquals(SavingMove.TO_LIVING, f.categories.state.value.savingCategories().moveOf(edited))
        assertEquals(0L, f.summary().balanceOf(41))
        assertEquals(900_000L, f.summary().totalBalance)
    }

    @Test
    fun `대기내역에서 저축으로 저장하면 이체로 바뀌어 모은 돈에 더해지고 결제 이름을 배운다`() = runTest {
        val f = Fixture()
        f.pending.state.value = listOf(item(1, TransactionType.EXPENSE), item(2, TransactionType.TRANSFER, "청약저축"))

        f.approve(1, shared, TransactionType.EXPENSE, 500_000, "정기적금", "", 40, 41)
        f.approve(2, shared, TransactionType.TRANSFER, 100_000, "청약저축", "", 40, 42)

        assertTrue(f.transactions.state.value.all { it.type == TransactionType.TRANSFER })
        assertEquals(500_000L, f.summary().balanceOf(41))
        assertEquals(100_000L, f.summary().balanceOf(42))
        assertTrue(f.summary().entries.all { it.isFromQueue && it.move == SavingMove.FROM_OUTSIDE })
        assertEquals(setOf(41L, 42L), f.rules.getAllMerchantRules().map { it.subCategoryId }.toSet())
    }

    @Test
    fun `일괄 승인과 직접 입력과 수정에서도 저축으로 고르면 쓴 돈이 아니다`() = runTest {
        val f = Fixture()
        f.pending.state.value = listOf(item(1, TransactionType.EXPENSE))
        ApproveAllPendingItemsUseCase(
            f.pending, f.categories, f.approve, ApplyMatchedCancelUseCase(ImmediateTransactionRunner(), f.pending, f.transactions, f.syncShared)
        )()
        AddManualTransactionUseCase(f.transactions, f.spaces, f.settings, f.sync, f.categories)(
            shared, TransactionType.EXPENSE, 30_000, 40, 42, "여행 통장", ""
        )
        f.transactions.insertTransaction(tx(90, 20_000, 1, 2))
        UpdateTransactionUseCase(f.transactions, f.syncShared, f.categories)(90, "여행", 20_000, millis(today), 40, 42, "", TransactionType.EXPENSE)

        assertTrue(f.transactions.state.value.all { it.type == TransactionType.TRANSFER })
        assertEquals(500_000L, f.summary().balanceOf(41))
        assertEquals(50_000L, f.summary().balanceOf(42))
    }

    @Test
    fun `저축 분류는 저절로 골라지지 않고 지운 항목 대신 다른 항목을 고르지 않는다`() {
        val savingFirst = listOf(root.copy(sortOrder = 0), deposit, food, grocery) + moves
        assertEquals(1L, CategoryDefaults.pick(savingFirst, TransactionType.EXPENSE, null, null).first)
        assertEquals(40L to 42L, CategoryDefaults.pick(all, TransactionType.EXPENSE, 40, 42))
        assertEquals(40L to null, CategoryDefaults.pick(all, TransactionType.TRANSFER, 40, 999))
        assertFalse(CategoryDefaults.pick(all, TransactionType.INCOME, 40, 41).first == 40L)
    }

    @Test
    fun `두 휴대폰에서 따로 시작한 저축은 동기화하면 하나로 합쳐진다`() = runTest {
        val a = Fixture(listOf(food, grocery))
        val b = Fixture(listOf(food, grocery))
        listOf(a, b).forEach { f ->
            f.saveItem(null, "적금", "🏦", emptyList(), 100, SharedItemKind.SAVING)
            f.add(SavingMove.FROM_LIVING, 50_000, f.categories.state.value.savingItems().single().id)
        }

        val fromA = SharedCategorySync(a.categories).toUpload(emptyMap()).map { it.second }
        SharedCategorySync(b.categories).applyRemote(fromA, isFullSnapshot = true)

        val merged = b.categories.state.value.filter { !it.isArchived }
        assertEquals(1, merged.count { it.isSavingRoot() })
        assertEquals(listOf("적금"), merged.savingItems().map { it.name })
        assertEquals(50_000L, summarizeSaving(b.transactions.state.value, merged, emptyList(), period).totalBalance)
    }

    @Test
    fun `홈 구독은 공통 생활비에서만 저축을 채운다`() = runTest {
        val personal = LedgerSpaceEntity(id = AppDatabase.SPACE_ID_PERSONAL, name = "용돈", type = SpaceType.PERSONAL)
        fun observe(spaceId: String) = ObserveHouseholdOverviewUseCase(
            FakeSettingsRepository(AppUserSettings(currentSpaceId = spaceId)), FakeLedgerSpaceRepository(listOf(space, personal)),
            FakeCategoryRepository(all), FakePendingQueueRepository(), FakeAutomationRuleRepository(),
            FakeTransactionRepository(
                listOf(
                    move(1, 500_000, SavingMove.FROM_OUTSIDE, date = LocalDate.now().minusYears(1)),
                    move(2, 100_000, SavingMove.TO_LIVING, date = LocalDate.now().minusYears(1))
                )
            ),
            FakeMealRepository(), FakePocketRepository(), FakeSharedSyncRepository(),
            CalculateBudgetSummaryUseCase(), CalculateFixedCostUseCase()
        )

        assertEquals(400_000L, observe(shared)(flowOf(0)).first().saving.totalBalance)
        assertFalse(observe(personal.id)(flowOf(0)).first().saving.isInUse)
    }

    @Test
    fun `저축 분석은 넣은 돈만 항목별로 보여주고 지출과 수입에는 섞이지 않는다`() {
        val txs = listOf(
            move(1, 500_000, SavingMove.FROM_OUTSIDE),
            move(2, 100_000, SavingMove.FROM_LIVING, itemId = 42),
            move(3, 70_000, SavingMove.FROM_OUTSIDE, itemId = null),
            move(4, 300_000, SavingMove.TO_OUTSIDE),
            move(5, 400_000, SavingMove.FROM_OUTSIDE, date = LocalDate.of(2026, 11, 5)),
            tx(6, 5_000, 1, 2, TransactionType.TRANSFER),
            tx(7, 10_000, 1, 2)
        )
        fun analyze(type: TransactionType, from: Int) = CalculateLedgerAnalysisUseCase()(AnalysisQuery(type, from, 0), space, txs, all, today)

        val saving = analyze(TransactionType.TRANSFER, from = -1)
        assertEquals(1_070_000L, saving.totalAmount)
        assertEquals(listOf(400_000L, 670_000L), saving.months.map { it.amount })
        assertEquals(listOf("적금" to 900_000L, "여행" to 100_000L, "그 외" to 70_000L), saving.categories.map { it.name to it.amount })
        assertTrue(saving.categories.all { it.subCategories.isEmpty() && it.area == null })
        assertEquals("저축", saving.query.typeName)

        assertEquals(10_000L, analyze(TransactionType.EXPENSE, from = 0).totalAmount)
        assertEquals(0L, analyze(TransactionType.INCOME, from = 0).totalAmount)
    }

    @Test
    fun `저축 분류가 없으면 어떤 이체도 저축이 아니다`() {
        val none = listOf(food, grocery).savingCategories()
        assertNull(none.rootId)
        assertTrue(none.moveIds.isEmpty())
        assertNull(none.moveOf(tx(1, 1_000, 40, type = TransactionType.TRANSFER)))
        assertFalse(summarizeSaving(emptyList(), listOf(food), emptyList(), period).isInUse)
    }
}
