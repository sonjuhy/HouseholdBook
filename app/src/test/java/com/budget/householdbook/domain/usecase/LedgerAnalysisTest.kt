package com.budget.householdbook.domain.usecase

import com.budget.householdbook.data.local.entity.CategoryEntity
import com.budget.householdbook.data.local.entity.LedgerSpaceEntity
import com.budget.householdbook.data.local.entity.TransactionEntity
import com.budget.householdbook.domain.model.AnalysisQuery
import com.budget.householdbook.domain.model.CategoryAmount
import com.budget.householdbook.domain.model.SpaceType
import com.budget.householdbook.domain.model.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class LedgerAnalysisTest {

    private val zone = ZoneId.systemDefault()
    private val today = LocalDate.of(2026, 12, 22)
    private val space = LedgerSpaceEntity(id = "s", name = "공통", type = SpaceType.SHARED, billingStartDay = 1)
    private val categories = listOf(
        CategoryEntity(id = 1, spaceId = "s", name = "식비"),
        CategoryEntity(id = 2, spaceId = "s", parentId = 1, name = "장보기"),
        CategoryEntity(id = 3, spaceId = "s", parentId = 1, name = "외식"),
        CategoryEntity(id = 4, spaceId = "s", name = "여행", isArchived = true)
    )
    private val calculate = CalculateLedgerAnalysisUseCase()
    private var nextId = 1L

    private fun tx(
        amount: Long,
        date: LocalDate,
        cat: Long = 1,
        sub: Long? = null,
        title: String = "가게",
        type: TransactionType = TransactionType.EXPENSE
    ): TransactionEntity {
        val id = nextId++
        return TransactionEntity(
            id = id, remoteId = "r$id", spaceId = "s", type = type, amount = amount, categoryId = cat, subCategoryId = sub,
            merchantOrTitle = title, transactionDate = date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        )
    }

    private fun run(query: AnalysisQuery, vararg txs: TransactionEntity, day: LocalDate = today, s: LedgerSpaceEntity = space) =
        calculate(query, s, txs.toList(), categories, day, zone)

    @Test
    fun `진행 중인 달은 지난달 같은 날짜까지와 비교하고 끝난 달은 전체와 비교한다`() {
        val txs = arrayOf(
            tx(50_000, LocalDate.of(2026, 12, 5)),
            tx(30_000, LocalDate.of(2026, 11, 22)),
            tx(99_000, LocalDate.of(2026, 11, 23)),
            tx(10_000, LocalDate.of(2026, 10, 31))
        )
        val current = run(AnalysisQuery(fromMonthOffset = 0, toMonthOffset = 0), *txs)
        assertEquals(LocalDate.of(2026, 11, 22), current.comparison.endDateInclusive)
        assertEquals(20_000L, current.change)
        assertEquals(20_000L, current.categories.single().change)

        val november = run(AnalysisQuery(fromMonthOffset = -1, toMonthOffset = -1), *txs)
        assertEquals(129_000L, november.totalAmount)
        assertEquals(10_000L, november.comparison.amount)
        assertFalse(november.months.single().isInProgress)

        // 주기의 마지막 날이면 지난 주기 전체와 비교
        val lastDay = run(AnalysisQuery(fromMonthOffset = 0, toMonthOffset = 0), *txs, day = LocalDate.of(2026, 12, 31))
        assertEquals(LocalDate.of(2026, 11, 30), lastDay.comparison.endDateInclusive)

        // 지난달이 더 짧으면 그 달의 마지막 날까지
        val march = run(AnalysisQuery(fromMonthOffset = 0, toMonthOffset = 0), day = LocalDate.of(2026, 3, 30))
        assertEquals(LocalDate.of(2026, 2, 28), march.comparison.endDateInclusive)
        assertFalse(march.comparison.hasData)
    }

    @Test
    fun `여러 달은 달마다 금액과 직전 같은 길이의 기간을 계산한다`() {
        val result = run(
            AnalysisQuery(fromMonthOffset = -2, toMonthOffset = 0),
            tx(10_000, LocalDate.of(2026, 10, 3), sub = 2),
            tx(20_000, LocalDate.of(2026, 12, 3), sub = 3),
            tx(5_000, LocalDate.of(2026, 12, 4), cat = 4),
            tx(7_000, LocalDate.of(2026, 7, 1)),
            tx(8_000, LocalDate.of(2026, 9, 23))
        )
        assertEquals(listOf(10_000L, 0L, 25_000L), result.months.map { it.amount })
        assertEquals(listOf(-2, -1, 0), result.months.map { it.monthOffset })
        assertEquals(listOf(false, false, true), result.months.map { it.isInProgress })
        assertEquals(LocalDate.of(2026, 7, 1), result.comparison.startDate)
        assertEquals(LocalDate.of(2026, 9, 22), result.comparison.endDateInclusive)
        assertEquals(7_000L, result.comparison.amount)

        // 숨긴 분류도 이름이 보임
        assertEquals(listOf("식비", "여행"), result.categories.map { it.name })
        val food = result.categories.first()
        assertEquals(listOf(10_000L, 0L, 20_000L), food.monthlyAmounts)
        assertEquals(listOf("외식", "장보기"), food.subCategories.map { it.name })
        assertEquals(23_000L, food.change)
    }

    @Test
    fun `취소·이체·다른 유형은 빼고 없는 분류는 미분류로 모은다`() {
        val day = LocalDate.of(2026, 12, 3)
        val query = AnalysisQuery(fromMonthOffset = 0, toMonthOffset = 0)
        val txs = arrayOf(
            tx(10_000, day),
            tx(10_000, day, cat = 77),
            tx(90_000, day).copy(isCanceled = true),
            tx(90_000, day, type = TransactionType.TRANSFER),
            tx(3_000_000, day, type = TransactionType.INCOME)
        )
        val expense = run(query, *txs)
        assertEquals(20_000L, expense.totalAmount)
        assertEquals("미분류", expense.categories.first { it.categoryId == CategoryAmount.UNCATEGORIZED_ID }.name)
        assertEquals("기타(식비)", expense.categories.first { it.categoryId == 1L }.subCategories.single().name)
        assertEquals(50f, expense.categories.first().percent, 0.01f)
        assertEquals(3_000_000L, run(query.copy(type = TransactionType.INCOME), *txs).totalAmount)
    }

    @Test
    fun `검색은 가게 이름과 메모에서 대소문자 구분 없이 찾고 최근 순으로 보여준다`() {
        val result = run(
            AnalysisQuery(keyword = " cu "),
            tx(3_000, LocalDate.of(2026, 11, 3), title = "CU 강남점"),
            tx(4_000, LocalDate.of(2026, 12, 3), title = "편의점").copy(memo = "집 앞 cu"),
            tx(9_000, LocalDate.of(2026, 12, 4), title = "쿠팡")
        )
        assertEquals(7_000L, result.totalAmount)
        assertEquals(listOf("편의점", "CU 강남점"), result.transactions.map { it.merchantOrTitle })
    }

    @Test
    fun `월 기준일이 25일이면 정산 주기로 달을 나눈다`() {
        val s = space.copy(billingStartDay = 25)
        // 12.22는 11.25 ~ 12.24 주기
        val result = run(
            AnalysisQuery(fromMonthOffset = -1, toMonthOffset = 0),
            tx(1_000, LocalDate.of(2026, 11, 24)),
            tx(2_000, LocalDate.of(2026, 11, 25)),
            s = s
        )
        assertEquals(listOf(1_000L, 2_000L), result.months.map { it.amount })
        assertEquals(LocalDate.of(2026, 11, 25), result.months.last().startDate)
    }
}
