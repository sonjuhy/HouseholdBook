package com.budget.householdbook.data.backup

import android.content.Context
import com.budget.householdbook.core.database.AppDatabase
import java.io.File

/**
 * 백업·복원에서 다루는 파일 위치
 * @property workDir 임시 파일을 두는 곳. DB·설정과 같은 저장 공간이라 이름 바꾸기로 한 번에 옮길 수 있음
 */
class BackupLocations(val dbFile: File, val prefsFile: File, val workDir: File) {
    /** 검사가 끝나 다음에 앱을 열 때 적용할 파일들 (폴더가 있으면 준비가 끝난 것) */
    val readyDir: File get() = File(workDir, "ready")

    /** 바꾸는 동안 잠시 두는 이전 파일들 */
    val previousDir: File get() = File(workDir, "previous")

    companion object {
        fun of(context: Context) = BackupLocations(
            dbFile = context.getDatabasePath(AppDatabase.FILE_NAME),
            // DataStore(household_user_prefs)가 쓰는 파일
            prefsFile = File(context.filesDir, "datastore/household_user_prefs.preferences_pb"),
            workDir = File(context.noBackupFilesDir, "backup")
        )
    }
}
