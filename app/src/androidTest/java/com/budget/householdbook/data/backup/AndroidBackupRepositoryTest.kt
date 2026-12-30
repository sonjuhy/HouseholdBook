package com.budget.householdbook.data.backup

import android.content.Context
import android.net.Uri
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.budget.householdbook.core.database.AppDatabase
import com.budget.householdbook.domain.model.BackupException
import com.budget.householdbook.domain.model.BackupInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** 앱이 쓰는 실제 DB·설정과 섞이지 않도록 별도 폴더에서 백업 → 복원을 끝까지 확인 */
@RunWith(AndroidJUnit4::class)
class AndroidBackupRepositoryTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val root = File(context.cacheDir, "backup-test")
    private val backupFile = File(root, "backup.zip")
    private val backupUri get() = Uri.fromFile(backupFile).toString()
    private val opened = mutableListOf<AppDatabase>()

    /** 휴대폰 한 대에 해당하는 DB와 설정 */
    private inner class Phone(name: String) {
        val locations = BackupLocations(
            dbFile = File(root, "$name/db/book.db"),
            prefsFile = File(root, "$name/datastore/prefs.preferences_pb"),
            workDir = File(root, "$name/work")
        )
        init { locations.dbFile.parentFile!!.mkdirs() }

        fun open(): AppDatabase = Room.databaseBuilder(context, AppDatabase::class.java, locations.dbFile.absolutePath)
            .build().also { opened += it }

        fun repository(db: AppDatabase) = AndroidBackupRepository(context, db, locations)
    }

    @Before
    fun setUp() {
        root.deleteRecursively()
        root.mkdirs()
        PendingRestore.consumeRestored()
    }

    @After
    fun tearDown() {
        opened.forEach { it.close() }
        root.deleteRecursively()
    }

    @Test
    fun 혼자_쓰던_기록과_설정이_새_휴대폰에_그대로_옮겨진다() = runBlocking {
        val info = backUpOldPhone(shared = false)
        assertEquals(listOf(1, 2, 1, 1), listOf(info.personalCount, info.sharedCount, info.pocketCount, info.mealCount))
        assertFalse(info.isShared)

        val restored = restoreOnNewPhone()

        assertEquals(listOf("내 커피", "동네마트", "올리기 전 내역"), restored.visibleTitles())
        // 서버에 아직 알리지 못한 삭제는 숨긴 상태 그대로 옮겨야 나중에 되살아나지 않음
        assertEquals(listOf("지우는 중"), restored.strings("SELECT merchantOrTitle FROM transactions WHERE syncStatus = 'PENDING_DELETE'"))
        assertEquals(listOf("비상금 시작"), restored.strings("SELECT title FROM pocket_entries"))
        assertEquals(listOf("1"), restored.strings("SELECT COUNT(*) FROM meal_saving_logs"))
        assertEquals(info, PendingRestore.consumeRestored())
        assertNull(PendingRestore.consumeRestored())
    }

    @Test
    fun 함께_쓰던_장부는_서버에_있는_내역을_빼고_올리지_못한_것만_남긴다() = runBlocking {
        assertTrue(backUpOldPhone(shared = true).isShared)

        val restored = restoreOnNewPhone()

        assertEquals(listOf("내 커피", "올리기 전 내역"), restored.strings("SELECT merchantOrTitle FROM transactions ORDER BY id"))
        // 로그인하기 전에는 공유가 꺼져 있고 초대번호도 없음
        assertEquals(listOf("0"), restored.strings("SELECT isRemoteShared FROM ledger_spaces WHERE inviteCode IS NULL AND type = 'SHARED'"))
        // 원래 결제가 빠진 취소 알림은 직접 고르는 상태로
        assertEquals(listOf("CANCEL_UNMATCHED"), restored.strings("SELECT queueKind FROM pending_transactions WHERE matchedTransactionId IS NULL"))
    }

    @Test
    fun 설정은_옮기고_로그인_정보는_파일에도_넣지_않는다() = runBlocking {
        backUpOldPhone(shared = true)
        val bytes = ZipFile(backupFile).use { zip ->
            zip.entries().asSequence().associate { it.name to zip.getInputStream(it).readBytes().toString(Charsets.ISO_8859_1) }
        }
        assertEquals(BackupManifest.ENTRIES, bytes.keys)
        assertFalse(bytes.getValue(BackupManifest.SETTINGS).contains(EMAIL))
        assertFalse(bytes.getValue(BackupManifest.DATABASE).contains(INVITE_CODE))

        restoreOnNewPhone()

        val prefs = readPrefs(newPhone.locations.prefsFile)
        assertEquals("DARK", prefs[THEME])
        assertEquals(false, prefs[LOGGED_IN])
        assertEquals("FREE", prefs[TIER])
        assertNull(prefs[USER_EMAIL])
        assertEquals(true, prefs[ONBOARDING])
        // 새로 설치한 앱에서는 알림 권한을 다시 물어봐야 함
        assertNull(prefs[ASKED])
    }

    @Test
    fun 백업이_아니거나_손상된_파일이면_지금_기록을_바꾸지_않는다() = runBlocking {
        backUpOldPhone(shared = false)
        val good = backupFile.readBytes()
        val entries = ZipFile(backupFile).use { zip -> zip.entries().asSequence().associate { it.name to zip.getInputStream(it).readBytes() } }
        val brokenDb = entries.getValue(BackupManifest.DATABASE).also { db -> for (i in 0 until 4096) db[i] = 7 }

        val bad = mapOf(
            "글자 파일" to "hello".toByteArray(),
            "빈 파일" to ByteArray(0),
            "잘린 파일" to good.copyOf(good.size / 2),
            "DB가 깨진 파일" to zipOf(entries + (BackupManifest.DATABASE to brokenDb)),
            "설정이 깨진 파일" to zipOf(entries + (BackupManifest.SETTINGS to "broken-settings".toByteArray())),
            "DB가 없는 파일" to zipOf(entries - BackupManifest.DATABASE)
        )
        val phone = newPhone
        val db = phone.open().apply { insertTx(1, "지금 기록", PERSONAL) }
        for ((name, content) in bad) {
            backupFile.writeBytes(content)
            val error = runCatching { phone.repository(db).prepareRestore(backupUri) }.exceptionOrNull()
            assertTrue("$name → $error", error is BackupException)
            assertFalse(name, phone.locations.readyDir.exists())
        }
        db.close()
        assertFalse(PendingRestore.applyIfReady(phone.locations))
        assertEquals(listOf("지금 기록"), phone.open().strings("SELECT merchantOrTitle FROM transactions"))
    }

    @Test
    fun 더_새로운_앱에서_만든_백업은_업데이트하라고_알린다() = runBlocking {
        val info = backUpOldPhone(shared = false)
        val entries = ZipFile(backupFile).use { zip -> zip.entries().asSequence().associate { it.name to zip.getInputStream(it).readBytes() } }
        val newer = BackupManifest.write(info.copy(dbVersion = AppDatabase.VERSION + 1)).toByteArray()
        backupFile.writeBytes(zipOf(entries + (BackupManifest.MANIFEST to newer)))

        val error = runCatching { newPhone.repository(newPhone.open()).inspect(backupUri) }.exceptionOrNull()
        assertTrue(error?.message.orEmpty().contains("업데이트"))
    }

    @Test
    fun 옮기다_꺼져도_다음에_열_때_이어서_끝낸다() = runBlocking {
        backUpOldPhone(shared = false)
        val phone = newPhone
        val db = phone.open().apply { insertTx(1, "지금 기록", PERSONAL) }
        phone.repository(db).prepareRestore(backupUri)
        db.close()
        // 이전 DB를 치운 직후에 꺼진 상황
        phone.locations.previousDir.mkdirs()
        assertTrue(phone.locations.dbFile.renameTo(File(phone.locations.previousDir, phone.locations.dbFile.name)))

        assertTrue(PendingRestore.applyIfReady(phone.locations))
        assertEquals(listOf("내 커피", "동네마트", "올리기 전 내역"), phone.open().visibleTitles())
        assertFalse(phone.locations.workDir.exists())
    }

    private val newPhone by lazy { Phone("new") }

    private suspend fun backUpOldPhone(shared: Boolean): BackupInfo {
        val phone = Phone("old")
        val db = phone.open()
        val sql = db.openHelper.writableDatabase
        sql.execSQL(
            "INSERT INTO ledger_spaces (id, name, type, billingStartDay, targetBudgetAmount, memberNamesCsv, inviteCode, isRemoteShared, syncStatus) " +
                "VALUES ('$SHARED', '공통 생활비', 'SHARED', 1, 900000, '가,나', ${if (shared) "'$INVITE_CODE'" else "NULL"}, ${if (shared) 1 else 0}, 'SYNCED')"
        )
        db.insertTx(1, "내 커피", PERSONAL)
        db.insertTx(2, "동네마트", SHARED)
        db.insertTx(3, "올리기 전 내역", SHARED, "PENDING_UPLOAD")
        db.insertTx(4, "지우는 중", SHARED, if (shared) "SYNCED" else "PENDING_DELETE")
        if (shared) sql.execSQL("DELETE FROM transactions WHERE id = 4")
        sql.execSQL(
            "INSERT INTO pending_transactions (sourceType, sourceAppName, rawText, parsedAmount, parsedType, parsedMerchant, occurredAt, queueKind, matchedTransactionId, suggestedSpaceId, status, dedupHash) " +
                "VALUES ('APP_NOTIFICATION', '카드', '취소', 1000, 'EXPENSE', '동네마트', 1, 'CANCEL_MATCHED', 2, '$SHARED', 'PENDING', 'h1')"
        )
        sql.execSQL("INSERT INTO meal_saving_logs (spaceId, dateIso, mealType, count, unitAmount, savedAmount, memo, occurredAt) VALUES ('$SHARED', '2026-12-30', 'LUNCH', 1, 9000, 9000, '', 1)")
        sql.execSQL("INSERT INTO pocket_entries (direction, amount, linkedToPersonal, title, memo, occurredAt) VALUES ('DEPOSIT', 500000, 0, '비상금 시작', '', 1)")
        writePrefs(phone.locations.prefsFile, shared)
        // DB를 닫지 않은 채 백업 (실제 앱처럼 -wal에 남은 변경이 있는 상태)
        return phone.repository(db).create(backupUri)
    }

    private suspend fun restoreOnNewPhone(): AppDatabase {
        val phone = newPhone
        val db = phone.open().apply { insertTx(99, "새 앱에 있던 기록", PERSONAL) }
        phone.repository(db).prepareRestore(backupUri)
        db.close()
        assertTrue(PendingRestore.applyIfReady(phone.locations))
        assertFalse(phone.locations.workDir.exists())
        return phone.open()
    }

    private fun AppDatabase.insertTx(id: Long, title: String, spaceId: String, status: String = "SYNCED") {
        openHelper.writableDatabase.execSQL(
            "INSERT INTO transactions (id, remoteId, spaceId, type, amount, categoryId, merchantOrTitle, memo, isCanceled, authorName, transactionDate, updatedAt, syncStatus) " +
                "VALUES ($id, 'r-$id', '$spaceId', 'EXPENSE', 1000, 1, '$title', '', 0, '나', 1, 1, '$status')"
        )
    }

    /** 앱 화면에 보이는 거래 (지우는 중인 것은 숨김) */
    private fun AppDatabase.visibleTitles() =
        strings("SELECT merchantOrTitle FROM transactions WHERE syncStatus != 'PENDING_DELETE' ORDER BY id")

    private fun AppDatabase.strings(sql: String): List<String> = openHelper.readableDatabase.query(sql).use { c ->
        buildList { while (c.moveToNext()) add(c.getString(0)) }
    }

    private fun zipOf(entries: Map<String, ByteArray>): ByteArray {
        val file = File(root, "made.zip")
        ZipOutputStream(file.outputStream()).use { zip ->
            entries.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content)
                zip.closeEntry()
            }
        }
        return file.readBytes()
    }

    private suspend fun writePrefs(file: File, shared: Boolean) = withStore(file) { store ->
        store.edit {
            it[THEME] = "DARK"
            it[LOGGED_IN] = shared
            it[TIER] = if (shared) "PRO" else "FREE"
            if (shared) it[USER_EMAIL] = EMAIL
            it[ONBOARDING] = true
            it[ASKED] = true
        }
    }

    private suspend fun readPrefs(file: File): Preferences = withStore(file) { it.data.first() }

    private suspend fun <T> withStore(
        file: File,
        block: suspend (androidx.datastore.core.DataStore<Preferences>) -> T
    ): T {
        val job = Job()
        try {
            return block(PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file })
        } finally {
            job.cancelAndJoin()
        }
    }

    private companion object {
        const val SHARED = AppDatabase.SPACE_ID_SHARED
        const val PERSONAL = AppDatabase.SPACE_ID_PERSONAL
        const val EMAIL = "someone@example.com"
        const val INVITE_CODE = "HB-ABCD-2345"
        val THEME = stringPreferencesKey("theme_mode")
        val LOGGED_IN = booleanPreferencesKey("is_logged_in")
        val TIER = stringPreferencesKey("user_tier")
        val USER_EMAIL = stringPreferencesKey("user_email")
        val ONBOARDING = booleanPreferencesKey("has_seen_onboarding")
        val ASKED = booleanPreferencesKey("notification_permission_asked")
    }
}
