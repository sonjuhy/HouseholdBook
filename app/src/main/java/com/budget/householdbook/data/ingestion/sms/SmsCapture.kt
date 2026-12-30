package com.budget.householdbook.data.ingestion.sms

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager

/** 문자 자동 수집을 쓸 수 있는 빌드인지 (문자 권한은 src/debug/AndroidManifest.xml에만 있음) */
object SmsCapture {
    fun isAvailable(context: Context): Boolean = runCatching {
        context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
            .requestedPermissions.orEmpty().contains(Manifest.permission.RECEIVE_SMS)
    }.getOrDefault(false)
}
