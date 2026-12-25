package com.budget.householdbook.domain.usecase

import com.budget.householdbook.core.common.BillingCycleCalculator
import com.budget.householdbook.core.database.AppDatabase
import com.budget.householdbook.core.datastore.AppUserSettings
import com.budget.householdbook.data.local.entity.CategoryEntity
import com.budget.householdbook.data.local.entity.LedgerSpaceEntity
import com.budget.householdbook.data.local.entity.MerchantCategoryRuleEntity
import com.budget.householdbook.data.local.entity.TransactionEntity
import com.budget.householdbook.domain.model.FixedCost
import com.budget.householdbook.domain.model.IngestionSource
import com.budget.householdbook.data.ingestion.parser.ParsedNotificationDraft
import com.budget.householdbook.domain.model.SpaceType
import com.budget.householdbook.domain.model.SyncStatus
import com.budget.householdbook.domain.model.TransactionType
import com.budget.householdbook.domain.model.isFixedCostRoot
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** 고정비: 생활비 예산에서 빼지 않고, 정해둔 항목에 쓴 금액만 합산 */
class FixedCostTest {

    private val shared = AppDatabase.SPACE_ID_SHARED
    private val zone = ZoneId.systemDefault()
    private val today = LocalDate.of(2026, 12, 25)
    private val space = LedgerSpaceEntity(id = shared, name = "공통 생활비", type = SpaceType.SHARED, targetBudgetAmount = 1_000_000L)

    private val food = CategoryEntity(id = 1, spaceId = shared, name = "식비", sortOrder = 1, remoteId = "cat-food")
    private val grocery = CategoryEntity(id = 2, spaceId = shared, parentId = 1, name = "식재료", sortOrder = 1, remoteId = "cat-grocery")
    private val root = CategoryEntity(id = 20, spaceId = shared, name = "고정비", sortOrder = 9, remoteId = FixedCost.ROOT_REMOTE_ID)
    private val rent = CategoryEntity(id = 21, spaceId = shared, parentId = 20, name = "월세", sortOrder = 1, remoteId = "cat-rent")
    private val phone = CategoryEntity(id = 22, spaceId = shared, parentId = 20, name = "통신비", sortOrder = 2, remoteId = "cat-phone")
    private val all = listOf(food, grocery, root, rent, phone)

    private fun millis(date: LocalDate) = date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

    private fun tx(
        id: Long,
        amount: Long,
        categoryId: Long,
        subCategoryId: Long? = null,
        date: LocalDate = LocalDate.of(2026, 12, 5),
        type: TransactionType = TransactionType.EXPENSE,
        canceled: Boolean = false
    ) = TransactionEntity(
        id = id, remoteId = "r$id", spaceId = shared, type = type, amount = amount, categoryId = categoryId,
        subCategoryId = subCategoryId, merchantOrTitle = "t$id", isCanceled = canceled, transactionDate = millis(date)
    )

    private fun periods(lastOffset: Int = 0, startDay: Int = 1) = (lastOffset - 2..lastOffset).map {
        BillingCycleCalculator.calculatePeriod(baseDate = today, billingStartDay = startDay, monthOffset = it)
    }

    @Test
    fun `고정비는 남은 예산과 분류별 지출에서 빠지고 따로 합산된다`() {
        val summary = CalculateBudgetSummaryUseCase()(
            space,
            periods().last(),
            listOf(tx(1, 100_000, 1, 2), tx(2, 700_000, 20, 21), tx(3, 55_000, 20, 22), tx(4, 90_000, 20, 22, canceled = true)),
            all
        )

        assertEquals(100_000L, summary.totalSpentAmount)
        assertEquals(755_000L, summary.fixedCostAmount)
        assertEquals(900_000L, summary.remainingBudgetAmount)
        assertEquals(listOf("식비"), summary.categorySpendSummaries.map { it.parentCategory.name })
        assertEquals(100f, summary.categorySpendSummaries.single().percentageOfTotal, 0.01f)
    }

    @Test
    fun `항목별 금액과 월별 합계를 계산하고 아직 없는 항목은 지난 결제일을 알려준다`() {
        val summary = CalculateFixedCostUseCase()(
            periods = periods(),
            lastMonthOffset = 0,
            transactions = listOf(
                tx(1, 55_000, 20, 22, LocalDate.of(2026, 12, 3)),
                tx(2, 56_000, 20, 22, LocalDate.of(2026, 12, 20)),
                tx(3, 700_000, 20, 21, LocalDate.of(2026, 11, 27)),
                tx(4, 690_000, 20, 21, LocalDate.of(2026, 10, 26)),
                tx(5, 30_000, 1, 2),
                tx(6, 10_000, 20, 22, type = TransactionType.TRANSFER)
            ),
            categories = all,
            merchantRules = listOf(MerchantCategoryRuleEntity(1, "SKT", shared, 20, 22), MerchantCategoryRuleEntity(2, "이마트", shared, 1, 2)),
            today = today
        )

        val (rentItem, phoneItem) = summary.items
        assertEquals(0L, rentItem.amount)
        assertNull(rentItem.lastDate)
        assertEquals(27, rentItem.usualDay)
        assertEquals(111_000L, phoneItem.amount)
        assertEquals(2, phoneItem.count)
        assertEquals(LocalDate.of(2026, 12, 20), phoneItem.lastDate)
        assertEquals(listOf("SKT"), phoneItem.paymentNames)

        assertEquals(111_000L, summary.totalAmount)
        assertEquals(0L, summary.otherAmount)
        assertEquals(listOf(690_000L, 700_000L, 111_000L), summary.months.map { it.amount })
        assertEquals(listOf(-2, -1, 0), summary.months.map { it.monthOffset })
        assertEquals(listOf(false, false, true), summary.months.map { it.isInProgress })
    }

    @Test
    fun `지운 항목에 쓴 돈과 항목 없이 저장한 돈은 그 외로 남아 합계와 맞는다`() {
        val summary = CalculateFixedCostUseCase()(
            periods(), 0,
            listOf(tx(1, 700_000, 20, 21), tx(2, 40_000, 20, 99), tx(3, 5_000, 20, null)),
            all, emptyList(), today
        )

        assertEquals(745_000L, summary.totalAmount)
        assertEquals(45_000L, summary.otherAmount)
        assertEquals(summary.totalAmount, summary.items.sumOf { it.amount } + summary.otherAmount)
    }

    @Test
    fun `정산 기준일이 25일이면 그 주기에 나간 고정비만 센다`() {
        val summary = CalculateFixedCostUseCase()(
            periods(startDay = 25), 0,
            listOf(tx(1, 700_000, 20, 21, LocalDate.of(2026, 12, 24)), tx(2, 710_000, 20, 21, LocalDate.of(2026, 12, 25))),
            all, emptyList(), today
        )

        assertEquals(710_000L, summary.totalAmount)
        assertEquals(listOf(0L, 700_000L, 710_000L), summary.months.map { it.amount })
    }

    @Test
    fun `예산 알림은 고정비를 세지 않는다`() = runTest {
        val notifier = FakeAppNotifier()
        val transactions = FakeTransactionRepository(listOf(tx(1, 990_000, 20, 21), tx(2, 100_000, 1, 2)))
        val check = CheckBudgetAlertUseCase(
            FakeLedgerSpaceRepository(listOf(space)), transactions, FakePocketRepository(),
            FakeAlertStateRepository(), notifier, FakeCategoryRepository(all)
        )

        check(shared, today)
        assertTrue(notifier.budgets.isEmpty())

        transactions.insertTransaction(tx(3, 750_000, 1, 2))
        check(shared, today)
        assertEquals(850_000L, notifier.budgets.single().spent)
    }

    // ---- 항목 정하기 ----

    private inner class Items(initial: List<CategoryEntity>, rulesInitial: List<MerchantCategoryRuleEntity> = emptyList()) {
        val categories = FakeCategoryRepository(initial)
        val rules = FakeAutomationRuleRepository(merchantRules = rulesInitial)
        val sync = FakeSharedSyncRepository()
        val settings = FakeSettingsRepository(AppUserSettings(currentSpaceId = shared))
        private val syncShared = SyncSharedChangesUseCase(
            settings, FakeLedgerSpaceRepository(listOf(space.copy(isRemoteShared = true))), sync
        )
        val save = SaveFixedCostItemUseCase(
            categories, rules, AddCategoryUseCase(categories, syncShared), UpdateCategoryUseCase(categories, syncShared)
        )
        val delete = DeleteFixedCostItemUseCase(rules, DeleteCategoryUseCase(categories, syncShared))
        fun active() = categories.state.value.filter { !it.isArchived }
        fun item(name: String) = active().first { it.name == name && it.parentId != null }
    }

    @Test
    fun `첫 항목을 추가하면 고정비 대분류가 한 번만 생기고 함께 쓰는 사람에게 올릴 표시가 된다`() = runTest {
        val f = Items(listOf(food, grocery))

        assertEquals(SaveFixedCostItemResult.SAVED, f.save(null, " 월세 ", "🏠", emptyList(), 100))
        assertEquals(SaveFixedCostItemResult.SAVED, f.save(null, "통신비", "📱", listOf("SKT", " KT ", "K", "SKT"), 200))

        val created = f.active().single { it.isFixedCostRoot() }
        assertEquals(FixedCost.ROOT_REMOTE_ID, created.remoteId)
        assertEquals(SyncStatus.PENDING_UPLOAD, created.syncStatus)
        assertTrue(created.sortOrder > food.sortOrder)
        assertEquals(created.id, f.item("월세").parentId)
        assertEquals(SyncStatus.PENDING_UPLOAD, f.item("월세").syncStatus)
        // 한 글자 이름과 중복은 빼고 저장
        val saved = f.rules.getAllMerchantRules()
        assertEquals(listOf("SKT", "KT"), saved.map { it.merchantKeyword })
        assertTrue(saved.all { it.categoryId == created.id && it.subCategoryId == f.item("통신비").id && it.targetSpaceId == shared })
    }

    @Test
    fun `빈 이름과 이미 있는 이름은 저장하지 않는다`() = runTest {
        val f = Items(all)

        assertEquals(SaveFixedCostItemResult.BLANK_NAME, f.save(null, "  ", "🏠", emptyList()))
        assertEquals(SaveFixedCostItemResult.DUPLICATE_NAME, f.save(null, "월세", "🏠", emptyList()))
        assertEquals(SaveFixedCostItemResult.DUPLICATE_NAME, f.save(22, "월세", "📱", emptyList()))
        assertEquals(SaveFixedCostItemResult.NOT_FOUND, f.save(999, "보험", "🛡️", emptyList()))
        assertEquals(all, f.categories.state.value)
    }

    @Test
    fun `항목을 고치면 뺀 결제 이름은 지우고 다른 분류에서 배운 이름은 고정비로 옮긴다`() = runTest {
        val f = Items(
            all,
            listOf(
                MerchantCategoryRuleEntity(1, "SKT", shared, 20, 22),
                MerchantCategoryRuleEntity(2, "KT", shared, 20, 22),
                MerchantCategoryRuleEntity(3, "알뜰폰", shared, 1, 2),
                MerchantCategoryRuleEntity(4, "이마트", shared, 1, 2)
            )
        )

        assertEquals(SaveFixedCostItemResult.SAVED, f.save(22, "휴대폰 요금", "📱", listOf("SKT", "알뜰폰")))

        assertEquals("휴대폰 요금", f.categories.getById(22)?.name)
        val bySub = f.rules.getAllMerchantRules().groupBy({ it.subCategoryId }, { it.merchantKeyword })
        assertEquals(setOf("SKT", "알뜰폰"), bySub[22L]?.toSet())
        assertEquals(listOf("이마트"), bySub[2L])
    }

    @Test
    fun `항목을 지우면 결제 이름도 지워지고 고정비 대분류와 다른 항목은 남는다`() = runTest {
        val f = Items(all, listOf(MerchantCategoryRuleEntity(1, "SKT", shared, 20, 22), MerchantCategoryRuleEntity(2, "이마트", shared, 1, 2)))

        f.delete(22)

        assertEquals(listOf("고정비", "월세"), f.active().filter { it.id >= 20 }.map { it.name })
        assertEquals(listOf("이마트"), f.rules.getAllMerchantRules().map { it.merchantKeyword })
    }

    @Test
    fun `지워진 고정비 대분류는 항목을 다시 추가할 때 되살아난다`() = runTest {
        val f = Items(listOf(food, root.copy(isArchived = true)))

        assertEquals(SaveFixedCostItemResult.SAVED, f.save(null, "보험", "🛡️", emptyList(), 500))

        assertEquals(20L, f.item("보험").parentId)
        assertFalse(f.categories.getById(20)!!.isArchived)
    }

    @Test
    fun `두 휴대폰에서 따로 만든 고정비 대분류는 동기화하면 하나로 합쳐진다`() = runTest {
        val a = Items(listOf(food))
        val b = Items(listOf(food))
        a.save(null, "월세", "🏠", emptyList(), 100)
        b.save(null, "통신비", "📱", emptyList(), 200)

        val fromA = SharedCategorySync(a.categories).toUpload(emptyMap()).map { it.second }
        SharedCategorySync(b.categories).applyRemote(fromA, isFullSnapshot = true)

        val merged = b.active().single { it.isFixedCostRoot() }
        assertEquals(setOf("월세", "통신비"), b.active().filter { it.parentId == merged.id }.map { it.name }.toSet())
    }

    @Test
    fun `결제 이름이 맞는 결제는 대기내역에서 고정비 항목이 미리 골라진다`() = runTest {
        val f = Items(all)
        f.save(22, "통신비", "📱", listOf("SKT"))
        val pending = FakePendingQueueRepository()
        val enqueue = EnqueueParsedDraftUseCase(f.settings, f.rules, f.categories, FakeTransactionRepository(), pending)

        val now = System.currentTimeMillis()
        val id = enqueue(
            ParsedNotificationDraft(
                sourceType = IngestionSource.APP_NOTIFICATION, sourceAppName = "신한카드", rawText = "SKT 통신요금 55,000원",
                amount = 55_000, transactionType = TransactionType.EXPENSE, merchant = "SKT 통신요금",
                isCancelAlert = false, occurredAt = now, dedupHash = "h"
            )
        )!!

        val item = pending.getById(id)!!
        assertEquals(shared, item.suggestedSpaceId)
        assertEquals(20L to 22L, item.suggestedCategoryId to item.suggestedSubCategoryId)
    }

    @Test
    fun `홈 구독은 공통 생활비에서만 고정비를 채운다`() = runTest {
        val personal = LedgerSpaceEntity(id = AppDatabase.SPACE_ID_PERSONAL, name = "용돈", type = SpaceType.PERSONAL)
        val settings = FakeSettingsRepository(AppUserSettings(currentSpaceId = shared))
        fun observe(currentSettings: FakeSettingsRepository) = ObserveHouseholdOverviewUseCase(
            currentSettings, FakeLedgerSpaceRepository(listOf(space, personal)), FakeCategoryRepository(all), FakePendingQueueRepository(),
            FakeAutomationRuleRepository(),
            FakeTransactionRepository(listOf(tx(1, 700_000, 20, 21).copy(transactionDate = System.currentTimeMillis()))),
            FakeMealRepository(), FakePocketRepository(), FakeKbQuickInquiryRepository(), FakeSharedSyncRepository(),
            CalculateBudgetSummaryUseCase(), CalculateFixedCostUseCase()
        )

        val home = observe(settings)(flowOf(0)).first()
        assertEquals(700_000L, home.fixedCost.totalAmount)
        assertEquals(home.budget.fixedCostAmount, home.fixedCost.totalAmount)
        assertEquals(1_000_000L, home.budget.remainingBudgetAmount)

        val other = observe(FakeSettingsRepository(AppUserSettings(currentSpaceId = personal.id)))(flowOf(0)).first()
        assertTrue(other.fixedCost.items.isEmpty())
        assertEquals(0L, other.fixedCost.totalAmount)
    }
}
