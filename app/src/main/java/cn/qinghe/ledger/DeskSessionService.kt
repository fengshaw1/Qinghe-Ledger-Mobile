package cn.qinghe.ledger

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.IBinder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONObject

class DeskSessionService : Service() {
    companion object {
        const val ACTION_START = "cn.qinghe.ledger.action.DESK_START"
        const val ACTION_DISCONNECT = "cn.qinghe.ledger.action.DESK_DISCONNECT"
        const val CHANNEL_ID = "desk_background_share"
        private const val CHANNEL_NAME = "后台共享"
        private const val TITLE = "青禾记账正在共享账单"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val runtime by lazy { (application as QingheApp).runtime }
    private var foregroundReady = false
    private var lastNotificationKey = ""

    override fun onCreate() {
        super.onCreate()
        createChannel()
        scope.launch {
            runtime.snapshot.collect { snapshot ->
                if (foregroundReady) updateNotification(snapshot.link)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DISCONNECT) {
            runtime.disconnectFromNotification()
            return START_NOT_STICKY
        }
        if (!runtime.serviceAllowed()) {
            runtime.cancelServiceStart()
            stopSelf()
            return START_NOT_STICKY
        }
        val link = runtime.snapshot.value.link
        return try {
            startForeground(DeskRuntime.NOTIFICATION_ID, notification(link))
            foregroundReady = true
            lastNotificationKey = notificationKey(link)
            runtime.onServiceStarted()
            START_NOT_STICKY
        } catch (error: Exception) {
            runtime.reportServiceFailure(startFailureReason(error))
            try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (_: Exception) {}
            stopSelf()
            START_NOT_STICKY
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep the foreground service and socket alive when the user swipes the task away.
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        foregroundReady = false
        scope.cancel()
        try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (_: Exception) {}
        runtime.onServiceDestroyed()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_LOW).apply {
            description = "青禾记账保持局域网只读共享时的常驻通知"
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun activeLabel(state: JSONObject): String {
        val active = state.optString("active")
        val hosts = state.optJSONArray("hosts") ?: return "电脑"
        for (i in 0 until hosts.length()) {
            val host = hosts.optJSONObject(i) ?: continue
            if (host.optString("id") == active) return host.optString("label").takeIf { it.isNotBlank() } ?: "电脑"
        }
        return "电脑"
    }

    private fun notificationBody(state: JSONObject): String = when (state.optString("phase")) {
        "online" -> "电脑「${activeLabel(state)}」可只读查看 · 点按返回应用"
        "offline" -> "电脑暂时离线，正在重试"
        else -> "正在连接电脑…"
    }

    private fun notificationKey(state: JSONObject): String = when (state.optString("phase")) {
        "online" -> "online|" + activeLabel(state)
        "offline" -> "offline"
        "connecting" -> "connecting"
        else -> ""
    }

    private fun notification(state: JSONObject): Notification {
        val body = notificationBody(state)
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_monitor)
            .setContentTitle(TITLE)
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setContentIntent(openAppIntent())
            .addAction(Notification.Action.Builder(
                Icon.createWithResource(this, R.drawable.ic_monitor), "断开连接", disconnectIntent()
            ).build())
            .build()
    }

    private fun openAppIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            action = Intent.ACTION_MAIN
            addCategory(Intent.CATEGORY_LAUNCHER)
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(DeskRuntime.EXTRA_OPEN_COMPUTERS, true)
        }
        return PendingIntent.getActivity(
            this, DeskRuntime.NOTIFICATION_ID, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun disconnectIntent(): PendingIntent = PendingIntent.getService(
        this, DeskRuntime.NOTIFICATION_ID + 1,
        Intent(this, DeskSessionService::class.java).setAction(ACTION_DISCONNECT),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun updateNotification(state: JSONObject) {
        val key = notificationKey(state)
        if (key.isEmpty() || key == lastNotificationKey) return
        lastNotificationKey = key
        try {
            getSystemService(NotificationManager::class.java)?.notify(DeskRuntime.NOTIFICATION_ID, notification(state))
        } catch (_: Exception) {
            // Notification permission can be denied; the foreground service still follows system policy.
        }
    }

    private fun startFailureReason(error: Exception): String = when {
        android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S &&
            error is android.app.ForegroundServiceStartNotAllowedException -> "系统不允许在后台启动前台服务"
        error is SecurityException -> "缺少前台服务权限"
        error.message?.takeIf { it.isNotBlank() } != null -> error.message!!
        else -> "前台服务启动失败"
    }
}