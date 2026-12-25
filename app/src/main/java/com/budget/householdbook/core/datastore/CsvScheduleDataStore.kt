package com.budget.householdbook.core.datastore

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.budget.householdbook.domain.model.CsvSchedule
import com.budget.householdbook.domain.model.CsvScheduleFrequency
import com.budget.householdbook.domain.model.CsvScheduleRange
import com.budget.householdbook.domain.model.CsvScheduleRun
import com.budget.householdbook.domain.repository.CsvScheduleRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.DayOfWeek

private val Context.csvScheduleStore by preferencesDataStore(name = "household_csv_schedule")

/** CSV 예약 저장 설정과 마지막 결과 (이 휴대폰에만 저장) */
class CsvScheduleDataStore(private val context: Context) : CsvScheduleRepository {

    private object Keys {
        val ENABLED = booleanPreferencesKey("enabled")
        val FREQUENCY = stringPreferencesKey("frequency")
        val DAY_OF_WEEK = intPreferencesKey("day_of_week")
        val DAY_OF_MONTH = intPreferencesKey("day_of_month")
        val MINUTE_OF_DAY = intPreferencesKey("minute_of_day")
        val SPACE_ID = stringPreferencesKey("space_id")
        val RANGE = stringPreferencesKey("range")
        val FOLDER_URI = stringPreferencesKey("folder_uri")
        val FOLDER_NAME = stringPreferencesKey("folder_name")
        val HANDLED_UNTIL = longPreferencesKey("handled_until")
        val RUN_AT = longPreferencesKey("run_at")
        val RUN_SUCCESS = booleanPreferencesKey("run_success")
        val RUN_FILE = stringPreferencesKey("run_file")
        val RUN_ROWS = intPreferencesKey("run_rows")
    }

    override val scheduleFlow: Flow<CsvSchedule> = context.csvScheduleStore.data.map { it.toSchedule() }

    override suspend fun update(transform: (CsvSchedule) -> CsvSchedule): CsvSchedule =
        context.csvScheduleStore.edit { prefs ->
            val next = transform(prefs.toSchedule())
            prefs.clear()
            prefs[Keys.ENABLED] = next.enabled
            prefs[Keys.FREQUENCY] = next.frequency.name
            prefs[Keys.DAY_OF_WEEK] = next.dayOfWeek.value
            prefs[Keys.DAY_OF_MONTH] = next.dayOfMonth
            prefs[Keys.MINUTE_OF_DAY] = next.minuteOfDay
            next.spaceId?.let { prefs[Keys.SPACE_ID] = it }
            prefs[Keys.RANGE] = next.range.name
            next.folderUri?.let { prefs[Keys.FOLDER_URI] = it }
            prefs[Keys.FOLDER_NAME] = next.folderName
            prefs[Keys.HANDLED_UNTIL] = next.handledUntil
            next.lastRun?.let {
                prefs[Keys.RUN_AT] = it.at
                prefs[Keys.RUN_SUCCESS] = it.success
                prefs[Keys.RUN_FILE] = it.fileName
                prefs[Keys.RUN_ROWS] = it.rowCount
            }
        }.toSchedule()

    private fun Preferences.toSchedule(): CsvSchedule {
        val default = CsvSchedule()
        return CsvSchedule(
            enabled = this[Keys.ENABLED] ?: default.enabled,
            frequency = CsvScheduleFrequency.entries.firstOrNull { it.name == this[Keys.FREQUENCY] } ?: default.frequency,
            dayOfWeek = this[Keys.DAY_OF_WEEK]?.takeIf { it in 1..7 }?.let(DayOfWeek::of) ?: default.dayOfWeek,
            dayOfMonth = (this[Keys.DAY_OF_MONTH] ?: default.dayOfMonth).coerceIn(1, 31),
            minuteOfDay = (this[Keys.MINUTE_OF_DAY] ?: default.minuteOfDay).coerceIn(0, 24 * 60 - 1),
            spaceId = this[Keys.SPACE_ID],
            range = CsvScheduleRange.entries.firstOrNull { it.name == this[Keys.RANGE] } ?: default.range,
            folderUri = this[Keys.FOLDER_URI],
            folderName = this[Keys.FOLDER_NAME].orEmpty(),
            handledUntil = this[Keys.HANDLED_UNTIL] ?: 0L,
            lastRun = this[Keys.RUN_AT]?.let {
                CsvScheduleRun(
                    at = it,
                    success = this[Keys.RUN_SUCCESS] ?: false,
                    fileName = this[Keys.RUN_FILE].orEmpty(),
                    rowCount = this[Keys.RUN_ROWS] ?: 0
                )
            }
        )
    }
}
