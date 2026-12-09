package io.github.hald2020aa.mdm

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.Service
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Keeps the process going while there are downloads: a user-initiated data transfer job on
 * Android 14 and later (no time limit), a data-sync foreground service before that or when the
 * job can't be scheduled.
 */
object Background {
    private const val JOB = 17
    @Volatile var running = false

    fun ensure(context: Context) {
        if (running) return
        if (Build.VERSION.SDK_INT >= 34 && scheduleJob(context)) return
        try {
            context.startForegroundService(Intent(context, TransferService::class.java))
        } catch (e: Exception) {
            // Android refuses this from the background.
            Log.w("MDM", "can't start the download service", e)
        }
    }

    private fun scheduleJob(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 34) return false
        val scheduler = context.getSystemService(JobScheduler::class.java)
        if (scheduler.getPendingJob(JOB) != null) return true
        val network = NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build()
        val job = JobInfo.Builder(JOB, ComponentName(context, TransferJob::class.java))
            .setUserInitiated(true)
            .setRequiredNetwork(network)
            .setEstimatedNetworkBytes(JobInfo.NETWORK_BYTES_UNKNOWN.toLong(), JobInfo.NETWORK_BYTES_UNKNOWN.toLong())
            .build()
        return runCatching { scheduler.schedule(job) == JobScheduler.RESULT_SUCCESS }.getOrDefault(false)
    }

    /** Wakes the app at `time` for a scheduled download or the Scheduler's window. */
    fun scheduleWake(context: Context, time: Long?) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val intent = PendingIntent.getBroadcast(
            context, 1, Intent(context, WakeReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        alarms.cancel(intent)
        if (time == null) return
        if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, intent)
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, intent)
        }
    }

    /** CPU and Wi-Fi stay awake while downloading with the screen off. */
    class Locks(context: Context) {
        private val cpu = context.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "mdm:downloads")
        @Suppress("DEPRECATION")
        private val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
            .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "mdm:downloads")

        fun acquire() {
            cpu.setReferenceCounted(false)
            wifi.setReferenceCounted(false)
            cpu.acquire(12 * 60 * 60 * 1000L)
            wifi.acquire()
        }

        fun release() {
            if (cpu.isHeld) cpu.release()
            if (wifi.isHeld) wifi.release()
        }
    }

    /** Updates the notifications every second until nothing is left to do. */
    fun watch(context: Context, scope: CoroutineScope, finished: () -> Unit): Job = scope.launch {
        val controller = context.controller
        while (isActive) {
            delay(1000)
            val state = controller.state.value
            Notices.update(context, state)
            if (!controller.working.value) break
        }
        Notices.update(context, controller.state.value)
        finished()
    }
}

class TransferService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var watcher: Job? = null
    private lateinit var locks: Background.Locks

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        locks = Background.Locks(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        try {
            ServiceCompat.startForeground(this, Notices.SUMMARY, Notices.summary(this, controller.state.value), type)
        } catch (e: Exception) {
            Log.w("MDM", "can't go to the foreground", e)
            stopSelf()
            return START_NOT_STICKY
        }
        Background.running = true
        if (watcher?.isActive != true) {
            locks.acquire()
            watcher = Background.watch(this, scope) {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_STICKY
    }

    /** Android 15 limits data-sync services; the downloads keep their state and resume later. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        controller.run { pauseAll() }
        stopSelf()
    }

    override fun onDestroy() {
        Background.running = false
        scope.cancel()
        locks.release()
        super.onDestroy()
    }
}

class TransferJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var watcher: Job? = null
    private var locks: Background.Locks? = null

    override fun onStartJob(params: JobParameters): Boolean {
        if (Build.VERSION.SDK_INT >= 34) {
            setNotification(
                params, Notices.SUMMARY, Notices.summary(this, controller.state.value),
                JobService.JOB_END_NOTIFICATION_POLICY_REMOVE,
            )
        }
        Background.running = true
        locks = Background.Locks(this).also { it.acquire() }
        watcher = Background.watch(this, scope) {
            Background.running = false
            locks?.release()
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        Background.running = false
        watcher?.cancel()
        locks?.release()
        // Stopped by the system (the network went, say): run again when it can.
        return controller.working.value
    }
}

class ActionReceiver : BroadcastReceiver() {
    companion object {
        const val PAUSE = "pause"
        const val CANCEL = "cancel"
        const val PAUSE_ALL = "pauseAll"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra("id") ?: ""
        val action = intent.action
        context.controller.run {
            when (action) {
                PAUSE -> pause(id)
                CANCEL -> cancel(id)
                PAUSE_ALL -> pauseAll()
            }
        }
    }
}

class WakeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val controller = context.controller
        CoroutineScope(Dispatchers.Default).launch {
            // Give the coordinator two ticks to queue what is due.
            delay(1500)
            if (controller.working.value && !Background.running) {
                Background.ensure(context.applicationContext)
                delay(1500)
                if (!Background.running) Notices.tapToStart(context.applicationContext)
            }
            pending.finish()
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        // Creating the controller re-arms the alarms; Android 15 forbids starting transfers here.
        val controller = context.controller
        if (controller.working.value) Notices.tapToStart(context)
    }
}
