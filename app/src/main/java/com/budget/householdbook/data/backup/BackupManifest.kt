package com.budget.householdbook.data.backup

import com.budget.householdbook.domain.model.BackupInfo
import org.json.JSONObject
import java.io.File

/** 백업 파일(zip) 안의 파일 이름과 설명서(manifest.json) 형식 */
internal object BackupManifest {
    const val FORMAT = 1
    const val MANIFEST = "manifest.json"
    const val DATABASE = "household.db"
    const val SETTINGS = "settings.preferences_pb"
    val ENTRIES = setOf(MANIFEST, DATABASE, SETTINGS)

    private const val APP = "HouseholdBook"

    fun write(info: BackupInfo): String = JSONObject()
        .put("app", APP)
        .put("format", FORMAT)
        .put("createdAt", info.createdAt)
        .put("appVersion", info.appVersion)
        .put("dbVersion", info.dbVersion)
        .put("isShared", info.isShared)
        .put("personalCount", info.personalCount)
        .put("sharedCount", info.sharedCount)
        .put("pocketCount", info.pocketCount)
        .put("mealCount", info.mealCount)
        .toString()

    /** @return 형식 번호와 내용. 이 앱의 백업이 아니면 null */
    fun read(file: File): Pair<Int, BackupInfo>? = runCatching {
        val json = JSONObject(file.readText())
        require(json.getString("app") == APP)
        json.getInt("format") to BackupInfo(
            createdAt = json.getLong("createdAt"),
            appVersion = json.optString("appVersion"),
            dbVersion = json.getInt("dbVersion"),
            isShared = json.getBoolean("isShared"),
            personalCount = json.getInt("personalCount"),
            sharedCount = json.getInt("sharedCount"),
            pocketCount = json.getInt("pocketCount"),
            mealCount = json.getInt("mealCount")
        )
    }.getOrNull()
}
