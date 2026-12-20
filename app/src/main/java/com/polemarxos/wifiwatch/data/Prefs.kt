package com.polemarxos.wifiwatch.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class Settings(
    /** New-device notifications. Off = no background work at all. */
    val notify: Boolean = false,
    val intervalMin: Int = 30,
    val quiet: Boolean = false,
    val quietFrom: Int = 23 * 60,
    val quietTo: Int = 7 * 60,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val autoUpdate: Boolean = true,
)

/** Background-scan cost, measured on the phone. */
data class Usage(
    val day: String = "",
    val scansToday: Int = 0,
    val msToday: Long = 0,
    val scansTotal: Int = 0,
    val msTotal: Long = 0,
    val measuredScans: Int = 0,
    val microAhTotal: Long = 0,
    val capacityMicroAh: Long = 0,
    val lastScan: Long = 0,
) {
    val avgMs: Long get() = if (scansTotal == 0) 0 else msTotal / scansTotal
    val microAhPerScan: Long? get() = if (measuredScans < 3) null else microAhTotal / measuredScans
}

object Prefs {
    private var sp: SharedPreferences? = null
    private val state = MutableStateFlow(Settings())
    private val usageState = MutableStateFlow(Usage())
    val settings: StateFlow<Settings> = state
    val usage: StateFlow<Usage> = usageState

    @Synchronized
    fun init(context: Context) {
        if (sp != null) return
        val p = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        sp = p
        state.value = Settings(
            notify = p.getBoolean("notify", false),
            intervalMin = p.getInt("interval", 30),
            quiet = p.getBoolean("quiet", false),
            quietFrom = p.getInt("quietFrom", 23 * 60),
            quietTo = p.getInt("quietTo", 7 * 60),
            theme = runCatching { ThemeMode.valueOf(p.getString("theme", "SYSTEM")!!) }.getOrDefault(ThemeMode.SYSTEM),
            dynamicColor = p.getBoolean("dynamic", false),
            autoUpdate = p.getBoolean("autoUpdate", true),
        )
        usageState.value = Usage(
            day = p.getString("u_day", "") ?: "",
            scansToday = p.getInt("u_scansToday", 0), msToday = p.getLong("u_msToday", 0),
            scansTotal = p.getInt("u_scans", 0), msTotal = p.getLong("u_ms", 0),
            measuredScans = p.getInt("u_measured", 0), microAhTotal = p.getLong("u_uah", 0),
            capacityMicroAh = p.getLong("u_cap", 0), lastScan = p.getLong("u_last", 0),
        )
    }

    fun current(): Settings = state.value

    fun update(change: (Settings) -> Settings) {
        val s = change(state.value)
        state.value = s
        sp?.edit()
            ?.putBoolean("notify", s.notify)?.putInt("interval", s.intervalMin)
            ?.putBoolean("quiet", s.quiet)?.putInt("quietFrom", s.quietFrom)?.putInt("quietTo", s.quietTo)
            ?.putString("theme", s.theme.name)?.putBoolean("dynamic", s.dynamicColor)
            ?.putBoolean("autoUpdate", s.autoUpdate)
            ?.apply()
    }

    @Synchronized
    fun recordScan(day: String, ms: Long, microAh: Long?, capacityMicroAh: Long?, now: Long) {
        val u = usageState.value
        val sameDay = u.day == day
        val n = u.copy(
            day = day,
            scansToday = (if (sameDay) u.scansToday else 0) + 1,
            msToday = (if (sameDay) u.msToday else 0) + ms,
            scansTotal = u.scansTotal + 1,
            msTotal = u.msTotal + ms,
            measuredScans = u.measuredScans + if (microAh != null) 1 else 0,
            microAhTotal = u.microAhTotal + (microAh ?: 0),
            capacityMicroAh = capacityMicroAh ?: u.capacityMicroAh,
            lastScan = now,
        )
        usageState.value = n
        sp?.edit()
            ?.putString("u_day", n.day)?.putInt("u_scansToday", n.scansToday)?.putLong("u_msToday", n.msToday)
            ?.putInt("u_scans", n.scansTotal)?.putLong("u_ms", n.msTotal)
            ?.putInt("u_measured", n.measuredScans)?.putLong("u_uah", n.microAhTotal)
            ?.putLong("u_cap", n.capacityMicroAh)?.putLong("u_last", n.lastScan)
            ?.apply()
    }

    fun lastUpdateCheck(): Long = sp?.getLong("lastUpdateCheck", 0) ?: 0
    fun setLastUpdateCheck(t: Long) { sp?.edit()?.putLong("lastUpdateCheck", t)?.apply() }

    fun setForTest(s: Settings, u: Usage = Usage()) {
        state.value = s
        usageState.value = u
    }
}
