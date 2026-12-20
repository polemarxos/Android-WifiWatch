package com.polemarxos.wifiwatch

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.polemarxos.wifiwatch.core.Device
import com.polemarxos.wifiwatch.core.NetworkProfile

object Notifier {
    private const val CHANNEL = "new_devices"

    fun channels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.channel_new), NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = context.getString(R.string.channel_new_text) }
        )
    }

    fun allowed(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun text(context: Context, network: NetworkProfile, devices: List<Device>): Pair<String, String> {
        val title = if (devices.size == 1) context.getString(R.string.notif_one, network.shownName)
        else context.getString(R.string.notif_many, devices.size, network.shownName)
        val body = devices.take(5).joinToString("\n") { d ->
            listOfNotNull(d.shownName.takeIf { it != d.ip }, d.ip, d.vendor).joinToString(" · ")
        } + if (devices.size > 5) "\n…" else ""
        return title to body
    }

    fun newDevices(context: Context, network: NetworkProfile, devices: List<Device>) {
        if (!allowed(context)) return
        val (title, body) = text(context, network, devices)
        val open = PendingIntent.getActivity(
            context, 1,
            Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_SHOW_NEW)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_eye)
            .setContentTitle(title)
            .setContentText(body.lineSequence().first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(network.id.hashCode(), n)
        } catch (e: SecurityException) {
            // permission was taken away
        }
    }
}
