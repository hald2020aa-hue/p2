package io.github.hald2020aa.mdm

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.hald2020aa.mdm.core.AddResult
import io.github.hald2020aa.mdm.core.AppState
import io.github.hald2020aa.mdm.core.Coordinator
import io.github.hald2020aa.mdm.core.Download
import io.github.hald2020aa.mdm.core.Event
import io.github.hald2020aa.mdm.core.NetState
import io.github.hald2020aa.mdm.core.NewDownload
import io.github.hald2020aa.mdm.core.Settings
import io.github.hald2020aa.mdm.core.Status
import io.github.hald2020aa.mdm.core.Store
import io.github.hald2020aa.mdm.ui.Lang
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** The one owner of the [Coordinator]: every change runs on its thread and is published as a flow. */
class Controller(private val context: Context) {
    private val thread = Executors.newSingleThreadScheduledExecutor { Thread(it, "downloads") }
    private val io = Executors.newSingleThreadExecutor { Thread(it, "files") }
    private val main = Handler(Looper.getMainLooper())
    private val mutableState = MutableStateFlow(AppState())
    private val mutableWorking = MutableStateFlow(false)
    val state: StateFlow<AppState> get() = mutableState
    /** Whether the process should be kept alive for downloads. */
    val working: StateFlow<Boolean> get() = mutableWorking
    private val moving = HashSet<String>()
    private var wake: Long? = null
    private lateinit var coordinator: Coordinator

    /** The settings as last published; for code that can't wait. */
    val settings: Settings get() = mutableState.value.settings

    init {
        thread.submit {
            NativeEngine.init(context)
            var treeUri = ""
            val store = Store(File(context.filesDir, "downloads.json"), KeystoreBox())
            treeUri = store.load().settings.treeUri
            coordinator = Coordinator(
                engine = NativeEngine,
                store = store,
                clock = System::currentTimeMillis,
                newId = { UUID.randomUUID().toString() },
                folder = { Storage.workFolder(context, if (::coordinator.isInitialized) coordinator.settings.treeUri else treeUri).path },
            )
            watchNetwork()
            publish()
            coordinator.state().downloads.forEach(::moveIfNeeded)
        }.get()
        thread.scheduleWithFixedDelay({ guard { coordinator.tick(); afterTick() } }, 500, 500, TimeUnit.MILLISECONDS)
    }

    private fun guard(block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            Log.e("MDM", "download thread", e)
        }
    }

    fun run(block: Coordinator.() -> Unit) {
        thread.execute { guard { coordinator.block(); afterTick() } }
    }

    fun add(request: NewDownload, done: (AddResult) -> Unit = {}) {
        thread.execute {
            guard {
                val result = coordinator.add(request)
                coordinator.tick()
                afterTick()
                main.post { done(result) }
            }
        }
    }

    fun updateSettings(change: (Settings) -> Settings) = run { updateSettings(change(settings)) }

    private fun publish() {
        // Notifications are written in the chosen language too.
        Lang.apply(coordinator.settings.language)
        mutableState.value = coordinator.state()
        mutableWorking.value = coordinator.hasWork()
    }

    private fun afterTick() {
        publish()
        for (event in coordinator.drainEvents()) {
            if (coordinator.settings.notifications) Notices.event(context, event)
            if (event is Event.Completed) moveIfNeeded(event.download)
        }
        if (mutableWorking.value) main.post { Background.ensure(context) }
        val next = coordinator.nextWake()
        if (next != wake) {
            wake = next
            Background.scheduleWake(context, next)
        }
    }

    /** A finished file in the app's working folder goes to the folder the user chose. */
    private fun moveIfNeeded(d: Download) {
        val tree = coordinator.settings.treeUri
        val path = d.filePath ?: return
        if (tree.isEmpty() || d.status != Status.COMPLETED || d.contentUri != null) return
        if (!Storage.isStaging(context, path) || !moving.add(d.id)) return
        io.execute {
            val moved = runCatching { Storage.moveToTree(context, File(path), tree) }
            run {
                moving.remove(d.id)
                moved.onSuccess { setMoved(d.id, it.uri.toString(), it.name) }
                    .onFailure { Log.e("MDM", "moving to the chosen folder failed; the file stays in $path", it) }
            }
        }
    }

    fun rename(d: Download, name: String, done: (Boolean) -> Unit) {
        io.execute {
            val result = runCatching { Storage.rename(context, Storage.entryOf(context, d) ?: error("missing"), name) }
            result.onSuccess { entry ->
                run { if (entry.file != null) setFile(d.id, entry.file.path, entry.name) else setMoved(d.id, entry.uri.toString(), entry.name) }
            }
            main.post { done(result.isSuccess) }
        }
    }

    fun delete(d: Download, deleteFile: Boolean) {
        io.execute {
            if (deleteFile && d.status == Status.COMPLETED) Storage.entryOf(context, d)?.let { Storage.delete(context, it) }
            run { remove(d.id, deleteFile) }
        }
    }

    private fun watchNetwork() {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        fun stateOf(c: NetworkCapabilities?) = NetState(
            connected = c?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true,
            metered = c?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == false,
        )
        coordinator.setNetwork(stateOf(manager.getNetworkCapabilities(manager.activeNetwork)))
        manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                this@Controller.run { setNetwork(stateOf(capabilities)) }
            }

            override fun onLost(network: Network) {
                this@Controller.run { setNetwork(NetState(connected = false, metered = false)) }
            }
        })
    }
}
