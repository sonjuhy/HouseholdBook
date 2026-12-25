package com.budget.householdbook.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.budget.householdbook.core.database.AppDatabase
import com.budget.householdbook.data.local.entity.LedgerSpaceEntity
import com.budget.householdbook.domain.model.CsvSchedule
import com.budget.householdbook.domain.model.CsvScheduleRun
import com.budget.householdbook.domain.model.SpaceType
import com.budget.householdbook.ui.settings.CsvScheduleContent
import com.budget.householdbook.ui.theme.HouseholdBookTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(AndroidJUnit4::class)
class CsvScheduleContentTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val spaces = listOf(
        LedgerSpaceEntity(id = AppDatabase.SPACE_ID_SHARED, name = "공통 생활비", type = SpaceType.SHARED, billingStartDay = 1),
        LedgerSpaceEntity(id = AppDatabase.SPACE_ID_PERSONAL, name = "내 용돈", type = SpaceType.PERSONAL, billingStartDay = 1)
    )
    private var schedule by mutableStateOf(CsvSchedule())
    private var folderRequests = 0

    private fun show(initial: CsvSchedule) {
        schedule = initial
        composeRule.setContent {
            HouseholdBookTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    CsvScheduleContent(
                        schedule = schedule,
                        spaces = spaces,
                        onUpdate = { schedule = it },
                        onPickFolder = { folderRequests++ },
                        now = ZonedDateTime.of(2026, 12, 25, 12, 0, 0, 0, ZoneId.of("Asia/Seoul"))
                    )
                }
            }
        }
    }

    private val on = CsvSchedule(enabled = true, folderUri = "content://folder", folderName = "가계부")

    @Test
    fun 폴더를_고르지_않았으면_켤_때_폴더부터_고른다() {
        show(CsvSchedule())
        composeRule.onNodeWithContentDescription("CSV 예약 저장").performClick()
        assertEquals(1, folderRequests)
        assertEquals(false, schedule.enabled)
    }

    @Test
    fun 매주를_고르면_요일을_고르고_다음_저장일을_보여준다() {
        show(on)
        composeRule.onNodeWithText("매주").performClick()
        composeRule.onNodeWithContentDescription("수요일").performClick()
        composeRule.onNodeWithContentDescription("수요일").assertIsSelected()
        assertEquals(DayOfWeek.WEDNESDAY, schedule.dayOfWeek)
        composeRule.onNodeWithText("다음 저장: 12월 30일(수) 09:00").assertExists()
        composeRule.onNodeWithText("담을 내역: 12.23 ~ 12.29", substring = true).assertExists()
    }

    @Test
    fun 매월은_말일과_30일을_구분해_고를_수_있다() {
        show(on)
        composeRule.onNodeWithContentDescription("매월 30일").performClick()
        composeRule.onNodeWithText("30일이 없는 달은 그 달의 마지막 날에 저장합니다.").assertExists()
        composeRule.onNodeWithContentDescription("매월 말일").performClick()
        composeRule.onNodeWithText("다음 저장: 12월 31일(목) 09:00").assertExists()
        composeRule.onNodeWithText("담을 내역: 11.1 ~ 11.30", substring = true).assertExists()
    }

    @Test
    fun 저장하지_못했으면_알려주고_폴더를_다시_고를_수_있다() {
        show(on.copy(lastRun = CsvScheduleRun(at = 0L, success = false)))
        composeRule.onNodeWithText("저장하지 못했어요", substring = true).assertExists()
        composeRule.onNodeWithText("폴더 바꾸기").performScrollTo().performClick()
        assertTrue(folderRequests == 1)
    }
}
