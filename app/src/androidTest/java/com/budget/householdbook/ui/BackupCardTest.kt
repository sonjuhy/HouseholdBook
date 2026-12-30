package com.budget.householdbook.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.budget.householdbook.domain.model.BackupInfo
import com.budget.householdbook.ui.settings.BackupCardContent
import com.budget.householdbook.ui.settings.RestoreBackupDialog
import com.budget.householdbook.ui.theme.HouseholdBookTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackupCardTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val info = BackupInfo(0L, "0.0.1", 4, isShared = true, personalCount = 12, sharedCount = 3, pocketCount = 5, mealCount = 6)

    @Test
    fun 작업_중에는_다시_눌러도_시작하지_않는다() {
        var clicks = 0
        var state by mutableStateOf<BackupState>(BackupState.Idle)
        composeRule.setContent {
            HouseholdBookTheme { BackupCardContent(state, onCreateClick = { clicks++ }, onOpenClick = { clicks++ }) }
        }
        composeRule.onNodeWithText("백업 저장").performClick()
        composeRule.onNodeWithText("백업 불러오기").performClick()
        assertEquals(2, clicks)
        state = BackupState.Saving
        composeRule.onNodeWithText("저장하는 중").performClick()
        composeRule.onNodeWithText("백업 불러오기").performClick()
        assertEquals(2, clicks)
    }

    @Test
    fun 복원_창은_지워지는_것을_알리고_눌러야만_시작한다() {
        var confirmed = 0
        var state by mutableStateOf<BackupState>(BackupState.ReadyToRestore("uri", info))
        composeRule.setContent {
            HouseholdBookTheme { RestoreBackupDialog(state, onConfirm = { confirmed++ }, onDismiss = {}) }
        }
        composeRule.onNodeWithText("지금 이 휴대폰에 있는 기록과 설정은 지워지고", substring = true).assertExists()
        composeRule.onNodeWithText("로그인하면 서버에서 다시 받아요", substring = true).assertExists()
        composeRule.onNodeWithText("용돈 12건 · 내 비상금 5건 · 집밥 6건", substring = true).assertExists()
        assertEquals(0, confirmed)
        composeRule.onNodeWithText("복원하기").performClick()
        assertEquals(1, confirmed)
        state = BackupState.Restoring(info)
        composeRule.onNodeWithText("취소").assertIsNotEnabled()
    }
}
