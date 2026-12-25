package com.budget.householdbook.domain.usecase

import com.budget.householdbook.core.database.AppDatabase
import com.budget.householdbook.data.local.entity.CategoryEntity
import com.budget.householdbook.data.local.entity.LedgerSpaceEntity
import com.budget.householdbook.data.local.entity.TransactionEntity
import com.budget.householdbook.domain.model.CsvSchedule
import com.budget.householdbook.domain.model.CsvScheduleFrequency.DAILY
import com.budget.householdbook.domain.model.CsvScheduleFrequency.MONTHLY
import com.budget.householdbook.domain.model.CsvScheduleFrequency.WEEKLY
import com.budget.householdbook.domain.model.CsvScheduleRange
import com.budget.householdbook.domain.model.SpaceType
import com.budget.householdbook.domain.model.TransactionType
import com.budget.householdbook.domain.repository.ExportFolderWriter
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

class CsvScheduleTest {

    private val zone = ZoneId.of("Asia/Seoul")
    private val shared = AppDatabase.SPACE_ID_SHARED
    private val personal = AppDatabase.SPACE_ID_PERSONAL

    private fun at(y: Int, m: Int, d: Int, h: Int = 9, min: Int = 0): ZonedDateTime =
        LocalDateTime.of(y, m, d, h, min).atZone(zone)

    private fun millis(time: ZonedDateTime) = time.toInstant().toEpochMilli()

    private val on = CsvSchedule(enabled = true, folderUri = "content://folder", folderName = "가계부")

    // ---------------- 다음 저장 시각 ----------------

    @Test
    fun `매일은 오늘 시각이 지났으면 내일 저장한다`() {
        val daily = on.copy(frequency = DAILY)
        assertEquals(at(2026, 12, 25), daily.nextOccurrenceAfter(at(2026, 12, 25, 8, 59)))
        assertEquals(at(2026, 12, 26), daily.nextOccurrenceAfter(at(2026, 12, 25)))
    }

    @Test
    fun `매주는 고른 요일에 저장하고 그 시각이 지났으면 다음 주로 넘긴다`() {
        val weekly = on.copy(frequency = WEEKLY, dayOfWeek = DayOfWeek.FRIDAY)
        assertEquals(at(2026, 12, 25), weekly.nextOccurrenceAfter(at(2026, 12, 23)))
        assertEquals(at(2027, 1, 1), weekly.nextOccurrenceAfter(at(2026, 12, 25, 9, 1)))
    }

    @Test
    fun `매월은 고른 날이 없는 달이면 마지막 날에 저장하고 다음 달에는 원래 날로 돌아온다`() {
        val monthly = on.copy(frequency = MONTHLY, dayOfMonth = 31)
        assertEquals(at(2027, 2, 28), monthly.nextOccurrenceAfter(at(2027, 1, 31)))
        assertEquals(at(2027, 3, 31), monthly.nextOccurrenceAfter(at(2027, 2, 28)))
        assertEquals(at(2028, 2, 29), monthly.copy(dayOfMonth = 30).nextOccurrenceAfter(at(2028, 2, 1)))
    }

    // ---------------- 담을 기간 ----------------

    @Test
    fun `직전 기간은 매일이면 어제, 매주면 지난 7일, 매월이면 끝난 정산 달이다`() {
        val date = LocalDate.of(2026, 12, 25)
        assertEquals(LocalDate.of(2026, 12, 24) to LocalDate.of(2026, 12, 24), on.copy(frequency = DAILY).datesFor(date, 1))
        assertEquals(LocalDate.of(2026, 12, 18) to LocalDate.of(2026, 12, 24), on.copy(frequency = WEEKLY).datesFor(date, 1))
        assertEquals(LocalDate.of(2026, 11, 1) to LocalDate.of(2026, 11, 30), on.copy(frequency = MONTHLY).datesFor(date, 1))
        // 25일 기준 장부는 오늘 새 주기가 시작돼 어제 끝난 주기를 담음
        assertEquals(LocalDate.of(2026, 11, 25) to LocalDate.of(2026, 12, 24), on.copy(frequency = MONTHLY).datesFor(date, 25))
    }

    @Test
    fun `이번 달과 최근 3개월은 저장하는 날까지 담는다`() {
        val date = LocalDate.of(2026, 12, 20)
        assertEquals(LocalDate.of(2026, 12, 1) to date, on.copy(range = CsvScheduleRange.CURRENT_MONTH).datesFor(date, 1))
        assertEquals(LocalDate.of(2026, 11, 25) to date, on.copy(range = CsvScheduleRange.CURRENT_MONTH).datesFor(date, 25))
        assertEquals(LocalDate.of(2026, 10, 1) to date, on.copy(range = CsvScheduleRange.LAST_3_MONTHS).datesFor(date, 1))
    }

    // ---------------- 설정 바꾸기 ----------------

    @Test
    fun `예약을 켜거나 시각을 바꾸면 지금부터 새로 센다`() = runTest {
        val repository = FakeCsvScheduleRepository()
        val scheduler = FakeBackgroundTaskScheduler()
        val save = SaveCsvScheduleUseCase(repository, scheduler)

        save(on.copy(frequency = DAILY), now = at(2026, 12, 25, 10))
        assertEquals(millis(at(2026, 12, 26)), scheduler.csvRunAt)

        // 사흘 동안 휴대폰이 꺼져 있다가 시각을 오전 8시로 바꾼 경우: 지난 날짜를 저장하지 않음
        save(repository.scheduleFlow.value.copy(minuteOfDay = 8 * 60), now = at(2026, 12, 28, 10))
        assertEquals(millis(at(2026, 12, 29, 8)), scheduler.csvRunAt)
    }

    @Test
    fun `담을 기간만 바꾸면 이어서 세고 예약을 끄면 취소한다`() = runTest {
        val handled = millis(at(2026, 12, 25))
        val repository = FakeCsvScheduleRepository(on.copy(frequency = DAILY, handledUntil = handled))
        val scheduler = FakeBackgroundTaskScheduler()
        val save = SaveCsvScheduleUseCase(repository, scheduler)

        save(repository.scheduleFlow.value.copy(range = CsvScheduleRange.CURRENT_MONTH), now = at(2026, 12, 25, 12))
        assertEquals(handled, repository.scheduleFlow.value.handledUntil)
        assertEquals(millis(at(2026, 12, 26)), scheduler.csvRunAt)

        save(repository.scheduleFlow.value.copy(enabled = false), now = at(2026, 12, 25, 13))
        assertNull(scheduler.csvRunAt)
    }

    @Test
    fun `폴더 없이 켤 수 없다`() = runTest {
        val repository = FakeCsvScheduleRepository()
        val result = runCatching { SaveCsvScheduleUseCase(repository, FakeBackgroundTaskScheduler())(CsvSchedule(enabled = true)) }
        assertTrue(result.isFailure)
        assertEquals(false, repository.scheduleFlow.value.enabled)
    }

    @Test
    fun `폴더를 바꾸면 예약을 켜고 이전 폴더의 접근 권한을 돌려준다`() = runTest {
        val repository = FakeCsvScheduleRepository(on.copy(enabled = false, folderUri = "content://old"))
        val folder = FakeFolder()
        ChooseCsvFolderUseCase(repository, folder, SaveCsvScheduleUseCase(repository, FakeBackgroundTaskScheduler()))("content://new")

        val saved = repository.scheduleFlow.value
        assertEquals(true, saved.enabled)
        assertEquals("content://new", saved.folderUri)
        assertEquals("새 폴더", saved.folderName)
        assertEquals(listOf("content://old"), folder.released)
    }

    // ---------------- 저장하기 ----------------

    private class FakeFolder : ExportFolderWriter {
        val files = linkedMapOf<String, String>()
        val released = mutableListOf<String>()
        var broken = false
        override suspend fun keepAccess(folderUri: String) = "새 폴더"
        override suspend fun releaseAccess(folderUri: String) { released += folderUri }
        override suspend fun writeText(folderUri: String, fileName: String, text: String) {
            check(!broken) { "폴더 없음" }
            files[fileName] = text
        }
    }

    private val folder = FakeFolder()
    private val notifier = FakeAppNotifier()

    private fun tx(id: Long, time: ZonedDateTime, spaceId: String = shared) = TransactionEntity(
        id = id, remoteId = "r$id", spaceId = spaceId, type = TransactionType.EXPENSE, amount = 1_000,
        categoryId = 1, merchantOrTitle = "가게$id", transactionDate = millis(time)
    )

    private fun runner(repository: FakeCsvScheduleRepository, transactions: List<TransactionEntity>) = RunCsvScheduleUseCase(
        repository,
        FakeLedgerSpaceRepository(
            listOf(
                LedgerSpaceEntity(id = shared, name = "공통 생활비", type = SpaceType.SHARED, billingStartDay = 1),
                LedgerSpaceEntity(id = personal, name = "내 용돈", type = SpaceType.PERSONAL, billingStartDay = 25)
            )
        ),
        FakeTransactionRepository(transactions),
        FakeCategoryRepository(listOf(CategoryEntity(id = 1, spaceId = shared, name = "식비"))),
        folder,
        notifier
    )

    private fun titles(csv: String) = Regex("가게\\d+").findAll(csv).map { it.value }.toList()

    @Test
    fun `휴대폰이 꺼져 놓친 날도 원래 날짜의 파일로 저장한다`() = runTest {
        val repository = FakeCsvScheduleRepository(
            on.copy(frequency = DAILY, spaceId = shared, handledUntil = millis(at(2026, 12, 23)))
        )
        val run = runner(
            repository,
            listOf(
                tx(1, at(2026, 12, 23, 0, 0)),
                tx(2, at(2026, 12, 23, 23, 59)),
                tx(3, at(2026, 12, 24, 0, 0)),
                tx(4, at(2026, 12, 25, 0, 0)),
                tx(5, at(2026, 12, 24, 12), spaceId = personal)
            )
        )

        val next = run(now = at(2026, 12, 25, 11))

        assertEquals(listOf("가계부_공통 생활비_2026-12-23.csv", "가계부_공통 생활비_2026-12-24.csv"), folder.files.keys.toList())
        assertEquals(listOf("가게1", "가게2"), titles(folder.files.getValue("가계부_공통 생활비_2026-12-23.csv")))
        assertEquals(listOf("가게3"), titles(folder.files.getValue("가계부_공통 생활비_2026-12-24.csv")))
        assertEquals(at(2026, 12, 26), next)
        assertEquals(1, repository.scheduleFlow.value.lastRun?.rowCount)

        // 다시 실행돼도 같은 날을 또 저장하지 않음
        folder.files.clear()
        run(now = at(2026, 12, 25, 12))
        assertTrue(folder.files.isEmpty())
    }

    @Test
    fun `처음부터 쌓아 담는 예약은 놓친 날이 여러 번이어도 마지막 하나만 저장한다`() = runTest {
        val repository = FakeCsvScheduleRepository(
            on.copy(frequency = DAILY, range = CsvScheduleRange.CURRENT_MONTH, handledUntil = millis(at(2026, 12, 10)))
        )
        runner(repository, listOf(tx(1, at(2026, 12, 1)), tx(2, at(2026, 11, 26), spaceId = personal)))(now = at(2026, 12, 20, 10))

        // 전체 장부는 장부마다 자기 월 기준일로 나눔 (개인 용돈은 11.25부터)
        assertEquals(listOf("가계부_전체_2026-11-25_2026-12-20.csv"), folder.files.keys.toList())
        assertEquals(listOf("가게2", "가게1"), titles(folder.files.values.single()))
    }

    @Test
    fun `저장하지 못하면 한 번만 알리고 다음에 밀린 파일까지 저장한다`() = runTest {
        val repository = FakeCsvScheduleRepository(
            on.copy(frequency = DAILY, spaceId = shared, handledUntil = millis(at(2026, 12, 23)))
        )
        val run = runner(repository, emptyList())
        folder.broken = true

        assertEquals(at(2026, 12, 25), run(now = at(2026, 12, 24)))
        run(now = at(2026, 12, 25))
        assertEquals(1, notifier.csvFailures)
        assertEquals(false, repository.scheduleFlow.value.lastRun?.success)

        folder.broken = false
        run(now = at(2026, 12, 26))
        assertEquals(3, folder.files.size)
        assertEquals(true, repository.scheduleFlow.value.lastRun?.success)
    }

    @Test
    fun `예약이 꺼져 있으면 저장하지 않고 다음 예약도 없다`() = runTest {
        val repository = FakeCsvScheduleRepository(on.copy(enabled = false))
        assertNull(runner(repository, emptyList())(now = at(2026, 12, 25)))
        assertTrue(folder.files.isEmpty())
    }
}
