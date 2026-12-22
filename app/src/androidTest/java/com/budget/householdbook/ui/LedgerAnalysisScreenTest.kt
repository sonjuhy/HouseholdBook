package com.budget.householdbook.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.budget.householdbook.data.local.entity.CategoryEntity
import com.budget.householdbook.data.local.entity.LedgerSpaceEntity
import com.budget.householdbook.data.local.entity.PocketEntryEntity
import com.budget.householdbook.data.local.entity.TransactionEntity
import com.budget.householdbook.domain.model.AnalysisQuery
import com.budget.householdbook.domain.model.LedgerAnalysis
import com.budget.householdbook.domain.model.PocketDirection
import com.budget.householdbook.domain.model.SpaceType
import com.budget.householdbook.domain.model.TransactionType
import com.budget.householdbook.domain.usecase.CalculateLedgerAnalysisUseCase
import com.budget.householdbook.ui.ledger.LedgerAnalysisScreen
import com.budget.householdbook.ui.pocket.PocketEdit
import com.budget.householdbook.ui.pocket.PocketScreen
import com.budget.householdbook.ui.theme.HouseholdBookTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.ZoneId

/** 분석 화면에서 달을 오가는 흐름과 비상금 입력 (ViewModel 없이 상태·콜백만 주입) */
@RunWith(AndroidJUnit4::class)
class LedgerAnalysisScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val today = LocalDate.of(2026, 12, 22)
    private val space = LedgerSpaceEntity(id = "s", name = "공통", type = SpaceType.SHARED, billingStartDay = 1)
    private val categories = listOf(
        CategoryEntity(id = 1, spaceId = "s", name = "식비"),
        CategoryEntity(id = 2, spaceId = "s", parentId = 1, name = "장보기"),
        CategoryEntity(id = 3, spaceId = "s", name = "교통")
    )
    private val transactions = listOf(
        tx(1, 100_000, LocalDate.of(2026, 11, 3), 1, 2, "이마트"),
        tx(2, 20_000, LocalDate.of(2026, 11, 9), 3, null, "택시"),
        tx(3, 50_000, LocalDate.of(2026, 12, 3), 1, 2, "쿠팡")
    )

    private fun tx(id: Long, amount: Long, date: LocalDate, cat: Long, sub: Long?, title: String) = TransactionEntity(
        id = id, remoteId = "r$id", spaceId = "s", type = TransactionType.EXPENSE, amount = amount, categoryId = cat,
        subCategoryId = sub, merchantOrTitle = title,
        transactionDate = date.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    )

    private var lastQuery: AnalysisQuery? = null

    private fun setAnalysis() {
        val calculate = CalculateLedgerAnalysisUseCase()
        composeRule.setContent {
            var analysis by androidx.compose.runtime.remember { mutableStateOf<LedgerAnalysis?>(null) }
            HouseholdBookTheme {
                LedgerAnalysisScreen(
                    analysis = analysis,
                    space = space,
                    categories = categories,
                    onQueryChange = {
                        lastQuery = it
                        analysis = calculate(it, space, transactions, categories, today)
                    },
                    onTransactionClick = {},
                    today = today
                )
            }
        }
    }

    @Test
    fun 월별_비교에서_막대를_누르면_그_달의_도넛과_목록이_열리고_돌아올_수_있다() {
        setAnalysis()
        composeRule.onNodeWithText("3개월 지출 합계").assertExists()

        composeRule.onNodeWithContentDescription("2026년 11월 120,000원").performClick()
        composeRule.waitForIdle()
        assertEquals(-1, lastQuery?.fromMonthOffset)
        assertEquals(-1, lastQuery?.toMonthOffset)
        composeRule.onNode(hasContentDescription("11월 지출", substring = true)).assertExists()

        // 분류를 누르면 세부 분류가 펼쳐짐
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("식비 83%"))
        composeRule.onNodeWithText("식비 83%").performClick()
        composeRule.onNodeWithText("장보기 100%").assertExists()

        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("월별 비교로 돌아가기"))
        composeRule.onNodeWithText("월별 비교로 돌아가기").performClick()
        composeRule.waitForIdle()
        assertEquals(-2, lastQuery?.fromMonthOffset)
        composeRule.onNodeWithText("11월 지출").assertDoesNotExist()
    }

    @Test
    fun 이번_달을_고르면_바로_도넛이_나오고_검색하면_내역이_나온다() {
        setAnalysis()
        composeRule.onNodeWithText("이번 달").performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasContentDescription("이번 달 지출", substring = true)).assertExists()

        composeRule.onNodeWithText("3개월").performClick()
        composeRule.onNodeWithText("가게 이름이나 메모로 찾기").performTextInput("쿠팡")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("'쿠팡' 지출 · 1건").assertExists()
    }

    @Test
    fun 비상금은_잔액보다_많이_꺼낼_수_없고_넣기는_용돈에서가_먼저_골라진다() {
        val saved = mutableListOf<PocketEdit>()
        composeRule.setContent {
            HouseholdBookTheme {
                PocketScreen(
                    entries = listOf(
                        PocketEntryEntity(id = 1, direction = PocketDirection.DEPOSIT, amount = 30_000, title = "처음", occurredAt = 1_790_000_000_000L)
                    ),
                    onSave = { saved += it },
                    onDelete = {}
                )
            }
        }
        composeRule.onNodeWithText("꺼내기").performClick()
        composeRule.onNodeWithText("금액 (원)").performTextInput("30001")
        composeRule.onNodeWithText("저장").performClick()
        assertTrue(saved.isEmpty())
        composeRule.onNodeWithText("취소").performClick()

        composeRule.onNodeWithText("넣기").performClick()
        composeRule.onNodeWithText("금액 (원)").performTextInput("5000")
        composeRule.onNodeWithText("저장").performClick()
        composeRule.waitForIdle()
        assertEquals(5_000L, saved.single().amount)
        assertTrue(saved.single().linkedToPersonal)
    }
}
