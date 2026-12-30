package com.budget.householdbook.data.backup

import android.content.Context
import android.content.Intent
import com.budget.householdbook.domain.repository.AppRestarter

/** 앱을 완전히 닫고 첫 화면부터 다시 엶 (열려 있는 DB와 설정까지 새로 읽도록 프로세스를 끝냄) */
class AndroidAppRestarter(private val context: Context) : AppRestarter {
    override fun restart() {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
        launch?.component?.let { context.startActivity(Intent.makeRestartActivityTask(it).setPackage(context.packageName)) }
        Runtime.getRuntime().exit(0)
    }
}
