package com.budget.householdbook.ui.settings

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.budget.householdbook.core.designsystem.IosFilledButton
import com.budget.householdbook.core.designsystem.IosInsetGroupedCard
import com.budget.householdbook.core.designsystem.IosSectionHeader
import com.budget.householdbook.core.designsystem.IosTintedButton
import com.budget.householdbook.domain.model.BackupInfo
import com.budget.householdbook.ui.BackupState
import com.budget.householdbook.ui.theme.ExpenseCoral
import com.budget.householdbook.ui.theme.IosSystemGray
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val FILE_NAME_TIME = DateTimeFormatter.ofPattern("yyyyMMdd_HHmm")
private val DISPLAY_TIME = DateTimeFormatter.ofPattern("yyyy년 M월 d일 HH:mm")

internal fun backupFileName(now: LocalDateTime = LocalDateTime.now()): String = "가계부_백업_${now.format(FILE_NAME_TIME)}.zip"

/** 설정 > 백업과 복원: 저장 창·열기 창에서 고른 파일만 읽고 씀 */
@Composable
fun BackupCard(
    state: BackupState,
    onCreate: (uri: String) -> Unit,
    onOpen: (uri: String) -> Unit,
    onNoFilePicker: () -> Unit
) {
    val createLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        uri?.let { onCreate(it.toString()) }
    }
    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { onOpen(it.toString()) }
    }
    BackupCardContent(
        state = state,
        onCreateClick = { launchPicker(onNoFilePicker) { createLauncher.launch(backupFileName()) } },
        // 메신저나 클라우드를 거치면 zip으로 인식되지 않는 경우가 있어 모든 파일에서 고름 (내용은 앱이 검사)
        onOpenClick = { launchPicker(onNoFilePicker) { openLauncher.launch(arrayOf("*/*")) } }
    )
}

private inline fun launchPicker(onNoFilePicker: () -> Unit, launch: () -> Unit) {
    try {
        launch()
    } catch (_: ActivityNotFoundException) {
        onNoFilePicker()
    }
}

@Composable
internal fun BackupCardContent(state: BackupState, onCreateClick: () -> Unit, onOpenClick: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        IosSectionHeader(title = "백업과 복원")
        IosInsetGroupedCard(contentPadding = PaddingValues(16.dp)) {
            Text(
                text = "용돈, 내 비상금, 집밥 기록, 분류, 설정을 파일 하나로 저장합니다. 앱을 다시 설치하거나 휴대폰을 바꾼 뒤 불러오면 이어서 쓸 수 있어요.",
                style = MaterialTheme.typography.bodyMedium,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = IosSystemGray
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "파일에 금액과 가게 이름이 그대로 들어 있으니 안전한 곳에 보관하세요.",
                style = MaterialTheme.typography.bodyMedium,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = IosSystemGray
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IosFilledButton(
                    text = if (state == BackupState.Saving) "저장하는 중" else "백업 저장",
                    onClick = { if (!state.isBusy) onCreateClick() },
                    modifier = Modifier.weight(1f)
                )
                IosTintedButton(
                    text = if (state == BackupState.Checking) "확인하는 중" else "백업 불러오기",
                    onClick = { if (!state.isBusy) onOpenClick() },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

/** 지금 기록이 모두 바뀌므로, 무엇이 들어 있고 무엇이 사라지는지 보여주고 확인받음 */
@Composable
fun RestoreBackupDialog(state: BackupState, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val info = when (state) {
        is BackupState.ReadyToRestore -> state.info
        is BackupState.Restoring -> state.info
        else -> return
    }
    val inProgress = state is BackupState.Restoring
    val body = MaterialTheme.typography.bodyMedium

    AlertDialog(
        onDismissRequest = { if (!inProgress) onDismiss() },
        title = { Text("이 백업으로 바꿀까요?") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(text = backupSummary(info), style = body, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    text = "지금 이 휴대폰에 있는 기록과 설정은 지워지고 백업 내용으로 바뀌어요. 되돌릴 수 없어요.",
                    style = body,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = ExpenseCoral
                )
                Text(
                    text = buildString {
                        if (info.isShared) {
                            append("• 공통 생활비는 함께 쓰던 장부라서, 로그인하면 서버에서 다시 받아요. 그 전에는 비어 보여요.\n")
                        }
                        append("• 구글 로그인은 다시 해야 해요.\n")
                        append("• 앱을 새로 설치했다면 결제 알림 읽기와 CSV 예약 저장도 다시 켜 주세요.")
                    },
                    style = body,
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
                Text(text = "복원이 끝나면 앱이 다시 열려요.", style = body, fontSize = 12.sp, color = IosSystemGray)
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !inProgress,
                colors = ButtonDefaults.buttonColors(containerColor = ExpenseCoral)
            ) {
                if (inProgress) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                } else {
                    Text("복원하기", maxLines = 1, softWrap = false)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !inProgress) { Text("취소", maxLines = 1, softWrap = false) }
        }
    )
}

internal fun backupSummary(info: BackupInfo, zone: ZoneId = ZoneId.systemDefault()): String {
    val createdAt = Instant.ofEpochMilli(info.createdAt).atZone(zone).format(DISPLAY_TIME)
    val counts = buildList {
        add("용돈 ${info.personalCount}건")
        // 함께 쓰던 장부는 파일이 아니라 서버에서 다시 받으므로 건수를 적지 않음
        if (!info.isShared) add("공통 생활비 ${info.sharedCount}건")
        add("내 비상금 ${info.pocketCount}건")
        add("집밥 ${info.mealCount}건")
    }
    return "$createdAt 백업\n" + counts.joinToString(" · ")
}
