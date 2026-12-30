package com.budget.householdbook.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.budget.householdbook.ui.settings.NotificationAccessDisclosureDialog
import com.budget.householdbook.ui.settings.PrivacyPolicy
import com.budget.householdbook.ui.settings.PrivacyPolicyDialog
import com.budget.householdbook.ui.theme.HouseholdBookTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 알림 읽기 동의 창과 개인정보처리방침 */
@RunWith(AndroidJUnit4::class)
class PrivacyDialogsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var agreed = 0
    private var declined = 0

    private fun setDisclosure() = composeRule.setContent {
        HouseholdBookTheme {
            NotificationAccessDisclosureDialog(onAgree = { agreed++ }, onDecline = { declined++ })
        }
    }

    @Test
    fun 동의_버튼을_눌러야만_동의로_처리한다() {
        setDisclosure()
        composeRule.onNodeWithText("사용하지 않을 때도 수집합니다", substring = true).assertExists()
        composeRule.onNodeWithText("동의하고 켜기").performClick()
        assertEquals(1 to 0, agreed to declined)
    }

    @Test
    fun 뒤로_가기와_동의하지_않음은_동의가_아니다() {
        setDisclosure()
        composeRule.onNodeWithText("동의하지 않음").performClick()
        Espresso.pressBack()
        composeRule.waitForIdle()
        assertEquals(0 to 2, agreed to declined)
    }

    @Test
    fun 개인정보처리방침을_끝까지_읽을_수_있다() {
        composeRule.setContent { HouseholdBookTheme { PrivacyPolicyDialog(onDismiss = {}) } }
        composeRule.onNodeWithText(PrivacyPolicy.SECTIONS.first().title).assertExists()
        composeRule.onNodeWithText("시행일: ${PrivacyPolicy.EFFECTIVE_DATE}").performScrollTo().assertExists()
    }
}
