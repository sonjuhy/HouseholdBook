package com.budget.householdbook.data.work

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.budget.householdbook.domain.repository.BackgroundTaskScheduler
import java.util.concurrent.TimeUnit

/**
 * WorkManager 백그라운드 작업 예약 창구
 * - SyncWorker: 오프라인에서 쌓인 공통 생활비 변경(PENDING_UPLOAD / PENDING_DELETE)을 인터넷 연결 시 업로드
 * - QuickInquiryWorker: [Beta] KB 빠른조회 주기적 자동 갱신
 * - StatusCheckWorker: 결제 알림 읽기 권한이 꺼져 자동 기록이 멈췄는지 확인
 * - CsvExportWorker: 고른 날짜·시각에 거래 내역을 CSV로 저장
 */
class BackgroundWorkScheduler(private val context: Context) : BackgroundTaskScheduler {

    private val workManager: WorkManager
        get() = WorkManager.getInstance(context)

    private val networkConstraint = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    /**
     * 동기화 실패(오프라인 등) 시 호출: 인터넷이 연결되는 즉시 1회 업로드를 시도합니다.
     * 이미 예약된 작업이 있으면 그대로 둡니다.
     */
    fun requestSharedSync() {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(networkConstraint)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        workManager.enqueueUniqueWork(SYNC_ONE_TIME, ExistingWorkPolicy.KEEP, request)
    }

    /**
     * 놓친 변경을 보정하기 위한 주기 동기화 (앱 시작 시 1회 등록, 이미 있으면 유지)
     */
    override fun ensurePeriodicSync() {
        val request = PeriodicWorkRequestBuilder<SyncWorker>(PERIODIC_SYNC_HOURS, TimeUnit.HOURS)
            .setConstraints(networkConstraint)
            .build()
        workManager.enqueueUniquePeriodicWork(SYNC_PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** 자동 기록 멈춤(알림 읽기 권한 꺼짐) 확인: 12시간마다, 이미 있으면 유지 */
    override fun ensurePeriodicStatusCheck() {
        val request = PeriodicWorkRequestBuilder<StatusCheckWorker>(STATUS_CHECK_HOURS, TimeUnit.HOURS).build()
        workManager.enqueueUniquePeriodicWork(STATUS_CHECK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /**
     * KB 빠른조회 자동 갱신 켜기/끄기 및 주기 변경
     */
    override fun applyKbAutoInquiry(enabled: Boolean, intervalHours: Int) {
        if (!enabled) {
            workManager.cancelUniqueWork(KB_QUICK_INQUIRY)
            return
        }
        val request = PeriodicWorkRequestBuilder<QuickInquiryWorker>(
            intervalHours.coerceIn(MIN_KB_INTERVAL_HOURS, MAX_KB_INTERVAL_HOURS).toLong(),
            TimeUnit.HOURS
        )
            .setConstraints(networkConstraint)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.MINUTES)
            .build()
        // 주기가 바뀌었을 수 있으므로 UPDATE로 기존 예약을 갱신
        workManager.enqueueUniquePeriodicWork(KB_QUICK_INQUIRY, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    override fun applyCsvSchedule(runAtMillis: Long?) {
        if (runAtMillis == null) {
            workManager.cancelUniqueWork(CSV_EXPORT)
        } else {
            enqueueCsvExport(runAtMillis, ExistingWorkPolicy.REPLACE)
        }
    }

    override fun ensureCsvSchedule(runAtMillis: Long) = enqueueCsvExport(runAtMillis, ExistingWorkPolicy.KEEP)

    /** 실행 중인 [CsvExportWorker]가 다음 예약을 이어 붙임 (REPLACE는 실행 중인 자신을 취소하므로 쓰지 않음) */
    fun continueCsvSchedule(runAtMillis: Long) = enqueueCsvExport(runAtMillis, ExistingWorkPolicy.APPEND_OR_REPLACE)

    /** 정확한 알람 권한 없이 WorkManager로 예약하므로 절전 중이면 조금 늦게 실행될 수 있음 */
    private fun enqueueCsvExport(runAtMillis: Long, policy: ExistingWorkPolicy) {
        val delay = (runAtMillis - System.currentTimeMillis()).coerceAtLeast(0L)
        val request = OneTimeWorkRequestBuilder<CsvExportWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .build()
        workManager.enqueueUniqueWork(CSV_EXPORT, policy, request)
    }

    companion object {
        const val CSV_EXPORT = "household_csv_export"
        const val SYNC_ONE_TIME = "household_shared_sync_once"
        const val SYNC_PERIODIC = "household_shared_sync_periodic"
        const val KB_QUICK_INQUIRY = "household_kb_quick_inquiry"
        const val STATUS_CHECK = "household_collection_status_check"
        private const val STATUS_CHECK_HOURS = 12L

        private const val PERIODIC_SYNC_HOURS = 6L
        const val MIN_KB_INTERVAL_HOURS = 1
        const val MAX_KB_INTERVAL_HOURS = 24

        /** 설정 화면에서 고를 수 있는 KB 자동 조회 주기(시간) */
        val KB_INTERVAL_OPTIONS = listOf(3, 6, 12, 24)
    }
}
