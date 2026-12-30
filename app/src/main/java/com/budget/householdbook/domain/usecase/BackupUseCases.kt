package com.budget.householdbook.domain.usecase

import com.budget.householdbook.domain.model.BackupInfo
import com.budget.householdbook.domain.repository.AppRestarter
import com.budget.householdbook.domain.repository.BackupRepository
import com.budget.householdbook.domain.repository.MealWidgetRefresher
import com.budget.householdbook.domain.repository.SharedSyncRepository

/** 이 휴대폰의 기록과 설정을 고른 파일 하나로 저장 */
class CreateBackupUseCase(private val backupRepository: BackupRepository) {
    suspend operator fun invoke(uri: String): BackupInfo = backupRepository.create(uri)
}

/** 복원하기 전에 백업 파일이 맞는지 확인하고 내용을 요약 */
class InspectBackupUseCase(private val backupRepository: BackupRepository) {
    suspend operator fun invoke(uri: String): BackupInfo = backupRepository.inspect(uri)
}

/**
 * 백업 파일로 이 휴대폰의 기록과 설정을 바꿈
 * - 파일 검사가 끝난 뒤에만 로그아웃하고 앱을 다시 엶. 검사에 실패하면 지금 기록과 로그인은 그대로
 * - 실제로 바꾸는 것은 앱이 다시 열릴 때 (DB와 설정을 쓰는 중에 파일이 바뀌지 않도록)
 */
class RestoreBackupUseCase(
    private val backupRepository: BackupRepository,
    private val sharedSyncRepository: SharedSyncRepository,
    private val appRestarter: AppRestarter
) {
    suspend operator fun invoke(uri: String) {
        backupRepository.prepareRestore(uri)
        sharedSyncRepository.signOutGoogleAccount()
        appRestarter.restart()
    }
}

/** 방금 복원을 마치고 열린 것이면 그 백업의 내용 (한 번만), 아니면 null */
class ConsumeRestoredBackupUseCase(
    private val backupRepository: BackupRepository,
    private val widgetRefresher: MealWidgetRefresher
) {
    operator fun invoke(): BackupInfo? = backupRepository.consumeRestored()?.also { widgetRefresher.refresh() }
}
