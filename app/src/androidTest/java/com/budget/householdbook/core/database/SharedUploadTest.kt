package com.budget.householdbook.core.database

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.budget.householdbook.data.local.entity.LedgerSpaceEntity
import com.budget.householdbook.data.local.entity.TransactionEntity
import com.budget.householdbook.domain.model.SpaceType
import com.budget.householdbook.domain.model.SyncStatus
import com.budget.householdbook.domain.model.TransactionType
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** 공통 생활비 전체를 올리는 것은 공유 장부에 새로 연결될 때 한 번뿐이어야 함 */
@RunWith(AndroidJUnit4::class)
class SharedUploadTest {

    private lateinit var db: AppDatabase
    private val spaces get() = db.ledgerSpaceDao()
    private val transactions get() = db.transactionDao()

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, AppDatabase::class.java).build()
        spaces.insertSpacesIfEmpty(
            listOf(
                LedgerSpaceEntity(id = SHARED, name = "공통 생활비", type = SpaceType.SHARED),
                LedgerSpaceEntity(id = PERSONAL, name = "개인 용돈", type = SpaceType.PERSONAL)
            )
        )
        transactions.insertTransaction(tx("장보기", SHARED))
        transactions.insertTransaction(tx("커피", PERSONAL))
        Unit
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun 새_공유_장부에_연결되면_공통_생활비만_모두_올릴_대상이_된다() = runBlocking {
        connect(ROOM)
        assertEquals(listOf("장보기"), pending())
        assertEquals(SyncStatus.SYNCED, transactions.getByRemoteId("r-커피")?.syncStatus)
    }

    @Test
    fun 같은_장부를_계속_쓰면_이미_올린_내역을_다시_올리지_않는다() = runBlocking {
        connect(ROOM)
        uploadAll()
        // 멤버 이름이 바뀌거나 다시 로그인해 같은 설정을 저장하는 경우
        connect(ROOM, members = "가, 나")
        assertEquals(emptyList<String>(), pending())
    }

    @Test
    fun 다른_공유_장부로_옮기면_다시_모두_올린다() = runBlocking {
        connect(ROOM)
        uploadAll()
        connect("HB-WXYZ-6789")
        assertEquals(listOf("장보기"), pending())
    }

    @Test
    fun 혼자_쓰기로_돌아가면_올릴_대상을_만들지_않고_다시_연결하면_만든다() = runBlocking {
        connect(ROOM)
        uploadAll()
        spaces.updateShareConfig(SHARED, "나", null, false)
        assertEquals(emptyList<String>(), pending())
        connect(ROOM)
        assertEquals(listOf("장보기"), pending())
    }

    @Test
    fun 올리는_사이에_다시_고친_내역은_다음에_또_올린다() = runBlocking {
        connect(ROOM)
        val uploading = transactions.getPendingUploadTransactions(SHARED).single()
        transactions.insertTransaction(uploading.copy(amount = 2_000, updatedAt = uploading.updatedAt + 1))
        transactions.markUploaded(uploading.id, uploading.updatedAt)
        assertEquals(listOf("장보기"), pending())
    }

    private suspend fun connect(code: String, members: String = "나") = spaces.updateShareConfig(SHARED, members, code, true)

    private suspend fun uploadAll() =
        transactions.getPendingUploadTransactions(SHARED).forEach { transactions.markUploaded(it.id, it.updatedAt) }

    private suspend fun pending() = transactions.getPendingUploadTransactions(SHARED).map { it.merchantOrTitle }

    private fun tx(title: String, spaceId: String) = TransactionEntity(
        remoteId = "r-$title", spaceId = spaceId, type = TransactionType.EXPENSE, amount = 1_000, categoryId = 1L,
        merchantOrTitle = title, transactionDate = 1L, updatedAt = 1L, syncStatus = SyncStatus.SYNCED
    )

    private companion object {
        const val SHARED = AppDatabase.SPACE_ID_SHARED
        const val PERSONAL = AppDatabase.SPACE_ID_PERSONAL
        const val ROOM = "HB-ABCD-2345"
    }
}
