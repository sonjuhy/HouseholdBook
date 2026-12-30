package com.budget.householdbook.ui

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.budget.householdbook.core.database.AppDatabase
import com.budget.householdbook.data.local.entity.CategoryEntity
import com.budget.householdbook.data.local.entity.LedgerSpaceEntity
import com.budget.householdbook.data.local.entity.PendingTransactionEntity
import com.budget.householdbook.data.local.entity.PocketEntryEntity
import com.budget.householdbook.domain.model.FixedCost
import com.budget.householdbook.domain.model.FixedCostItem
import com.budget.householdbook.domain.model.FixedCostSummary
import com.budget.householdbook.domain.model.IngestionSource
import com.budget.householdbook.domain.model.PocketDirection
import com.budget.householdbook.domain.model.Saving
import com.budget.householdbook.domain.model.SavingEntry
import com.budget.householdbook.domain.model.SavingItem
import com.budget.householdbook.domain.model.SavingMove
import com.budget.householdbook.domain.model.SavingSummary
import com.budget.householdbook.domain.model.SharedPocket
import com.budget.householdbook.domain.model.SharedPocketEntry
import com.budget.householdbook.domain.model.SharedPocketSummary
import com.budget.householdbook.domain.model.SpaceType
import com.budget.householdbook.domain.model.TransactionType
import com.budget.householdbook.domain.usecase.SharedItemKind
import com.budget.householdbook.ui.dashboard.DashboardScreen
import com.budget.householdbook.ui.dashboard.SavingEdit
import com.budget.householdbook.ui.pocket.PocketEdit
import com.budget.householdbook.ui.queue.PendingQueueScreen
import com.budget.householdbook.ui.theme.HouseholdBookTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/** 공통 생활비 홈의 합계 카드와 생활비 | 고정비 | 비상금 | 저축, 대기내역에서 고정비·비상금·저축으로 저장 */
@RunWith(AndroidJUnit4::class)
class FixedCostHomeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val shared = LedgerSpaceEntity(id = AppDatabase.SPACE_ID_SHARED, name = "공통 생활비", type = SpaceType.SHARED, targetBudgetAmount = 1_200_000)
    private val personal = LedgerSpaceEntity(id = AppDatabase.SPACE_ID_PERSONAL, name = "내 용돈", type = SpaceType.PERSONAL)
    private val food = CategoryEntity(id = 1, spaceId = shared.id, name = "식비", emoji = "🍔")
    private val grocery = CategoryEntity(id = 2, spaceId = shared.id, parentId = 1, name = "식재료", emoji = "🥬")
    private val root = CategoryEntity(id = 20, spaceId = shared.id, name = "고정비", emoji = "📌", sortOrder = 9, remoteId = FixedCost.ROOT_REMOTE_ID)
    private val rent = CategoryEntity(id = 21, spaceId = shared.id, parentId = 20, name = "월세", emoji = "🏠")
    private val insurance = CategoryEntity(id = 22, spaceId = shared.id, parentId = 20, name = "보험", emoji = "🛡️")

    private val home = HouseholdUiState(
        spaces = listOf(shared, personal),
        currentSpace = shared,
        totalSpentAmount = 463_900,
        fixedCostAmount = 700_000,
        remainingBudgetAmount = 736_100,
        fixedCost = FixedCostSummary(
            items = listOf(
                FixedCostItem(rent, amount = 700_000, count = 1, lastDate = LocalDate.of(2026, 12, 5)),
                FixedCostItem(insurance, usualDay = 27)
            ),
            totalAmount = 700_000
        )
    )
    private var saved: List<Any?>? = null
    private var pocketSaved: PocketEdit? = null
    private var savingSaved: SavingEdit? = null

    private fun setHome(state: HouseholdUiState) = composeRule.setContent {
        HouseholdBookTheme {
            DashboardScreen(
                uiState = state,
                onNavigateToQueue = {}, onNavigateToMealSaver = {}, onChangeMonthOffset = {}, onRecordQuickMeal = {},
                onRecordCustomMeal = { _, _ -> }, onUpdateBudgetAndDay = { _, _ -> },
                onSaveSharedItem = { kind, id, name, emoji, names -> saved = listOf(kind, id, name, emoji, names) },
                onDeleteSharedItem = { _, _ -> },
                onSaveSharedPocketEntry = { pocketSaved = it },
                onDeleteSharedPocketEntry = {},
                onSaveSavingEntry = { savingSaved = it },
                onDeleteSavingEntry = {}
            )
        }
    }

    private fun scrollTo(text: String) =
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text))

    @Test
    fun 합계_카드는_그대로_있고_고정비를_누르면_항목별_금액이_보인다() {
        setHome(home)
        composeRule.onNodeWithText("1,163,900원").assertExists()
        scrollTo("남은 예산")
        composeRule.onNodeWithText("736,100원").assertExists()

        scrollTo("이번 달 쓴 돈")
        composeRule.onAllNodesWithText("고정비").onLast().performClick()

        composeRule.onNodeWithText("1,163,900원").assertExists()
        composeRule.onNodeWithText("남은 예산").assertDoesNotExist()
        scrollTo("이번 달 고정비")
        composeRule.onNodeWithText("🏠 월세").assertExists()
        composeRule.onNodeWithText("12월 5일").assertExists()
        composeRule.onNodeWithText("아직 없음").assertExists()
        composeRule.onNodeWithText("지난번에는 27일에 나갔어요").assertExists()
    }

    @Test
    fun 항목이_없으면_안내에서_바로_추가할_수_있다() {
        setHome(home.copy(fixedCostAmount = 0, fixedCost = FixedCostSummary()))
        composeRule.onAllNodesWithText("고정비").onLast().performClick()
        scrollTo("월세, 관리비처럼 매달 나가는 항목을 정해 주세요.")
        composeRule.onNodeWithText("고정비 항목 정하기").performClick()

        composeRule.onNodeWithText("+ 항목 추가").performClick()
        composeRule.onNodeWithText("저장").assertIsNotEnabled()
        composeRule.onNodeWithText("항목 이름 (예: 월세)").performTextInput("통신비")
        composeRule.onNodeWithText("결제 이름 (선택)").performTextInput("SKT, KT")
        composeRule.onNodeWithText("저장").performClick()

        assertEquals(listOf(SharedItemKind.FIXED, null, "통신비", "🏠", listOf("SKT", "KT")), saved)
    }

    @Test
    fun 개인_용돈에는_합계_카드와_고정비가_없다() {
        setHome(home.copy(currentSpace = personal, fixedCostAmount = 0, fixedCost = FixedCostSummary()))
        composeRule.onNodeWithText("이번 달 쓴 돈").assertDoesNotExist()
        composeRule.onNodeWithText("고정비").assertDoesNotExist()
        composeRule.onNodeWithText("남은 예산").assertExists()
    }

    @Test
    fun 대기내역에서_고정비를_고르면_첫_항목으로_바뀐다() {
        var classification: Pair<Long?, Long?>? = null
        val item = PendingTransactionEntity(
            id = 5, sourceType = IngestionSource.APP_NOTIFICATION, sourceAppName = "신한카드", rawText = "집주인 700,000원",
            parsedAmount = 700_000, parsedType = TransactionType.EXPENSE, parsedMerchant = "집주인", occurredAt = 1_790_000_000_000L,
            suggestedSpaceId = shared.id, suggestedCategoryId = 1, suggestedSubCategoryId = 2, dedupHash = "h"
        )
        composeRule.setContent {
            HouseholdBookTheme {
                PendingQueueScreen(
                    uiState = home.copy(allCategories = listOf(food, grocery, root, rent, insurance), pendingQueue = listOf(item)),
                    onApproveSingle = { _, _, _, _, _, _, _, _ -> }, onApproveSplit = { _, _, _ -> }, onApplyMatchedCancel = {},
                    onLoadCancelCandidates = { _, _ -> }, onLinkCancelTarget = { _, _ -> }, onDismissItem = { _, _, _ -> },
                    onUpdateClassification = { _, _, _, catId, subId -> classification = catId to subId },
                    onApproveAll = {}, onSimulateNotification = {}
                )
            }
        }
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("종류"))
        composeRule.onAllNodesWithText("고정비").onFirst().performClick()
        composeRule.waitForIdle()
        assertEquals(20L to 21L, classification)
    }

    @Test
    fun 비상금을_누르면_잔액과_이번_달_쓴_돈이_보이고_생활비에서_넣을_수_있다() {
        setHome(
            home.copy(
                pocketSpentAmount = 42_000,
                sharedPocket = SharedPocketSummary(
                    balance = 258_000, depositedInPeriod = 300_000, spentInPeriod = 42_000,
                    entries = listOf(
                        SharedPocketEntry(
                            PocketEntryEntity(id = 9, direction = PocketDirection.WITHDRAW, amount = 42_000, title = "안과", occurredAt = 1_790_000_000_000L),
                            authorName = "엄마"
                        )
                    )
                )
            )
        )
        // 합계에는 비상금으로 쓴 돈도 더해짐
        composeRule.onNodeWithText("1,205,900원").assertExists()
        composeRule.onAllNodesWithText("비상금").onLast().performClick()

        composeRule.onNodeWithText("남은 예산").assertDoesNotExist()
        scrollTo("공용 비상금 잔액")
        composeRule.onNodeWithText("258,000원").assertExists()
        composeRule.onNodeWithText("이번 달 넣은 돈").assertExists()
        composeRule.onNodeWithText("안과").assertExists()
        composeRule.onNode(hasText("바로 씀 · 엄마", substring = true)).assertExists()

        composeRule.onNodeWithText("넣기").performClick()
        composeRule.onNodeWithText("생활비에서").assertExists()
        composeRule.onNodeWithText("금액 (원)").performTextInput("50000")
        composeRule.onNodeWithText("저장").performClick()
        assertEquals(Triple(PocketDirection.DEPOSIT, 50_000L, true), pocketSaved?.let { Triple(it.direction, it.amount, it.linkedToPersonal) })
    }

    @Test
    fun 대기내역에서_비상금을_고르면_분류_없이_비상금으로_바뀐다() {
        var classification: Pair<Long?, Long?>? = null
        val pocketRoot = CategoryEntity(id = 30, spaceId = shared.id, name = SharedPocket.ROOT_NAME, sortOrder = 10, remoteId = SharedPocket.ROOT_REMOTE_ID)
        val item = PendingTransactionEntity(
            id = 6, sourceType = IngestionSource.APP_NOTIFICATION, sourceAppName = "신한카드", rawText = "안과 42,000원",
            parsedAmount = 42_000, parsedType = TransactionType.EXPENSE, parsedMerchant = "안과", occurredAt = 1_790_000_000_000L,
            suggestedSpaceId = shared.id, suggestedCategoryId = 1, suggestedSubCategoryId = 2, dedupHash = "h6"
        )
        composeRule.setContent {
            HouseholdBookTheme {
                PendingQueueScreen(
                    uiState = home.copy(allCategories = listOf(food, grocery, pocketRoot), pendingQueue = listOf(item)),
                    onApproveSingle = { _, _, _, _, _, _, _, _ -> }, onApproveSplit = { _, _, _ -> }, onApplyMatchedCancel = {},
                    onLoadCancelCandidates = { _, _ -> }, onLinkCancelTarget = { _, _ -> }, onDismissItem = { _, _, _ -> },
                    onUpdateClassification = { _, _, _, catId, subId -> classification = catId to subId },
                    onApproveAll = {}, onSimulateNotification = {}
                )
            }
        }
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("종류"))
        // 고정비 항목이 없으면 고정비는 고를 수 없음
        composeRule.onNodeWithText("고정비").assertDoesNotExist()
        composeRule.onAllNodesWithText("비상금").onFirst().performClick()
        composeRule.waitForIdle()
        assertEquals(30L to null, classification)
    }

    private val savingRoot = CategoryEntity(
        id = 40, spaceId = shared.id, name = Saving.ROOT_NAME, transactionType = TransactionType.TRANSFER, sortOrder = 11, remoteId = Saving.ROOT_REMOTE_ID
    )
    private val deposit = CategoryEntity(id = 41, spaceId = shared.id, parentId = 40, name = "적금", emoji = "🏦", transactionType = TransactionType.TRANSFER)
    private val trip = deposit.copy(id = 42, name = "여행", emoji = "✈️")

    @Test
    fun 저축은_쓴_돈에_더하지_않고_따로_보이며_꺼낼_때는_항목에_모은_돈까지만_된다() {
        setHome(
            home.copy(
                saving = SavingSummary(
                    totalBalance = 5_600_000, depositedInPeriod = 600_000,
                    items = listOf(SavingItem(deposit, 5_500_000, 500_000), SavingItem(trip, 100_000, 100_000)),
                    entries = listOf(
                        SavingEntry(9, SavingMove.FROM_OUTSIDE, 41, 500_000, "정기적금", 1_790_000_000_000L, authorName = "엄마", isFromQueue = true)
                    )
                )
            )
        )
        composeRule.onNodeWithText("1,163,900원").assertExists()
        composeRule.onNodeWithText("이번 달 모은 돈").assertExists()
        composeRule.onNodeWithText("+600,000원").assertExists()

        composeRule.onNodeWithText("저축").performClick()
        composeRule.onNodeWithText("남은 예산").assertDoesNotExist()
        scrollTo("지금까지 모은 돈")
        composeRule.onNodeWithText("5,600,000원").assertExists()
        composeRule.onNodeWithText("이번 달 +100,000원").assertExists()
        composeRule.onNode(hasText("대기내역에서 · 엄마", substring = true)).assertExists()

        composeRule.onNodeWithText("꺼내기").performClick()
        composeRule.onNodeWithText("여행").performClick()
        composeRule.onNodeWithText("생활비로 옮김").performClick()
        composeRule.onNodeWithText("금액 (원)").performTextInput("100001")
        composeRule.onNodeWithText("저장").assertIsNotEnabled()
        composeRule.onNodeWithText("금액 (원)").performTextReplacement("100000")
        composeRule.onNodeWithText("저장").performClick()
        assertEquals(Triple(SavingMove.TO_LIVING, 42L, 100_000L), savingSaved?.let { Triple(it.move, it.itemId, it.amount) })
    }

    @Test
    fun 저축을_쓰지_않으면_모은_돈_줄이_없고_저축_항목을_바로_추가할_수_있다() {
        setHome(home)
        composeRule.onNodeWithText("이번 달 모은 돈").assertDoesNotExist()
        composeRule.onNodeWithText("저축").performClick()
        scrollTo("적금, 청약처럼 모으는 항목을 정해 주세요.")
        composeRule.onNodeWithText("저축 항목 정하기").performClick()
        composeRule.onNodeWithText("저축 항목").assertExists()
        composeRule.onNodeWithText("+ 항목 추가").performClick()
        composeRule.onNodeWithText("항목 이름 (예: 적금)").performTextInput("청약")
        composeRule.onNodeWithText("저장").performClick()
        assertEquals(listOf(SharedItemKind.SAVING, null, "청약", "🏦", emptyList<String>()), saved)
    }

    @Test
    fun 이체로_들어온_적금도_대기내역에서_저축을_고를_수_있다() {
        var classification: Pair<Long?, Long?>? = null
        val item = PendingTransactionEntity(
            id = 7, sourceType = IngestionSource.APP_NOTIFICATION, sourceAppName = "KB", rawText = "정기적금 500,000원",
            parsedAmount = 500_000, parsedType = TransactionType.TRANSFER, parsedMerchant = "정기적금", occurredAt = 1_790_000_000_000L,
            suggestedSpaceId = shared.id, suggestedCategoryId = 1, suggestedSubCategoryId = 2, dedupHash = "h7"
        )
        composeRule.setContent {
            HouseholdBookTheme {
                PendingQueueScreen(
                    uiState = home.copy(allCategories = listOf(food, grocery, savingRoot, deposit, trip), pendingQueue = listOf(item)),
                    onApproveSingle = { _, _, _, _, _, _, _, _ -> }, onApproveSplit = { _, _, _ -> }, onApplyMatchedCancel = {},
                    onLoadCancelCandidates = { _, _ -> }, onLinkCancelTarget = { _, _ -> }, onDismissItem = { _, _, _ -> },
                    onUpdateClassification = { _, _, _, catId, subId -> classification = catId to subId },
                    onApproveAll = {}, onSimulateNotification = {}
                )
            }
        }
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("종류"))
        composeRule.onNodeWithText("합계에서 제외").assertExists()
        composeRule.onNodeWithText("저축").performClick()
        composeRule.waitForIdle()
        assertEquals(40L to 41L, classification)
    }
}
