package com.polemarxos.wifiwatch.work

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.polemarxos.wifiwatch.Notifier
import com.polemarxos.wifiwatch.core.Background
import com.polemarxos.wifiwatch.data.DebugLog
import com.polemarxos.wifiwatch.data.Prefs
import com.polemarxos.wifiwatch.data.Store
import com.polemarxos.wifiwatch.net.Lan
import com.polemarxos.wifiwatch.net.Scans
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Background watching. It exists only while new-device notifications are on, Android allows notifications,
 * and at least one network is watched. In every other case the work is cancelled, so nothing runs.
 */
object Watch {
    private const val WORK = "watch"

    fun isOn(context: Context): Boolean =
        Background.shouldSchedule(Prefs.current().notify && Notifier.allowed(context), Store.watchedCount())

    /** Call after any change to the notification switch, the interval or a network's "watch" switch, and at app start. */
    fun apply(context: Context) {
        val wm = runCatching { WorkManager.getInstance(context) }.getOrNull() ?: return
        if (isOn(context)) {
            val s = Prefs.current()
            val req = PeriodicWorkRequestBuilder<WatchWorker>(s.intervalMin.toLong(), TimeUnit.MINUTES)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.UNMETERED)
                        .setRequiresBatteryNotLow(true)
                        .build()
                )
                .build()
            wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, req)
            DebugLog.log("background watch on, every ${s.intervalMin} min")
        } else {
            wm.cancelUniqueWork(WORK)
            DebugLog.log("background watch off (no background work)")
        }
    }

    fun cancel(context: Context) {
        runCatching { WorkManager.getInstance(context).cancelUniqueWork(WORK) }
    }
}

class WatchWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        Prefs.init(ctx)
        Store.init(ctx)
        DebugLog.init(ctx)
        runCatching { ctx.assets.open("oui.gz").use { com.polemarxos.wifiwatch.core.Oui.load(it) } }
        val s = Prefs.current()
        val link = Lan.current(ctx)
        val profile = if (link != null) Scans.currentProfile(ctx) else null
        val cal = Calendar.getInstance()
        val decision = Background.decide(
            notificationsOn = s.notify && Notifier.allowed(ctx) && Store.watchedCount() > 0,
            onWifi = link != null,
            networkWatched = profile?.watched == true,
            minuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE),
            quietFrom = if (s.quiet) s.quietFrom else null,
            quietTo = if (s.quiet) s.quietTo else null,
        )
        when (decision) {
            Background.Decision.STOP_FOR_GOOD -> {
                Watch.cancel(ctx)
                DebugLog.log("background run: notifications off → stopped for good")
                return Result.success()
            }
            Background.Decision.SKIP -> return Result.success()
            Background.Decision.SCAN -> {}
        }
        val before = battery(ctx)
        return try {
            val out = Scans.scan(ctx, light = true) ?: return Result.success()
            val after = battery(ctx)
            val used = if (before != null && after != null && !before.charging && !after.charging) {
                (before.chargeMicroAh - after.chargeMicroAh).takeIf { it in 1..50_000 }
            } else null
            Prefs.recordScan(day(), out.ms, used, before?.capacityMicroAh, System.currentTimeMillis())
            if (out.toNotify.isNotEmpty()) Notifier.newDevices(ctx, out.network, out.toNotify)
            Result.success()
        } catch (e: Exception) {
            DebugLog.error("background scan", e)
            Result.success()
        }
    }

    private data class Battery(val chargeMicroAh: Long, val capacityMicroAh: Long?, val charging: Boolean)

    private fun battery(ctx: Context): Battery? = runCatching {
        val bm = ctx.getSystemService(BatteryManager::class.java)
        val charge = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        if (charge <= 0 || charge == Long.MIN_VALUE) return null
        val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val status = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        Battery(charge, if (pct in 5..100) charge * 100 / pct else null, status != 0)
    }.getOrNull()

    private fun day() = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
}
