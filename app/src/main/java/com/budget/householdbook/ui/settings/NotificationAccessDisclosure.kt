package com.budget.householdbook.ui.settings

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.budget.householdbook.data.ingestion.notification.FinancialNotificationListenerService

/**
 * 알림 읽기 권한 설정 열기
 * - 아직 꺼져 있으면 무엇을 읽는지 먼저 알리고, 동의한 경우에만 Android 설정을 엶
 *   (Google Play 사용자 데이터 정책: 권한 요청 바로 앞에서 알리고 동의받기)
 * - 이미 켜져 있으면 끄거나 확인할 수 있게 바로 엶
 */
@Composable
fun rememberOpenNotificationAccess(): () -> Unit {
    val context = LocalContext.current
    var showDisclosure by rememberSaveable { mutableStateOf(false) }
    val openSettings = {
        runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        Unit
    }

    if (showDisclosure) {
        NotificationAccessDisclosureDialog(
            onAgree = {
                showDisclosure = false
                openSettings()
            },
            onDecline = { showDisclosure = false }
        )
    }
    return {
        if (FinancialNotificationListenerService.isNotificationAccessGranted(context)) openSettings() else showDisclosure = true
    }
}

/** 바깥을 누르거나 뒤로 가면 동의하지 않은 것으로 처리 */
@Composable
fun NotificationAccessDisclosureDialog(onAgree: () -> Unit, onDecline: () -> Unit) {
    val body = MaterialTheme.typography.bodyMedium
    AlertDialog(
        onDismissRequest = onDecline,
        title = { Text("결제 알림을 읽어도 될까요?") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "HouseholdBook은 결제 내역을 자동으로 기록하기 위해 은행·카드·간편결제 앱 알림의 제목과 내용을 수집합니다. " +
                        "앱을 닫아 두었거나 사용하지 않을 때도 수집합니다.",
                    style = body,
                    fontSize = 14.sp,
                    lineHeight = 21.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "• 읽은 알림은 이 휴대폰의 '대기내역'에 저장돼요. 금액, 가게 이름, 입출금 내용이 들어 있어요.\n" +
                        "• 권한은 모든 앱의 알림에 적용되지만, 금융 앱이 아닌 알림은 저장하지 않고 넘겨요.\n" +
                        "• '함께 쓰기'를 켜고 공통 생활비에 저장한 내역만 서버를 거쳐 초대한 멤버와 공유돼요.\n" +
                        "• 광고에 쓰거나 다른 회사에 팔지 않아요.",
                    style = body,
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
                Text(
                    text = "동의하지 않아도 직접 입력해서 쓸 수 있고, 켠 뒤에도 휴대폰 설정에서 언제든 끌 수 있어요.",
                    style = body,
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
            }
        },
        confirmButton = {
            Button(onClick = onAgree) { Text("동의하고 켜기", maxLines = 1, softWrap = false) }
        },
        dismissButton = {
            TextButton(onClick = onDecline) { Text("동의하지 않음", maxLines = 1, softWrap = false) }
        }
    )
}
