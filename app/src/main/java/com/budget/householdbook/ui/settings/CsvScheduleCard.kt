package com.budget.householdbook.ui.settings

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.budget.householdbook.core.designsystem.IosHairlineDivider
import com.budget.householdbook.core.designsystem.IosInsetGroupedCard
import com.budget.householdbook.core.designsystem.IosPillChip
import com.budget.householdbook.core.designsystem.IosSectionHeader
import com.budget.householdbook.core.designsystem.IosSegmentedControl
import com.budget.householdbook.core.designsystem.IosTintedButton
import com.budget.householdbook.data.local.entity.LedgerSpaceEntity
import com.budget.householdbook.domain.model.CsvSchedule
import com.budget.householdbook.domain.model.CsvScheduleFrequency
import com.budget.householdbook.domain.model.CsvScheduleRange
import com.budget.householdbook.ui.theme.ExpenseCoral
import com.budget.householdbook.ui.theme.IosSystemGray
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private val scheduleTimeFormatter = DateTimeFormatter.ofPattern("M월 d일(E) HH:mm", Locale.KOREA)
private val rangeDateFormatter = DateTimeFormatter.ofPattern("M.d", Locale.KOREA)

/** 이 값이면 달마다 마지막 날에 저장 */
private const val LAST_DAY = 31

/** 설정 > CSV 예약 저장: 폴더 선택 창(ACTION_OPEN_DOCUMENT_TREE)에서 고른 폴더에 정해진 날마다 저장 */
@Composable
fun CsvScheduleCard(
    schedule: CsvSchedule,
    spaces: List<LedgerSpaceEntity>,
    onUpdate: (CsvSchedule) -> Unit,
    onFolderChosen: (folderUri: String) -> Unit,
    onNoFolderPicker: () -> Unit
) {
    val folderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        // 폴더를 고르지 않고 닫으면 uri가 null: 예약은 그대로 둠
        if (uri != null) onFolderChosen(uri.toString())
    }
    CsvScheduleContent(
        schedule = schedule,
        spaces = spaces,
        onUpdate = onUpdate,
        onPickFolder = {
            try {
                folderLauncher.launch(null)
            } catch (_: ActivityNotFoundException) {
                onNoFolderPicker()
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CsvScheduleContent(
    schedule: CsvSchedule,
    spaces: List<LedgerSpaceEntity>,
    onUpdate: (CsvSchedule) -> Unit,
    onPickFolder: () -> Unit,
    now: ZonedDateTime = ZonedDateTime.now()
) {
    var showTimePicker by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        IosSectionHeader(title = "내역 예약 저장 (CSV)")
        IosInsetGroupedCard(contentPadding = PaddingValues(16.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = "정해진 날마다 자동으로 저장", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = if (schedule.folderUri == null) {
                            "켜면 저장할 폴더를 먼저 고릅니다."
                        } else {
                            "앱을 열지 않아도 고른 폴더에 CSV 파일을 저장합니다."
                        },
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = IosSystemGray
                    )
                }
                Switch(
                    checked = schedule.enabled,
                    onCheckedChange = { on ->
                        if (on && schedule.folderUri == null) onPickFolder() else onUpdate(schedule.copy(enabled = on))
                    },
                    modifier = Modifier.semantics { contentDescription = "CSV 예약 저장" }
                )
            }

            if (schedule.enabled) {
                Spacer(modifier = Modifier.height(12.dp))
                IosSegmentedControl(
                    items = CsvScheduleFrequency.entries,
                    selectedItem = schedule.frequency,
                    onItemSelected = { onUpdate(schedule.copy(frequency = it)) },
                    labelProvider = { it.label },
                    modifier = Modifier.fillMaxWidth()
                )
                when (schedule.frequency) {
                    CsvScheduleFrequency.DAILY -> Unit
                    CsvScheduleFrequency.WEEKLY -> {
                        ScheduleLabel("저장할 요일")
                        DayGrid(
                            items = DayOfWeek.entries,
                            selected = schedule.dayOfWeek,
                            label = { it.getDisplayName(TextStyle.SHORT, Locale.KOREA) },
                            description = { it.getDisplayName(TextStyle.FULL, Locale.KOREA) },
                            onSelect = { onUpdate(schedule.copy(dayOfWeek = it)) }
                        )
                    }
                    CsvScheduleFrequency.MONTHLY -> {
                        ScheduleLabel("저장할 날")
                        DayGrid(
                            items = (1..LAST_DAY).toList(),
                            selected = schedule.dayOfMonth,
                            label = { if (it == LAST_DAY) "말일" else it.toString() },
                            description = { if (it == LAST_DAY) "매월 말일" else "매월 ${it}일" },
                            onSelect = { onUpdate(schedule.copy(dayOfMonth = it)) }
                        )
                        if (schedule.dayOfMonth in 29 until LAST_DAY) {
                            ScheduleNote("${schedule.dayOfMonth}일이 없는 달은 그 달의 마지막 날에 저장합니다.")
                        }
                    }
                }

                SettingRow(
                    title = "저장할 시각",
                    value = "%02d:%02d".format(schedule.minuteOfDay / 60, schedule.minuteOfDay % 60),
                    action = "시각 바꾸기",
                    onClick = { showTimePicker = true }
                )
                IosHairlineDivider()

                ScheduleLabel("파일에 담을 기간")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CsvScheduleRange.entries.forEach { range ->
                        IosPillChip(
                            label = range.label(schedule.frequency),
                            selected = schedule.range == range,
                            onClick = { onUpdate(schedule.copy(range = range)) }
                        )
                    }
                }

                if (spaces.size > 1) {
                    ScheduleLabel("장부")
                    IosSegmentedControl(
                        items = spaces.map { it.id } + null,
                        selectedItem = schedule.spaceId,
                        onItemSelected = { onUpdate(schedule.copy(spaceId = it)) },
                        labelProvider = { id -> if (id == null) "전체" else spaces.firstOrNull { it.id == id }?.name ?: id },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                SettingRow(
                    title = "저장할 폴더",
                    value = schedule.folderName,
                    action = "폴더 바꾸기",
                    onClick = onPickFolder
                )
                IosHairlineDivider()

                Spacer(modifier = Modifier.height(10.dp))
                val next = schedule.nextOccurrenceAfter(now)
                Text(
                    text = "다음 저장: ${next.format(scheduleTimeFormatter)}",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
                val startDays = spaces.filter { schedule.spaceId == null || it.id == schedule.spaceId }
                    .map { it.billingStartDay }.distinct()
                ScheduleNote(
                    buildString {
                        append("담을 내역: ")
                        append(startDays.map { schedule.datesFor(next.toLocalDate(), it) }.distinct().joinToString(", ") { rangeText(it) })
                        append("\n휴대폰이 절전 중이면 조금 늦게 저장될 수 있습니다.")
                    }
                )
                LastRunText(schedule, now)
            }
        }
    }

    if (showTimePicker) {
        ScheduleTimeDialog(
            minuteOfDay = schedule.minuteOfDay,
            onDismiss = { showTimePicker = false },
            onConfirm = {
                showTimePicker = false
                onUpdate(schedule.copy(minuteOfDay = it))
            }
        )
    }
}

private fun rangeText(dates: Pair<LocalDate, LocalDate>): String {
    val (first, last) = dates
    return if (first == last) first.format(rangeDateFormatter)
    else "${first.format(rangeDateFormatter)} ~ ${last.format(rangeDateFormatter)}"
}

@Composable
private fun LastRunText(schedule: CsvSchedule, now: ZonedDateTime) {
    val run = schedule.lastRun ?: return
    val at = Instant.ofEpochMilli(run.at).atZone(now.zone).format(scheduleTimeFormatter)
    Spacer(modifier = Modifier.height(6.dp))
    if (run.success) {
        ScheduleNote("마지막 저장: $at · ${run.rowCount}건\n${run.fileName}")
    } else {
        Text(
            text = "$at 에 저장하지 못했어요. 폴더를 다시 고르면 밀린 파일을 바로 저장합니다.",
            fontSize = 12.sp,
            lineHeight = 17.sp,
            color = ExpenseCoral
        )
    }
}

@Composable
private fun ScheduleLabel(text: String) {
    Text(
        text = text,
        fontSize = 13.sp,
        color = IosSystemGray,
        modifier = Modifier.padding(top = 12.dp, bottom = 6.dp)
    )
}

@Composable
private fun ScheduleNote(text: String) {
    Text(
        text = text,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        color = IosSystemGray,
        modifier = Modifier.padding(top = 4.dp)
    )
}

@Composable
private fun SettingRow(title: String, value: String, action: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, fontSize = 13.sp, color = IosSystemGray)
            Text(
                text = value,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IosTintedButton(text = action, onClick = onClick)
    }
}

/** 달력처럼 한 줄에 7개씩 놓은 날짜·요일 */
@Composable
private fun <T> DayGrid(
    items: List<T>,
    selected: T,
    label: (T) -> String,
    description: (T) -> String,
    onSelect: (T) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items.chunked(7).forEach { week ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                week.forEach { item ->
                    val isSelected = item == selected
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent)
                            .selectable(selected = isSelected, role = Role.RadioButton) { onSelect(item) }
                            .semantics { contentDescription = description(item) }
                    ) {
                        Text(
                            text = label(item),
                            fontSize = 14.sp,
                            maxLines = 1,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                            color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                repeat(7 - week.size) { Spacer(modifier = Modifier.weight(1f)) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScheduleTimeDialog(minuteOfDay: Int, onDismiss: () -> Unit, onConfirm: (Int) -> Unit) {
    val state = rememberTimePickerState(initialHour = minuteOfDay / 60, initialMinute = minuteOfDay % 60, is24Hour = true)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("저장할 시각") },
        text = { TimePicker(state = state) },
        confirmButton = { TextButton(onClick = { onConfirm(state.hour * 60 + state.minute) }) { Text("저장") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } }
    )
}
