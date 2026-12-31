package cn.qinghe.ledger

import android.Manifest
import android.app.Application
import android.app.ForegroundServiceStartNotAllowedException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.security.KeyPair
import java.util.concurrent.Executors
import javax.net.SocketFactory

internal data class DeskSnapshot(
    val link: JSONObject = JSONObject(),
    val backgroundShare: Boolean = true,
    val serviceRunning: Boolean = false,
    val serviceIssue: String? = null,
    val notificationDenied: Boolean = false
)

/** Process-wide owner for the single database connection, worker and DeskLink session. */
internal class DeskRuntime internal constructor(
    private val app: Application,
    ports: DeskLink.Ports? = null
) {
    companion object {
        internal const val PREFS_NAME = "desk"
        internal const val KEY_BACKGROUND_SHARE = "desk_background_share"
        internal const val DEFAULT_BACKGROUND_SHARE = true
        internal const val NOTIFICATION_ID = 4110
        internal const val EXTRA_OPEN_COMPUTERS = "cn.qinghe.ledger.OPEN_COMPUTERS"
    }

    private val context = app.applicationContext
    val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "qinghe-ledger-worker").apply { isDaemon = true }
    }
    val io = worker.asCoroutineDispatcher()
    val db = BookDb(context)
    val ledger = Ledger(db)
    val files = Transfers(context, ledger)
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())

    @Volatile var backgroundShareEnabled: Boolean = prefs.getBoolean(KEY_BACKGROUND_SHARE, DEFAULT_BACKGROUND_SHARE)
        private set
    @Volatile private var uiVisible = false
    @Volatile private var serviceRunningFlag = false
    @Volatile private var serviceStartPending = false
    @Volatile private var serviceStopReason: String? = null
    @Volatile private var serviceIssue: String? = null
    @Volatile private var notificationDenied = Build.VERSION.SDK_INT >= 33 &&
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    @Volatile private var destroyed = false

    private val _snapshot = MutableStateFlow(
        DeskSnapshot(backgroundShare = backgroundShareEnabled, notificationDenied = notificationDenied)
    )
    val snapshot: StateFlow<DeskSnapshot> = _snapshot.asStateFlow()

    private inner class RuntimePorts(private val delegate: DeskLink.Ports) : DeskLink.Ports {
        override fun route(ip: String): SocketFactory = delegate.route(ip)
        override fun keys(alias: String, create: Boolean): KeyPair = delegate.keys(alias, create)
        override fun drop(alias: String) { delegate.drop(alias) }
        override fun read(): String = delegate.read()
        override fun save(state: String) { delegate.save(state) }
        override fun event(state: JSONObject) { observe(state) }
    }

    val desk = DeskLink(if (ports != null) RuntimePorts(ports) else object : AndroidDesk(context) {
        override fun event(state: JSONObject) {
            observe(state)
        }
    }, ledger, worker)

    init {
        desk.setBackgroundShareEnabled(backgroundShareEnabled)
    }

    private fun copy(state: JSONObject) = JSONObject(state.toString())

    @Synchronized
    private fun publish(link: JSONObject? = null) {
        val current = _snapshot.value
        _snapshot.value = DeskSnapshot(
            link = copy(link ?: current.link),
            backgroundShare = backgroundShareEnabled,
            serviceRunning = serviceRunningFlag,
            serviceIssue = serviceIssue,
            notificationDenied = notificationDenied
        )
    }

    private fun observe(state: JSONObject) {
        if (destroyed) return
        publish(state)
        main.post { reconcileService() }
    }

    fun publishState(state: JSONObject) = observe(state)

    fun onUiForeground() {
        if (destroyed) return
        val wasVisible = uiVisible
        uiVisible = true
        if (!wasVisible) serviceIssue = null
        refreshNotificationPermission()
        desk.onUiForeground()
        publish()
        main.post { reconcileService() }
    }

    fun onUiBackground() {
        if (destroyed) return
        uiVisible = false
        desk.onUiBackground()
        main.post { reconcileService() }
    }

    fun setBackgroundShareEnabled(enabled: Boolean) {
        if (destroyed) return
        prefs.edit().putBoolean(KEY_BACKGROUND_SHARE, enabled).commit()
        backgroundShareEnabled = enabled
        desk.setBackgroundShareEnabled(enabled)
        if (enabled) serviceIssue = null
        publish()
        main.post {
            if (enabled) reconcileService()
            else if (serviceRunningFlag || serviceStartPending) stopSessionService("background_disabled")
        }
    }

    fun refreshNotificationPermission() {
        val denied = Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (denied != notificationDenied) {
            notificationDenied = denied
            publish()
        }
    }

    fun updateNotificationPermission(granted: Boolean) {
        val denied = Build.VERSION.SDK_INT >= 33 && !granted
        if (denied != notificationDenied) {
            notificationDenied = denied
            publish()
        }
    }

    fun review(code: String, paste: Boolean): JSONObject {
        val state = desk.review(code, paste)
        observe(state)
        return state
    }

    /** Must be called on the runtime worker, as with DeskLink.command. */
    fun runCommand(op: String, id: String): JSONObject {
        val command = op == DeskLinkCommand.FORGET || op == DeskLinkCommand.DISCONNECT
        val active = command && try { desk.hasActiveHost(id) } catch (_: Exception) { false }
        if (active) stopSessionService(if (op == DeskLinkCommand.FORGET) "forget" else "disconnect")
        val state = desk.command(op, Ledger.obj("id", id))
        observe(state)
        return state
    }

    fun disconnectFromNotification() {
        if (destroyed) return
        serviceStartPending = false
        serviceRunningFlag = false
        try {
            // Persist the disconnect before tearing down the foreground service and notification.
            worker.execute {
                desk.disconnectActiveNow()
                main.post { if (!destroyed) stopSessionService("disconnect") }
            }
        } catch (_: Exception) {
            stopSessionService("disconnect")
        }
    }

    fun onServiceStarted() {
        if (destroyed) return
        serviceStopReason = null
        serviceStartPending = false
        serviceRunningFlag = true
        serviceIssue = null
        desk.onServiceStarted()
        publish()
    }

    fun reportServiceFailure(reason: String?) {
        if (destroyed) return
        serviceStartPending = false
        serviceStopReason = "failure"
        val previousRunning = serviceRunningFlag
        serviceRunningFlag = false
        serviceIssue = reason?.takeIf { it.isNotBlank() } ?: "前台服务启动失败"
        desk.onServiceStopped("failure")
        publish()
        if (uiVisible && backgroundShareEnabled) desk.onUiForeground()
        if (previousRunning) {
            try { context.stopService(Intent(context, DeskSessionService::class.java)) } catch (_: Exception) {}
        }
    }

    fun onServiceDestroyed() {
        if (destroyed) return
        val reason = serviceStopReason
        serviceStopReason = null
        if (reason != null) return
        serviceStartPending = false
        serviceRunningFlag = false
        serviceIssue = "后台共享服务已停止"
        desk.onServiceStopped("service_destroyed")
        publish()
        if (uiVisible && backgroundShareEnabled) desk.onUiForeground()
    }

    private fun stopSessionService(reason: String) {
        serviceStopReason = reason
        serviceStartPending = false
        serviceRunningFlag = false
        desk.onServiceStopped(reason)
        publish()
        try { context.stopService(Intent(context, DeskSessionService::class.java)) } catch (_: Exception) {}
    }

    private fun validSession(state: JSONObject): Boolean {
        val phase = state.optString("phase")
        val active = state.optString("active")
        if (active.isEmpty() || state.has("pending") || state.has("preview")) return false
        if (phase != "online" && phase != "connecting" && phase != "offline") return false
        val hosts = state.optJSONArray("hosts") ?: return false
        for (i in 0 until hosts.length()) {
            val host = hosts.optJSONObject(i) ?: continue
            if (host.optString("id") == active) return !host.optBoolean("revoked")
        }
        return false
    }

    internal fun serviceAllowed(): Boolean =
        !destroyed && backgroundShareEnabled && validSession(_snapshot.value.link)

    internal fun cancelServiceStart() {
        if (destroyed) return
        serviceStartPending = false
        serviceRunningFlag = false
        if (serviceStopReason == null) serviceStopReason = "session_ended"
        desk.cancelServiceStart()
        publish()
    }

    private fun reconcileService() {
        if (destroyed) return
        val state = _snapshot.value.link
        val valid = validSession(state)
        if (!backgroundShareEnabled) {
            if (serviceRunningFlag || serviceStartPending) stopSessionService("background_disabled")
            return
        }
        if (!valid) {
            if (serviceRunningFlag || serviceStartPending) {
                stopSessionService(if (state.optString("reason") == "revoked") "revoked" else "session_ended")
            }
            return
        }
        // Never attempt a first foreground-service start once the app has moved to the background.
        if (!uiVisible || serviceRunningFlag || serviceStartPending || serviceIssue != null) return
        serviceStartPending = true
        serviceStopReason = null
        desk.onServiceStarting()
        try {
            context.startForegroundService(Intent(context, DeskSessionService::class.java).setAction(DeskSessionService.ACTION_START))
        } catch (error: Exception) {
            serviceStartPending = false
            val reason = when {
                Build.VERSION.SDK_INT >= 31 && error is ForegroundServiceStartNotAllowedException -> "系统不允许在后台启动前台服务"
                error is SecurityException -> "缺少前台服务权限"
                !error.message.isNullOrBlank() -> error.message
                else -> "系统不允许启动前台服务"
            }
            serviceIssue = reason
            serviceStopReason = "failure"
            desk.onServiceStopped("failure")
            publish()
            if (uiVisible && backgroundShareEnabled) desk.onUiForeground()
        }
    }

    fun destroy() {
        if (destroyed) return
        destroyed = true
        serviceStopReason = "destroy"
        serviceRunningFlag = false
        serviceStartPending = false
        try { context.stopService(Intent(context, DeskSessionService::class.java)) } catch (_: Exception) {}
        desk.destroy()
        worker.shutdownNow()
        try { db.close() } catch (_: Exception) {}
    }
}

internal object DeskLinkCommand {
    const val CONNECT = "desk.connect"
    const val DISCONNECT = "desk.disconnect"
    const val FORGET = "desk.forget"
}