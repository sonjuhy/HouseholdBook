package com.budget.householdbook.domain.model

import com.budget.householdbook.core.common.BillingCycleCalculator
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

enum class CsvScheduleFrequency(val label: String) {
    DAILY("매일"),
    WEEKLY("매주"),
    MONTHLY("매월")
}

/** 예약 파일 하나에 담을 기간 (저장하는 날 기준) */
enum class CsvScheduleRange {
    /** 매일: 어제 하루, 매주: 지난 7일, 매월: 끝난 지난 정산 달 */
    PREVIOUS,

    /** 이번 정산 달 첫날부터 저장하는 날까지 */
    CURRENT_MONTH,

    /** 지지난 정산 달 첫날부터 저장하는 날까지 */
    LAST_3_MONTHS;

    fun label(frequency: CsvScheduleFrequency): String = when (this) {
        PREVIOUS -> when (frequency) {
            CsvScheduleFrequency.DAILY -> "어제 하루"
            CsvScheduleFrequency.WEEKLY -> "지난 7일"
            CsvScheduleFrequency.MONTHLY -> "지난 달"
        }
        CURRENT_MONTH -> "이번 달 처음부터"
        LAST_3_MONTHS -> "최근 3개월"
    }
}

/** 마지막 예약 저장 결과 */
data class CsvScheduleRun(
    val at: Long,
    val success: Boolean,
    /** 저장한 파일 이름 (실패면 빈 값) */
    val fileName: String = "",
    val rowCount: Int = 0
)

/**
 * CSV 예약 저장 설정
 * @property dayOfMonth 1..31. 그 날이 없는 달은 그 달의 마지막 날
 * @property minuteOfDay 저장할 시각 (0시부터 센 분)
 * @property spaceId 저장할 장부 (null이면 전체)
 * @property folderUri 사용자가 고른 폴더
 * @property handledUntil 여기까지의 예약은 처리함 (Epoch Millis). 휴대폰이 꺼져 놓친 예약을 찾는 기준
 */
data class CsvSchedule(
    val enabled: Boolean = false,
    val frequency: CsvScheduleFrequency = CsvScheduleFrequency.MONTHLY,
    val dayOfWeek: DayOfWeek = DayOfWeek.MONDAY,
    val dayOfMonth: Int = 1,
    val minuteOfDay: Int = 9 * 60,
    val spaceId: String? = null,
    val range: CsvScheduleRange = CsvScheduleRange.PREVIOUS,
    val folderUri: String? = null,
    val folderName: String = "",
    val handledUntil: Long = 0L,
    val lastRun: CsvScheduleRun? = null
) {
    /** [after]보다 뒤에 오는 첫 예약 시각 */
    fun nextOccurrenceAfter(after: ZonedDateTime): ZonedDateTime {
        val time = LocalTime.of(minuteOfDay / 60, minuteOfDay % 60)
        val today = after.toLocalDate()
        fun at(date: LocalDate) = date.atTime(time).atZone(after.zone)
        return when (frequency) {
            CsvScheduleFrequency.DAILY -> at(today).takeIf { it.isAfter(after) } ?: at(today.plusDays(1))
            CsvScheduleFrequency.WEEKLY -> {
                val date = today.with(TemporalAdjusters.nextOrSame(dayOfWeek))
                at(date).takeIf { it.isAfter(after) } ?: at(date.plusWeeks(1))
            }
            CsvScheduleFrequency.MONTHLY -> {
                fun inMonth(month: YearMonth) = at(month.atDay(dayOfMonth.coerceIn(1, month.lengthOfMonth())))
                val month = YearMonth.from(today)
                inMonth(month).takeIf { it.isAfter(after) } ?: inMonth(month.plusMonths(1))
            }
        }
    }

    /**
     * 아직 처리하지 않은 지난 예약 (오래된 순)
     * - 직전 기간만 담는 예약은 빠진 날이 없도록 놓친 것을 모두 (최근 [MAX_CATCH_UP]개까지)
     * - 처음부터 쌓아 담는 예약은 마지막 하나면 충분
     */
    fun dueOccurrences(now: ZonedDateTime): List<ZonedDateTime> {
        if (!enabled) return emptyList()
        val due = ArrayDeque<ZonedDateTime>()
        var next = nextOccurrenceAfter(Instant.ofEpochMilli(handledUntil).atZone(now.zone))
        while (!next.isAfter(now)) {
            due.addLast(next)
            if (due.size > MAX_CATCH_UP) due.removeFirst()
            next = nextOccurrenceAfter(next)
        }
        return if (range == CsvScheduleRange.PREVIOUS) due.toList() else due.takeLast(1)
    }

    /** 다음에 작업을 실행할 시각. 밀린 예약이 있으면 지금, 꺼져 있으면 null */
    fun nextRunAt(now: ZonedDateTime): ZonedDateTime? = when {
        !enabled -> null
        dueOccurrences(now).isNotEmpty() -> now
        else -> nextOccurrenceAfter(now)
    }

    /** [date]에 저장하는 파일에 담을 첫날과 마지막 날 (장부마다 자기 월 기준일로 계산) */
    fun datesFor(date: LocalDate, billingStartDay: Int): Pair<LocalDate, LocalDate> {
        fun period(offset: Int) = BillingCycleCalculator.calculatePeriod(date, billingStartDay, offset, ZoneId.systemDefault())
        return when (range) {
            CsvScheduleRange.PREVIOUS -> when (frequency) {
                CsvScheduleFrequency.DAILY -> date.minusDays(1) to date.minusDays(1)
                CsvScheduleFrequency.WEEKLY -> date.minusDays(7) to date.minusDays(1)
                CsvScheduleFrequency.MONTHLY -> period(-1).let { it.startDate to it.endDateInclusive }
            }
            CsvScheduleRange.CURRENT_MONTH -> period(0).startDate to date
            CsvScheduleRange.LAST_3_MONTHS -> period(-2).startDate to date
        }
    }

    /** 저장 시각이 바뀌는 설정이 같은지 */
    fun hasSameTiming(other: CsvSchedule): Boolean =
        frequency == other.frequency && dayOfWeek == other.dayOfWeek &&
            dayOfMonth == other.dayOfMonth && minuteOfDay == other.minuteOfDay

    companion object {
        const val MAX_CATCH_UP = 31
    }
}
