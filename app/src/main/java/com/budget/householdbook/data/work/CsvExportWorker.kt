package com.budget.householdbook.data.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.budget.householdbook.domain.usecase.RunCsvScheduleUseCase
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * CSV 예약 저장: 밀린 예약을 저장한 뒤 다음 예약 시각에 다시 실행되도록 이어서 예약
 * - 저장에 실패해도 다음 예약은 이어져야 하므로 항상 success (실패는 설정 화면과 알림으로 알림)
 */
class CsvExportWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params), KoinComponent {

    private val runCsvSchedule: RunCsvScheduleUseCase by inject()
    private val scheduler: BackgroundWorkScheduler by inject()

    override suspend fun doWork(): Result {
        val next = runCsvSchedule()
        if (next != null) scheduler.continueCsvSchedule(next.toInstant().toEpochMilli())
        return Result.success()
    }
}
