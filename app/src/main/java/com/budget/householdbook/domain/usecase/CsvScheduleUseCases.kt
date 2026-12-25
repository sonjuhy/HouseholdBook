package com.budget.householdbook.domain.usecase

import com.budget.householdbook.domain.model.CsvSchedule
import com.budget.householdbook.domain.model.CsvScheduleRun
import com.budget.householdbook.domain.repository.AppNotifier
import com.budget.householdbook.domain.repository.BackgroundTaskScheduler
import com.budget.householdbook.domain.repository.CategoryRepository
import com.budget.householdbook.domain.repository.CsvScheduleRepository
import com.budget.householdbook.domain.repository.ExportFolderWriter
import com.budget.householdbook.domain.repository.LedgerSpaceRepository
import com.budget.householdbook.domain.repository.TransactionRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import java.time.ZonedDateTime

class ObserveCsvScheduleUseCase(private val repository: CsvScheduleRepository) {
    operator fun invoke(): Flow<CsvSchedule> = repository.scheduleFlow
}

/**
 * CSV 예약 저장 설정 바꾸기
 * - 켜거나 저장 시각을 바꾸면 지금부터 새로 셈 (지난 날짜를 한꺼번에 저장하지 않도록)
 * - 폴더·장부·기간만 바꾸면 이어서 셈. 저장하지 못해 밀린 예약이 있으면 바로 다시 저장
 */
class SaveCsvScheduleUseCase(
    private val repository: CsvScheduleRepository,
    private val scheduler: BackgroundTaskScheduler
) {
    suspend operator fun invoke(schedule: CsvSchedule, now: ZonedDateTime = ZonedDateTime.now()): CsvSchedule {
        require(!schedule.enabled || schedule.folderUri != null) { "저장할 폴더를 먼저 골라 주세요." }
        val saved = repository.update { current ->
            val restarts = schedule.enabled && (!current.enabled || !current.hasSameTiming(schedule))
            schedule.copy(
                handledUntil = if (restarts) now.toInstant().toEpochMilli() else current.handledUntil,
                lastRun = current.lastRun
            )
        }
        scheduler.applyCsvSchedule(saved.nextRunAt(now)?.toInstant()?.toEpochMilli())
        return saved
    }
}

/** 예약 파일을 저장할 폴더 고르기: 앱을 닫은 뒤에도 쓸 수 있도록 접근 권한을 유지하고 예약을 켬 */
class ChooseCsvFolderUseCase(
    private val repository: CsvScheduleRepository,
    private val folderWriter: ExportFolderWriter,
    private val saveSchedule: SaveCsvScheduleUseCase
) {
    suspend operator fun invoke(folderUri: String): CsvSchedule {
        val current = repository.scheduleFlow.first()
        val name = folderWriter.keepAccess(folderUri)
        val saved = saveSchedule(current.copy(enabled = true, folderUri = folderUri, folderName = name))
        current.folderUri?.takeIf { it != folderUri }?.let { folderWriter.releaseAccess(it) }
        return saved
    }
}

/**
 * [CsvExportWorker] 밀린 예약을 저장하고 다음 실행 시각을 돌려줌 (예약이 꺼졌으면 null)
 * - 휴대폰이 꺼져 있었어도 파일에 담을 기간은 원래 예약한 날 기준
 * - 저장하지 못하면 처리한 것으로 넘기지 않고 다음 예약 때(또는 설정에서) 다시 저장. 알림은 실패가 시작될 때 한 번만
 */
class RunCsvScheduleUseCase(
    private val repository: CsvScheduleRepository,
    private val spaceRepository: LedgerSpaceRepository,
    private val transactionRepository: TransactionRepository,
    private val categoryRepository: CategoryRepository,
    private val folderWriter: ExportFolderWriter,
    private val notifier: AppNotifier
) {
    suspend operator fun invoke(now: ZonedDateTime = ZonedDateTime.now()): ZonedDateTime? {
        val schedule = repository.scheduleFlow.first()
        for (occurrence in schedule.dueOccurrences(now)) {
            try {
                val run = export(schedule, occurrence, now)
                repository.update {
                    it.copy(handledUntil = maxOf(it.handledUntil, occurrence.toInstant().toEpochMilli()), lastRun = run)
                }
                notifier.cancelCsvExportFailed()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                val alreadyFailing = repository.scheduleFlow.first().lastRun?.success == false
                repository.update { it.copy(lastRun = CsvScheduleRun(at = now.toInstant().toEpochMilli(), success = false)) }
                if (!alreadyFailing) notifier.notifyCsvExportFailed()
                break
            }
        }
        return if (schedule.enabled) schedule.nextOccurrenceAfter(now) else null
    }

    private suspend fun export(schedule: CsvSchedule, occurrence: ZonedDateTime, now: ZonedDateTime): CsvScheduleRun {
        val folder = checkNotNull(schedule.folderUri) { "저장할 폴더가 없습니다." }
        val spaces = spaceRepository.observeAllSpaces().first()
            .filter { schedule.spaceId == null || it.id == schedule.spaceId }
        check(spaces.isNotEmpty()) { "저장할 장부가 없습니다." }

        val date = occurrence.toLocalDate()
        val (csv, rowCount) = buildTransactionsCsv(spaces, transactionRepository, categoryRepository, now.zone) { space ->
            val (first, last) = schedule.datesFor(date, space.billingStartDay)
            first.atStartOfDay(now.zone).toInstant().toEpochMilli() to
                last.plusDays(1).atStartOfDay(now.zone).toInstant().toEpochMilli()
        }
        // 장부마다 월 기준일이 다르면 가장 이른 날부터 가장 늦은 날까지를 이름에 씀
        val dates = spaces.map { schedule.datesFor(date, it.billingStartDay) }
        val first = dates.minOf { it.first }
        val last = dates.maxOf { it.second }
        val label = if (schedule.spaceId == null) "전체" else spaces.first().name
        val fileName = TransactionCsv.fileName(label, first.toString(), last.toString())
        folderWriter.writeText(folder, fileName, csv)
        return CsvScheduleRun(at = now.toInstant().toEpochMilli(), success = true, fileName = fileName, rowCount = rowCount)
    }
}
