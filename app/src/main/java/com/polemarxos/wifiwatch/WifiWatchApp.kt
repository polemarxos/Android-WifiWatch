package com.polemarxos.wifiwatch

import android.app.Application
import com.polemarxos.wifiwatch.data.DebugLog
import com.polemarxos.wifiwatch.data.Prefs
import com.polemarxos.wifiwatch.data.Store
import com.polemarxos.wifiwatch.work.Watch

class WifiWatchApp : Application() {
    override fun onCreate() {
        super.onCreate()
        DebugLog.init(this)
        Prefs.init(this)
        Store.init(this)
        Thread { runCatching { assets.open("oui.gz").use { com.polemarxos.wifiwatch.core.Oui.load(it) } } }.start()
        Notifier.channels(this)
        // Re-checked at every start: if notifications are off (or Android blocks them), no background work stays scheduled.
        Watch.apply(this)
    }
}
