package com.budget.householdbook.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.budget.householdbook.ui.theme.IosSystemGray

@Composable
fun PrivacyPolicyDialog(onDismiss: () -> Unit) {
    val body = MaterialTheme.typography.bodyMedium
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("개인정보처리방침") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(PrivacyPolicy.INTRO, style = body, fontSize = 13.sp, lineHeight = 19.sp)
                PrivacyPolicy.SECTIONS.forEach { section ->
                    Text(section.title, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    section.lines.forEach { Text("• $it", style = body, fontSize = 13.sp, lineHeight = 19.sp) }
                }
                Text("시행일: ${PrivacyPolicy.EFFECTIVE_DATE}", fontSize = 12.sp, color = IosSystemGray)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("닫기", maxLines = 1, softWrap = false) }
        }
    )
}
