package com.budget.householdbook.ui.settings

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PrivacyPolicyTest {

    @Test
    fun `앱과 웹의 개인정보처리방침 내용이 같다`() {
        val web = File("../docs/privacy-policy.html").readText()
            .replace("&gt;", ">").replace("&lt;", "<").replace("&#x27;", "'").replace("&amp;", "&")

        val texts = listOf(PrivacyPolicy.INTRO, PrivacyPolicy.EFFECTIVE_DATE) +
            PrivacyPolicy.SECTIONS.flatMap { listOf("<h2>${it.title}</h2>") + it.lines.map { line -> "<li>$line</li>" } }
        texts.forEach { assertTrue("웹 문서에 없음: $it", web.contains(it)) }
        assertTrue(web.split("<li>").size - 1 == PrivacyPolicy.SECTIONS.sumOf { it.lines.size })
    }
}
