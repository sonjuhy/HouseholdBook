package com.budget.householdbook.data.local

import android.content.Context
import androidx.work.WorkManager
import java.security.KeyStore

/**
 * 예전 버전의 은행 빠른조회 기능이 휴대폰에 남긴 것을 지움 (기능은 2026-12에 삭제)
 * - 계좌번호·생년월일·조회 비밀번호(암호화 저장)와 그 암호화 키, 자동 조회 예약
 * - 이미 지웠거나 쓴 적이 없으면 아무 일도 하지 않음
 */
class RemovedBankInquiryCleaner(private val context: Context) {

    fun clean() {
        runCatching { WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME) }
        runCatching { context.deleteSharedPreferences(CREDENTIAL_PREFS) }
        runCatching {
            KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
                .takeIf { it.containsAlias(KEY_ALIAS) }
                ?.deleteEntry(KEY_ALIAS)
        }
    }

    companion object {
        const val WORK_NAME = "household_kb_quick_inquiry"
        const val CREDENTIAL_PREFS = "kb_quick_secure_store"
        const val KEY_ALIAS = "HouseholdBook_KB_Quick_AES_Key"
    }
}
