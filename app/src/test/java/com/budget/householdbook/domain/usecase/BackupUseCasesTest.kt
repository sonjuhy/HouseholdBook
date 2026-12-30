package com.budget.householdbook.domain.usecase

import com.budget.householdbook.domain.model.BackupException
import com.budget.householdbook.domain.model.BackupInfo
import com.budget.householdbook.domain.repository.AppRestarter
import com.budget.householdbook.domain.repository.BackupRepository
import com.budget.householdbook.domain.repository.SharedSyncRepository
import com.budget.householdbook.ui.settings.backupFileName
import com.budget.householdbook.ui.settings.backupSummary
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

class BackupUseCasesTest {

    private val steps = mutableListOf<String>()
    private val info = BackupInfo(
        createdAt = ZonedDateTime.of(2026, 12, 30, 21, 5, 0, 0, SEOUL).toInstant().toEpochMilli(),
        appVersion = "0.0.1", dbVersion = 4, isShared = false,
        personalCount = 12, sharedCount = 34, pocketCount = 5, mealCount = 6
    )

    private inner class FakeBackup(var failure: Exception? = null, var restored: BackupInfo? = null) : BackupRepository {
        override suspend fun create(uri: String) = info
        override suspend fun inspect(uri: String) = info
        override suspend fun prepareRestore(uri: String) {
            failure?.let { throw it }
            steps += "prepare"
        }
        override fun consumeRestored() = restored.also { restored = null }
    }

    private val sync = object : SharedSyncRepository by FakeSharedSyncRepository() {
        override suspend fun signOutGoogleAccount() { steps += "signOut" }
    }
    private val restarter = object : AppRestarter {
        override fun restart() { steps += "restart" }
    }

    @Test
    fun 복원은_파일_준비_로그아웃_다시_열기_순서로_한다() = runBlocking {
        RestoreBackupUseCase(FakeBackup(), sync, restarter)("uri")
        assertEquals(listOf("prepare", "signOut", "restart"), steps)
    }

    @Test
    fun 파일이_손상됐으면_로그아웃하지도_다시_열지도_않는다() = runBlocking {
        val result = runCatching { RestoreBackupUseCase(FakeBackup(BackupException("손상")), sync, restarter)("uri") }
        assertTrue(result.exceptionOrNull() is BackupException)
        assertTrue(steps.isEmpty())
    }

    @Test
    fun 복원_뒤_처음_열_때_한_번만_알리고_위젯을_새로_그린다() {
        val widget = CountingWidgetRefresher()
        val consume = ConsumeRestoredBackupUseCase(FakeBackup(restored = info), widget)
        assertEquals(info, consume())
        assertNull(consume())
        assertEquals(1, widget.count)
    }

    @Test
    fun 함께_쓰던_공통_생활비는_건수를_적지_않는다() {
        assertEquals(
            "2026년 12월 30일 21:05 백업\n용돈 12건 · 공통 생활비 34건 · 내 비상금 5건 · 집밥 6건",
            backupSummary(info, SEOUL)
        )
        assertEquals(
            "2026년 12월 30일 21:05 백업\n용돈 12건 · 내 비상금 5건 · 집밥 6건",
            backupSummary(info.copy(isShared = true), SEOUL)
        )
    }

    @Test
    fun 파일_이름에_날짜와_시각이_들어간다() {
        assertEquals("가계부_백업_20261230_0907.zip", backupFileName(LocalDateTime.of(2026, 12, 30, 9, 7)))
    }

    private companion object {
        val SEOUL: ZoneId = ZoneId.of("Asia/Seoul")
    }
}
