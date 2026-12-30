package com.budget.householdbook.data.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.DocumentsContract
import androidx.datastore.core.CorruptionException
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.room.Room
import androidx.room.RoomDatabase
import com.budget.householdbook.core.database.AppDatabase
import com.budget.householdbook.core.database.Migrations
import com.budget.householdbook.core.datastore.SettingsBackupRules
import com.budget.householdbook.domain.model.BackupException
import com.budget.householdbook.domain.model.BackupInfo
import com.budget.householdbook.domain.repository.BackupRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * 백업 파일(zip) = 장부 DB 전체 + 앱 설정 + 설명서
 * - 저장소 권한 없이 사용자가 고른 그 파일만 읽고 씀
 * - 구글 로그인 정보와 초대번호는 파일에 넣지 않음
 * - CSV 예약 저장(폴더 권한은 휴대폰마다 다름)과 알림 이력은 옮기지 않음
 */
class AndroidBackupRepository(
    private val context: Context,
    private val database: AppDatabase,
    private val locations: BackupLocations = BackupLocations.of(context)
) : BackupRepository {

    override suspend fun create(uri: String): BackupInfo = inWorkDir { dir ->
        val target = Uri.parse(uri)
        var writing = false
        try {
            val dbCopy = File(dir, BackupManifest.DATABASE)
            copyLiveDatabase(dbCopy)

            val settingsCopy = File(dir, BackupManifest.SETTINGS)
            var wasSharing = false
            if (locations.prefsFile.exists()) locations.prefsFile.copyTo(settingsCopy)
            editSettings(settingsCopy) { prefs ->
                wasSharing = SettingsBackupRules.isSharing(prefs)
                SettingsBackupRules.removeLogin(prefs)
            }

            val info = openPlain(dbCopy).use { db ->
                // 별도 -wal 없이 파일 하나로 합침
                db.rawQuery("PRAGMA journal_mode=DELETE", null).use { it.moveToFirst() }
                val isShared = wasSharing && db.count(
                    "SELECT COUNT(*) FROM ledger_spaces WHERE id = ? AND isRemoteShared = 1 AND inviteCode IS NOT NULL",
                    AppDatabase.SPACE_ID_SHARED
                ) > 0
                db.execSQL(
                    "UPDATE ledger_spaces SET inviteCode = NULL, isRemoteShared = 0, memberNamesCsv = '나' WHERE id = ? AND isRemoteShared = 1",
                    arrayOf(AppDatabase.SPACE_ID_SHARED)
                )
                db.summarize(createdAt = System.currentTimeMillis(), appVersion = appVersion(), isShared = isShared)
            }
            File(dir, BackupManifest.MANIFEST).writeText(BackupManifest.write(info))

            val stream = context.contentResolver.openOutputStream(target, "wt")
                ?: throw BackupException("파일을 열지 못했어요.")
            writing = true
            ZipOutputStream(stream.buffered()).use { zip ->
                for (name in listOf(BackupManifest.MANIFEST, BackupManifest.DATABASE, BackupManifest.SETTINGS)) {
                    zip.putNextEntry(ZipEntry(name))
                    File(dir, name).inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
            info
        } catch (e: Exception) {
            // 쓰다 만 파일을 백업으로 착각하지 않도록 지움
            if (writing) runCatching { DocumentsContract.deleteDocument(context.contentResolver, target) }
            throw e
        }
    }

    override suspend fun inspect(uri: String): BackupInfo = inWorkDir { dir -> extract(uri, dir) }

    override suspend fun prepareRestore(uri: String) {
        inWorkDir { dir ->
            val info = extract(uri, dir)
            val db = File(dir, BackupManifest.DATABASE)
            checkDatabase(db, info)
            migrateAndClean(db, info)
            editSettings(File(dir, BackupManifest.SETTINGS)) { prefs ->
                SettingsBackupRules.removeLogin(prefs)
                SettingsBackupRules.prepareForRestoredApp(prefs)
            }
            // 여기까지 통과한 것만 다음에 앱을 열 때 적용 (폴더 이름을 바꾸는 순간 준비가 끝남)
            locations.readyDir.deleteRecursively()
            if (!dir.renameTo(locations.readyDir)) throw BackupException("복원할 파일을 준비하지 못했어요.")
        }
    }

    override fun consumeRestored(): BackupInfo? = PendingRestore.consumeRestored()

    /** 쓰기를 잠시 막고 DB와 아직 합쳐지지 않은 변경(-wal)을 같은 시점으로 복사 */
    private fun copyLiveDatabase(target: File) {
        database.runInTransaction {
            locations.dbFile.copyTo(target)
            File(locations.dbFile.path + "-wal").takeIf { it.exists() }?.copyTo(File(target.path + "-wal"))
        }
    }

    private fun extract(uri: String, dir: File): BackupInfo {
        val stream = context.contentResolver.openInputStream(Uri.parse(uri)) ?: throw BackupException("파일을 열지 못했어요.")
        try {
            stream.use { unzipKnownEntries(it, dir) }
        } catch (e: ZipException) {
            throw BackupException(NOT_BACKUP, e)
        }
        val (format, info) = BackupManifest.read(File(dir, BackupManifest.MANIFEST)) ?: throw BackupException(NOT_BACKUP)
        if (format > BackupManifest.FORMAT || info.dbVersion > AppDatabase.VERSION) {
            throw BackupException("더 새로운 버전의 앱에서 만든 백업이에요. 앱을 업데이트한 뒤 다시 해 주세요.")
        }
        if (BackupManifest.ENTRIES.any { !File(dir, it).exists() }) throw BackupException(DAMAGED)
        return info
    }

    /** 정해진 이름만 꺼내고, 비정상적으로 큰 파일은 거부 */
    private fun unzipKnownEntries(input: InputStream, dir: File) {
        var total = 0L
        val buffer = ByteArray(64 * 1024)
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.name !in BackupManifest.ENTRIES) continue
                File(dir, entry.name).outputStream().use { out ->
                    while (true) {
                        val read = zip.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_UNZIPPED_BYTES) throw BackupException(NOT_BACKUP)
                        out.write(buffer, 0, read)
                    }
                }
            }
        }
    }

    /**
     * 손상된 파일인지 먼저 확인
     * (Room은 읽을 수 없는 DB를 지우고 빈 DB로 새로 만들 수 있어, 그 전에 걸러야 함)
     */
    private fun checkDatabase(file: File, info: BackupInfo) {
        val ok = runCatching {
            openPlain(file).use { db ->
                val healthy = db.rawQuery("PRAGMA quick_check", null).use { it.moveToFirst() && it.getString(0) == "ok" }
                healthy && db.version == info.dbVersion &&
                    db.summarize(info.createdAt, info.appVersion, info.isShared) == info
            }
        }.getOrDefault(false)
        if (!ok) throw BackupException(DAMAGED)
    }

    /** 이전 버전에서 만든 백업이면 지금 구조로 올리고, 서버에서 다시 받을 내역을 정리 */
    private fun migrateAndClean(file: File, info: BackupInfo) {
        val room = Room.databaseBuilder(context, AppDatabase::class.java, file.absolutePath)
            .addMigrations(*Migrations.ALL)
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .build()
        try {
            val db = room.openHelper.writableDatabase
            if (info.isShared) {
                // 백업한 뒤 상대가 고치거나 지운 내역을 예전 내용으로 다시 올리지 않도록, 이미 서버에 있는 것은 뺌
                db.execSQL(
                    "DELETE FROM transactions WHERE spaceId = ? AND syncStatus = 'SYNCED'",
                    arrayOf(AppDatabase.SPACE_ID_SHARED)
                )
                // 원래 결제가 빠진 취소 알림은 직접 고르도록 바꿈
                db.execSQL(
                    """
                    UPDATE pending_transactions SET queueKind = 'CANCEL_UNMATCHED', matchedTransactionId = NULL
                    WHERE queueKind = 'CANCEL_MATCHED' AND matchedTransactionId NOT IN (SELECT id FROM transactions)
                    """.trimIndent()
                )
            }
        } catch (e: Exception) {
            throw BackupException(DAMAGED, e)
        } finally {
            room.close()
        }
    }

    private suspend fun editSettings(file: File, transform: (MutablePreferences) -> Unit) {
        val job = Job()
        try {
            PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file }.edit { transform(it) }
        } catch (e: CorruptionException) {
            throw BackupException(DAMAGED, e)
        } finally {
            job.cancelAndJoin()
        }
    }

    private suspend fun <T> inWorkDir(block: suspend (File) -> T): T = withContext(Dispatchers.IO) {
        val dir = File(locations.workDir, "tmp-" + UUID.randomUUID())
        try {
            if (!dir.mkdirs()) throw BackupException("임시 파일을 만들지 못했어요. 저장 공간을 확인해 주세요.")
            block(dir)
        } catch (e: CancellationException) {
            throw e
        } catch (e: BackupException) {
            throw e
        } catch (e: Exception) {
            throw BackupException("파일을 읽거나 쓰지 못했어요. 저장 공간과 파일 위치를 확인해 주세요.", e)
        } finally {
            dir.deleteRecursively()
        }
    }

    /** 손상된 DB를 만나도 파일을 지우지 않도록 오류 처리를 비워 둠 */
    private fun openPlain(file: File): SQLiteDatabase =
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE) { }

    private fun SQLiteDatabase.summarize(createdAt: Long, appVersion: String, isShared: Boolean): BackupInfo {
        val inSpace = "SELECT COUNT(*) FROM transactions WHERE spaceId = ? AND syncStatus != 'PENDING_DELETE'"
        return BackupInfo(
            createdAt = createdAt,
            appVersion = appVersion,
            dbVersion = version,
            isShared = isShared,
            personalCount = count(inSpace, AppDatabase.SPACE_ID_PERSONAL),
            sharedCount = count(inSpace, AppDatabase.SPACE_ID_SHARED),
            // 비상금 기록은 DB 4버전부터 있음
            pocketCount = if (version >= 4) count("SELECT COUNT(*) FROM pocket_entries") else 0,
            mealCount = count("SELECT COUNT(*) FROM meal_saving_logs")
        )
    }

    private fun SQLiteDatabase.count(sql: String, vararg args: String): Int =
        rawQuery(sql, args).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    private fun appVersion(): String =
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()

    private companion object {
        const val MAX_UNZIPPED_BYTES = 300L * 1024 * 1024
        const val NOT_BACKUP = "가계부 백업 파일이 아니에요. '가계부_백업'으로 시작하는 zip 파일을 골라 주세요."
        const val DAMAGED = "백업 파일이 손상돼 복원하지 않았어요. 지금 기록은 그대로예요."
    }
}
