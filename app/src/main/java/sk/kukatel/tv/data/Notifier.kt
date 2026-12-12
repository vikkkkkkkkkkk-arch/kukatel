package sk.kukatel.tv.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import sk.kukatel.tv.R
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class Notifier @Inject constructor(@ApplicationContext private val context: Context) {
    fun notify(alert: Alert) {
        // Android 13+ needs a runtime grant; a TV has no prompt for it, so without the grant we simply stay silent.
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        ensureChannel()
        val item = alert.item
        val text = when (alert) {
            is Alert.NewEpisode -> context.getString(R.string.notif_new_episode, alert.season, alert.episode, alert.name.orEmpty())
            is Alert.SourceFound -> context.getString(R.string.notif_source_found)
        }
        // Opens the title's detail screen via the same deep link as the Play Next row.
        val open = PendingIntent.getActivity(
            context, item.key.hashCode(),
            Intent(Intent.ACTION_VIEW, Uri.parse("kukatel://detail/${item.type}/${item.tmdbId}")).setPackage(context.packageName),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(item.title)
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(item.key.hashCode(), n) }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.notif_channel), NotificationManager.IMPORTANCE_DEFAULT)
        )
    }

    private companion object {
        const val CHANNEL = "watchlist"
    }
}
