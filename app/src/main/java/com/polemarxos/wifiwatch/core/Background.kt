package com.polemarxos.wifiwatch.core

/**
 * The rules for background work, kept free of Android so they can be tested.
 *
 * The background scan exists only while BOTH new-device notifications are on AND at least one network
 * is watched. Otherwise the work is cancelled and nothing runs in the background at all.
 */
object Background {
    fun shouldSchedule(notificationsOn: Boolean, watchedNetworks: Int): Boolean = notificationsOn && watchedNetworks > 0

    /** Checked again inside every run, in case the setting changed and cancelling was missed. */
    enum class Decision { STOP_FOR_GOOD, SKIP, SCAN }

    fun decide(
        notificationsOn: Boolean,
        onWifi: Boolean,
        networkWatched: Boolean,
        minuteOfDay: Int,
        quietFrom: Int?,
        quietTo: Int?,
    ): Decision = when {
        !notificationsOn -> Decision.STOP_FOR_GOOD
        !onWifi || !networkWatched -> Decision.SKIP
        quietFrom != null && quietTo != null && inQuiet(minuteOfDay, quietFrom, quietTo) -> Decision.SKIP
        else -> Decision.SCAN
    }

    fun inQuiet(m: Int, from: Int, to: Int): Boolean = when {
        from == to -> false
        from < to -> m in from until to
        else -> m >= from || m < to // over midnight, e.g. 23:00–07:00
    }

    val INTERVALS = listOf(15, 30, 60, 120)

    /**
     * Rough battery use per day, as a percent of the battery, from what was measured so far.
     * Uses charge-counter readings when the phone gives them, otherwise a time-based estimate
     * (Wi-Fi radio active ≈ 250 mA while scanning).
     */
    fun estimatePercentPerDay(
        intervalMin: Int,
        avgScanMs: Long,
        measuredMicroAhPerScan: Long?,
        batteryCapacityMicroAh: Long?,
    ): Double {
        val scansPerDay = 24.0 * 60 / intervalMin
        val capacity = (batteryCapacityMicroAh ?: 5_000_000L).toDouble()
        val perScan = measuredMicroAhPerScan?.toDouble()?.takeIf { it > 0 }
            ?: (250_000.0 * avgScanMs.coerceAtLeast(1) / 3_600_000.0) // µAh at 250 mA
        return scansPerDay * perScan / capacity * 100.0
    }
}
