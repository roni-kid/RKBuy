package com.rkbuy

import android.app.Application
import com.rkbuy.log.AppLog
import com.rkbuy.notify.NotificationHelper

class RKBuyApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
        NotificationHelper.registerChannels(this)
        AppLog.log("App process started (RK Buy Phase 5+7 Stage 1, version ${BuildConfigInfo.versionName(this)})")
    }
}

internal object BuildConfigInfo {
    fun versionName(app: Application): String = try {
        app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: "?"
    } catch (e: Exception) {
        "?"
    }
}
