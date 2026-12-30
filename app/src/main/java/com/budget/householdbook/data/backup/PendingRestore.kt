package com.budget.householdbook.data.backup

import android.util.Log
import com.budget.householdbook.domain.model.BackupInfo
import java.io.File
import java.io.IOException

/**
 * 준비된 복원 파일을 실제 위치로 옮김
 * - DB와 설정을 아직 아무도 열지 않은 앱 시작 직후(Koin 시작 전)에만 불러야 함
 * - 옮기다가 앱이 꺼져도 다음에 열 때 남은 파일부터 이어서 옮김
 */
object PendingRestore {

    @Volatile
    private var restored: BackupInfo? = null

    fun consumeRestored(): BackupInfo? = restored.also { restored = null }

    /** @return 복원했으면 true */
    fun applyIfReady(locations: BackupLocations): Boolean {
        val ready = locations.readyDir
        if (!ready.isDirectory) {
            // 저장·검사 중에 앱이 꺼져 남은 임시 파일 (앱 시작 직후라 쓰는 중인 것은 없음)
            locations.workDir.deleteRecursively()
            return false
        }
        return try {
            replace(File(ready, BackupManifest.DATABASE), locations.dbFile, locations.previousDir, SQLITE_SIDE_FILES)
            replace(File(ready, BackupManifest.SETTINGS), locations.prefsFile, locations.previousDir, emptyList())
            restored = BackupManifest.read(File(ready, BackupManifest.MANIFEST))?.second
            // 준비 폴더를 먼저 지워야 이전 파일만 남은 상태에서 다시 적용하지 않음
            ready.deleteRecursively()
            locations.workDir.deleteRecursively()
            true
        } catch (e: IOException) {
            // 나중에 갑자기 적용되어 그 사이 적은 기록이 사라지지 않도록 이번 복원은 포기
            Log.w("PendingRestore", "복원 파일을 옮기지 못함", e)
            ready.deleteRecursively()
            false
        }
    }

    private fun replace(staged: File, target: File, previousDir: File, sideFiles: List<String>) {
        // 지난번에 이미 옮긴 파일
        if (!staged.exists()) return
        previousDir.mkdirs()
        target.parentFile?.mkdirs()
        // 이전 DB의 -wal이 남으면 새 DB에 잘못 적용되므로 함께 치움
        val current = (listOf("") + sideFiles).map { File(target.path + it) }.filter { it.exists() }
        val moved = mutableListOf<Pair<File, File>>()
        try {
            for (file in current) {
                val backup = File(previousDir, file.name)
                backup.delete()
                move(file, backup)
                moved += file to backup
            }
            move(staged, target)
        } catch (e: IOException) {
            moved.forEach { (original, backup) -> backup.renameTo(original) }
            throw e
        }
    }

    private fun move(from: File, to: File) {
        if (!from.renameTo(to)) throw IOException("${from.name} 이동 실패")
    }

    private val SQLITE_SIDE_FILES = listOf("-wal", "-shm", "-journal")
}
