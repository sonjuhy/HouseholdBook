package com.budget.householdbook.domain.model

/**
 * 백업 파일에 담긴 내용 요약 (복원하기 전에 보여줌)
 * @property isShared 백업할 때 공통 생활비를 함께 쓰고 있었는지. 이런 내역은 복원하지 않고 로그인한 뒤 서버에서 다시 받음
 */
data class BackupInfo(
    val createdAt: Long,
    val appVersion: String,
    val dbVersion: Int,
    val isShared: Boolean,
    val personalCount: Int,
    val sharedCount: Int,
    val pocketCount: Int,
    val mealCount: Int
)

/** 사용자에게 그대로 보여줄 수 있는 백업·복원 오류 */
class BackupException(message: String, cause: Throwable? = null) : Exception(message, cause)
