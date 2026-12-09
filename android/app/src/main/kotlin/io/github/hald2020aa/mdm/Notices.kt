package io.github.hald2020aa.mdm

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import io.github.hald2020aa.mdm.core.AppState
import io.github.hald2020aa.mdm.core.Event
import io.github.hald2020aa.mdm.core.Format
import io.github.hald2020aa.mdm.core.Status
import io.github.hald2020aa.mdm.ui.tr

object Notices {
    const val SUMMARY = 1
    private const val PROGRESS = "progress"
    private const val DONE = "done"
    private const val GROUP = "downloads"
    private val shown = HashSet<String>()

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(PROGRESS, "Downloads in progress / التنزيلات الجارية", NotificationManager.IMPORTANCE_LOW),
        )
        manager.createNotificationChannel(
            NotificationChannel(DONE, "Finished downloads / التنزيلات المنتهية", NotificationManager.IMPORTANCE_DEFAULT),
        )
    }

    private fun allowed(context: Context) =
        Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
    )

    private fun action(context: Context, what: String, id: String = ""): PendingIntent = PendingIntent.getBroadcast(
        context, (what + id).hashCode(),
        Intent(context, ActionReceiver::class.java).setAction(what).putExtra("id", id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun summary(context: Context, state: AppState): Notification {
        val active = state.downloads.count { it.status == Status.ACTIVE }
        val waiting = state.downloads.count { it.status == Status.WAITING_NETWORK }
        val text = if (active == 0 && waiting > 0) tr("Waiting for the network", "بانتظار الشبكة")
        else tr("$active downloading", "قيد التنزيل: $active") + " • " + Format.speed(state.totalSpeed)
        return NotificationCompat.Builder(context, PROGRESS)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Mister Download Manager")
            .setContentText(text)
            .setContentIntent(openApp(context))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, tr("Pause all", "إيقاف الكل"), action(context, ActionReceiver.PAUSE_ALL))
            .build()
    }

    /** The summary plus one notification per running download. */
    @SuppressLint("MissingPermission")
    fun update(context: Context, state: AppState) {
        val manager = NotificationManagerCompat.from(context)
        val running = if (state.settings.notifications) state.downloads.filter { it.status == Status.ACTIVE } else emptyList()
        val ids = running.map { it.id }.toSet()
        synchronized(shown) {
            shown.filterNot { it in ids }.forEach { manager.cancel(it, 2) }
            shown.clear()
            shown.addAll(ids)
        }
        if (!allowed(context)) return
        for (d in running) {
            val speed = state.live[d.id]?.speed ?: 0
            val progress = d.progress
            val builder = NotificationCompat.Builder(context, PROGRESS)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(d.fileName)
                .setContentText(Format.percent(progress) + " • " + Format.speed(speed))
                .setProgress(1000, ((progress ?: 0f) * 1000).toInt(), progress == null)
                .setContentIntent(openApp(context))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setGroup(GROUP)
                .addAction(0, tr("Pause", "إيقاف مؤقت"), action(context, ActionReceiver.PAUSE, d.id))
                .addAction(0, tr("Cancel", "إلغاء"), action(context, ActionReceiver.CANCEL, d.id))
            manager.notify(d.id, 2, builder.build())
        }
        manager.notify(SUMMARY, summary(context, state))
    }

    @SuppressLint("MissingPermission")
    fun event(context: Context, event: Event) {
        if (!allowed(context)) return
        val (download, title) = when (event) {
            is Event.Completed -> event.download to tr("Download complete", "اكتمل التنزيل")
            is Event.Failed -> event.download to tr("Download failed", "فشل التنزيل")
        }
        NotificationManagerCompat.from(context).notify(
            download.id, 3,
            NotificationCompat.Builder(context, DONE)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(title)
                .setContentText(download.fileName)
                .setContentIntent(openApp(context))
                .setAutoCancel(true)
                .build(),
        )
    }

    @SuppressLint("MissingPermission")
    fun tapToStart(context: Context) {
        if (!allowed(context)) return
        NotificationManagerCompat.from(context).notify(
            4,
            NotificationCompat.Builder(context, DONE)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(tr("Downloads are ready to start", "تنزيلات جاهزة للبدء"))
                .setContentText(tr("Tap to open the app", "اضغط لفتح التطبيق"))
                .setContentIntent(openApp(context))
                .setAutoCancel(true)
                .build(),
        )
    }
}
