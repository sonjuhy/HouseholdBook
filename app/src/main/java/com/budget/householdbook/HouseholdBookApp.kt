package com.budget.householdbook

import android.app.Application
import com.budget.householdbook.core.notification.BudgetAlertMonitor
import com.budget.householdbook.core.notification.PendingAlertCleaner
import com.budget.householdbook.data.backup.BackupLocations
import com.budget.householdbook.data.backup.PendingRestore
import com.budget.householdbook.data.local.RemovedBankInquiryCleaner
import com.budget.householdbook.di.appModules
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import kotlin.concurrent.thread

class HouseholdBookApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // 준비된 복원이 있으면 DB와 설정을 열기 전에 먼저 바꿈
        PendingRestore.applyIfReady(BackupLocations.of(this))
        val koin = startKoin {
            androidContext(this@HouseholdBookApp)
            modules(appModules)
        }.koin
        // 앱 프로세스가 살아 있는 동안: 예산 80%·100% 알림 감시, 처리된 대기 항목의 알림 정리
        koin.get<BudgetAlertMonitor>().start()
        koin.get<PendingAlertCleaner>().start()
        // 예전 버전에서 저장한 은행 계좌 정보가 남아 있으면 삭제
        thread(name = "bank-inquiry-cleaner") { RemovedBankInquiryCleaner(this).clean() }
    }
}
