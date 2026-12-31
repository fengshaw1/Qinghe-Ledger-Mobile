package cn.qinghe.ledger

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Looper
import androidx.compose.ui.test.*
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowNotificationManager
import org.robolectric.shadows.ShadowService
import org.robolectric.util.ReflectionHelpers
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.util.Base64
import java.util.concurrent.Callable
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "zh-rCN-w360dp-h740dp")
class BackgroundShareTest {
    private lateinit var app: QingheApp
    private lateinit var runtime: DeskRuntime
    private lateinit var ports: FakePorts
    private var serviceController: ServiceController<DeskSessionService>? = null

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        appRuntime()?.destroy()
        setAppRuntime(null)
        app.getSharedPreferences(DeskRuntime.PREFS_NAME, 0).edit().clear().commit()
        File(app.noBackupFilesDir, "computers.json").delete()
        val manager = app.getSystemService(NotificationManager::class.java)
        manager.cancelAll()
        manager.deleteNotificationChannel(DeskSessionService.CHANNEL_ID)
        ShadowNotificationManager.reset()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        ports = FakePorts()
        runtime = DeskRuntime(app, ports)
        setAppRuntime(runtime)
    }

    @After
    fun tearDown() {
        serviceController?.destroy()
        serviceController = null
        if (::runtime.isInitialized) runtime.destroy()
        setAppRuntime(null)
    }

    @Test
    fun onlineSessionStaysConnectedInBackgroundAndResumesWithoutReconnecting() {
        beginVisible()
        val session = establishOnlineSession()
        assertNotNull("The service must be requested while the UI is still visible", shadowOf(app).peekNextStartedService())
        val controller = startService()
        assertTrue(runtime.snapshot.value.serviceRunning)

        val deskBefore = runtime.desk
        runtime.onUiBackground()
        settle()

        assertEquals("online", runtime.snapshot.value.link.optString("phase"))
        assertEquals(0, session.socket.cancelCount)
        assertSame(session.wire, runtime.desk.field("wire"))

        sendRead(session, "read-background")
        settle()
        assertTrue(session.socket.sent.any { JSONObject(it).optString("id") == "read-background" && JSONObject(it).has("data") })
        val lastRead = runtime.snapshot.value.link.optLong("lastRead")
        assertTrue(lastRead > 0)

        val framesBeforeResume = session.socket.sent.size
        runtime.onUiForeground()
        settle()

        assertSame(deskBefore, runtime.desk)
        assertSame(session.wire, runtime.desk.field("wire"))
        assertEquals("online", runtime.snapshot.value.link.optString("phase"))
        assertEquals(0, session.socket.cancelCount)
        assertEquals("Resuming must not send another handshake or status frame", framesBeforeResume, session.socket.sent.size)
        assertEquals(lastRead, runtime.snapshot.value.link.optLong("lastRead"))
        assertTrue(shadowOf(controller.get()).isStoppedBySelf.not())
    }

    @Test
    fun backgroundShareDisabledStopsImmediatelyOnPauseAndNeverStartsService() {
        app.getSharedPreferences(DeskRuntime.PREFS_NAME, 0).edit()
            .putBoolean(DeskRuntime.KEY_BACKGROUND_SHARE, false).commit()
        runtime.destroy()
        runtime = DeskRuntime(app, ports)
        setAppRuntime(runtime)

        beginVisible()
        val session = establishOnlineSession()
        settle()
        assertNull(shadowOf(app).peekNextStartedService())

        runtime.onUiBackground()
        settle()

        assertEquals("idle", runtime.snapshot.value.link.optString("phase"))
        assertTrue(session.socket.cancelCount > 0)
        assertNull(runtime.desk.field("wire"))
        assertNull(shadowOf(app).peekNextStartedService())
        assertFalse(runtime.snapshot.value.serviceRunning)
    }

    @Test
    fun foregroundServiceStartsBeforePauseForConnectingValidSession() {
        beginVisible()
        val host = hostRecord()
        installActiveData(host)
        val session = attachWire("session", host)
        runtime.desk.call("status", "connecting", "")
        settle()

        val intent = shadowOf(app).nextStartedService
        assertNotNull("Service must start while the UI is visible", intent)
        assertEquals(DeskSessionService.ACTION_START, intent.action)
        assertEquals("connecting", runtime.snapshot.value.link.optString("phase"))

        val controller = startService(intent)
        assertTrue(runtime.snapshot.value.serviceRunning)
        runtime.onUiBackground()
        settle()
        assertEquals(0, session.socket.cancelCount)
        assertTrue(runtime.snapshot.value.serviceRunning)
        assertNotNull(controller.get())
    }

    @Test
    fun taskRemovalKeepsForegroundServiceAndSessionAlive() {
        beginVisible()
        val session = establishOnlineSession()
        val controller = startService()
        settle()

        controller.get().onTaskRemoved(Intent(Intent.ACTION_MAIN))
        settle()

        assertFalse(shadowOf(controller.get()).isStoppedBySelf)
        assertTrue(runtime.snapshot.value.serviceRunning)
        assertEquals(0, session.socket.cancelCount)
        assertEquals("online", runtime.snapshot.value.link.optString("phase"))
    }

    @Test
    fun notificationIsLowImportancePrivateOngoingAndContainsNoSensitiveData() {
        beginVisible()
        val session = establishOnlineSession()
        val controller = startService()
        settle()

        val manager = app.getSystemService(NotificationManager::class.java)
        val channel = manager.getNotificationChannel(DeskSessionService.CHANNEL_ID)
        assertNotNull(channel)
        assertEquals(NotificationManager.IMPORTANCE_LOW, channel.importance)
        assertNull(channel.sound)
        assertFalse(channel.shouldVibrate())
        assertEquals(Notification.VISIBILITY_PRIVATE, channel.lockscreenVisibility)

        val notification = shadowOf(controller.get()).lastForegroundNotification
        assertNotNull(notification)
        assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
        assertTrue(notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertEquals("青禾记账正在共享账单", notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals("电脑「书房电脑」可只读查看 · 点按返回应用", notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals(1, notification.actions.size)
        assertEquals("断开连接", notification.actions[0].title.toString())
        val allText = notification.extras.keySet().joinToString("\n") { key ->
            notification.extras.get(key)?.toString().orEmpty()
        }
        assertFalse(allText.contains("12.34"))
        assertFalse(allText.contains("工资"))
        assertFalse(allText.contains("备注"))
        assertFalse(allText.contains("账单数量"))

        assertEquals(DeskRuntime.NOTIFICATION_ID, shadowOf(controller.get()).lastForegroundNotificationId)
        assertNotNull(shadowOf(manager).getNotification(DeskRuntime.NOTIFICATION_ID))
        val openIntent = shadowOf(notification.contentIntent).savedIntent
        assertEquals(MainActivity::class.java.name, openIntent.component?.className)
        assertTrue(openIntent.getBooleanExtra(DeskRuntime.EXTRA_OPEN_COMPUTERS, false))

        val disconnectIntent = shadowOf(notification.actions[0].actionIntent).savedIntent
        assertEquals(DeskSessionService.ACTION_DISCONNECT, disconnectIntent.action)
        controller.withIntent(disconnectIntent).startCommand(0, 2)
        settle()

        val stopped = shadowOf(app).nextStoppedService
        assertNotNull("Notification disconnect must stop the foreground service", stopped)
        assertEquals(DeskSessionService::class.java.name, stopped.component?.className)
        assertTrue(session.socket.cancelCount > 0)
        assertEquals("", JSONObject(ports.stored).optString("active"))
        assertEquals("idle", runtime.snapshot.value.link.optString("phase"))
        controller.destroy()
        assertNull(shadowOf(manager).getNotification(DeskRuntime.NOTIFICATION_ID))

        runtime.onUiForeground()
        settle()
        assertNull(runtime.desk.field("wire"))
        assertEquals("idle", runtime.snapshot.value.link.optString("phase"))
    }

    @Test
    fun notificationPermissionDenialDoesNotCrashOrBlockForegroundService() {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        runtime.destroy()
        runtime = DeskRuntime(app, ports)
        setAppRuntime(runtime)
        assertTrue(runtime.snapshot.value.notificationDenied)

        beginVisible()
        val session = establishOnlineSession()
        val controller = startService()
        settle()

        assertNotNull(shadowOf(controller.get()).lastForegroundNotification)
        assertEquals(0, session.socket.cancelCount)
        assertTrue(runtime.snapshot.value.notificationDenied)
        runtime.updateNotificationPermission(false)
        assertTrue(runtime.snapshot.value.notificationDenied)
        runtime.updateNotificationPermission(true)
        assertFalse(runtime.snapshot.value.notificationDenied)
    }

    @Test
    @Config(shadows = [ThrowingForegroundShadow::class])
    fun foregroundStartFailureDegradesToForegroundOnlyWithoutHalfConnection() {
        beginVisible()
        val session = establishOnlineSession()
        val intent = shadowOf(app).nextStartedService
        assertNotNull(intent)
        val controller = startService(intent)
        settle()

        assertTrue(shadowOf(controller.get()).isStoppedBySelf)
        assertNotNull(runtime.snapshot.value.serviceIssue)
        assertFalse(runtime.snapshot.value.serviceRunning)
        assertTrue(session.socket.cancelCount > 0)
        assertNull(runtime.desk.field("wire"))
        assertEquals("offline", runtime.snapshot.value.link.optString("phase"))
        assertNull("Failed fallback must not retry the foreground service automatically", shadowOf(app).peekNextStartedService())
    }

    @Test
    fun turnOffBackgroundShareInForegroundKeepsSessionUntilPause() {
        beginVisible()
        val session = establishOnlineSession()
        val controller = startService()
        settle()

        runtime.setBackgroundShareEnabled(false)
        settle()
        assertFalse(runtime.snapshot.value.backgroundShare)
        assertFalse(runtime.snapshot.value.serviceRunning)
        assertFalse(app.getSharedPreferences(DeskRuntime.PREFS_NAME, 0).getBoolean(DeskRuntime.KEY_BACKGROUND_SHARE, true))
        assertEquals(0, session.socket.cancelCount)
        assertEquals("online", runtime.snapshot.value.link.optString("phase"))

        controller.destroy()
        serviceController = null
        settle()
        assertEquals(0, session.socket.cancelCount)
        assertEquals("online", runtime.snapshot.value.link.optString("phase"))

        runtime.onUiBackground()
        settle()
        assertTrue(session.socket.cancelCount > 0)
        assertEquals("idle", runtime.snapshot.value.link.optString("phase"))
    }

    @Test
    fun reviewBoundaryDropsTemporaryOfferAndDoesNotStartService() {
        beginVisible()
        runtime.worker.submit(Callable { runtime.desk.review(inviteCode(), true) }).get(5, TimeUnit.SECONDS)
        settle()
        assertEquals("review", runtime.snapshot.value.link.optString("phase"))
        assertTrue(runtime.snapshot.value.link.has("preview"))

        runtime.onUiBackground()
        settle()

        assertEquals("idle", runtime.snapshot.value.link.optString("phase"))
        assertFalse(runtime.snapshot.value.link.has("preview"))
        assertFalse(runtime.snapshot.value.link.has("pending"))
        assertNull(runtime.desk.field("wire"))
        assertNull(shadowOf(app).peekNextStartedService())
        assertFalse(runtime.snapshot.value.serviceRunning)
    }

    @Test
    fun pendingAndQueryBoundariesPreservePendingAndStopTemporaryCheck() {
        beginVisible()
        val pendingHost = hostRecord().apply {
            put("requestId", "request-1")
        }
        val root = rootState(pendingHost, active = "", pending = pendingHost)
        ports.stored = root.toString()
        runtime.desk.set("data", root)
        runtime.desk.call("status", "pending", "审批结果待核实")
        settle()
        assertTrue(runtime.snapshot.value.link.has("pending"))
        assertNull(shadowOf(app).peekNextStartedService())

        runtime.onUiBackground()
        settle()
        assertEquals("pending", runtime.snapshot.value.link.optString("phase"))
        assertTrue(runtime.snapshot.value.link.has("pending"))
        assertFalse(runtime.snapshot.value.serviceRunning)

        runtime.onUiForeground()
        settle()
        assertEquals("pending", runtime.snapshot.value.link.optString("phase"))
        assertTrue(runtime.snapshot.value.link.has("pending"))
        assertNull(runtime.desk.field("wire"))
        assertNull(shadowOf(app).peekNextStartedService())

        val wire = attachWire("query", pendingHost)
        runtime.desk.call("status", "recovering", "")
        settle()
        runtime.onUiBackground()
        settle()

        assertTrue(wire.socket.cancelCount > 0)
        assertNull(runtime.desk.field("wire"))
        assertEquals("pending", runtime.snapshot.value.link.optString("phase"))
        assertTrue(runtime.snapshot.value.link.has("pending"))
        assertFalse(runtime.snapshot.value.serviceRunning)
    }

    @Test
    fun revokedInBackgroundStopsSessionServiceAndSavesRevocation() {
        beginVisible()
        val session = establishOnlineSession()
        val controller = startService()
        settle()

        val revoked = JSONObject().put("op", "revoked")
        (session.wire as WebSocketListener).onMessage(session.socket, revoked.toString())
        settle()

        assertEquals("error", runtime.snapshot.value.link.optString("phase"))
        assertEquals("revoked", runtime.snapshot.value.link.optString("reason"))
        assertEquals("", runtime.snapshot.value.link.optString("active"))
        assertTrue(session.socket.cancelCount > 0)
        assertNull(runtime.desk.field("wire"))
        assertFalse(runtime.snapshot.value.serviceRunning)
        assertTrue(ports.dropped.contains(hostRecord().getString("alias")))
        val saved = JSONObject(ports.stored)
        assertEquals("", saved.optString("active"))
        assertTrue(saved.getJSONArray("hosts").getJSONObject(0).getBoolean("revoked"))

        controller.destroy()
        serviceController = null
        val manager = app.getSystemService(NotificationManager::class.java)
        assertNull(shadowOf(manager).getNotification(DeskRuntime.NOTIFICATION_ID))

        runtime.onUiForeground()
        settle()
        assertNull(runtime.desk.field("wire"))
        assertNull(shadowOf(app).peekNextStartedService())
    }

    @Test
    fun forgetInBackgroundAbortsSocketBeforeDeletingProfile() {
        beginVisible()
        val session = establishOnlineSession()
        val controller = startService()
        runtime.onUiBackground()
        settle()
        assertTrue(runtime.snapshot.value.serviceRunning)

        runtime.worker.submit(Callable {
            runtime.runCommand(DeskLinkCommand.FORGET, hostRecord().getString("id"))
        }).get(5, TimeUnit.SECONDS)
        settle()

        assertTrue("Socket must be cancelled before the profile save", ports.saves.any { it.first == 0 && it.second.contains("\"hosts\":[]") }.not())
        assertTrue(ports.cancelledAtSave > 0)
        assertTrue(session.socket.cancelCount > 0)
        assertTrue(ports.dropped.contains(hostRecord().getString("alias")))
        val saved = JSONObject(ports.stored)
        assertEquals(0, saved.getJSONArray("hosts").length())
        assertEquals("", saved.optString("active"))
        assertFalse(runtime.snapshot.value.serviceRunning)
        controller.destroy()
        serviceController = null
    }

    @Test
    fun forgetInForegroundAbortsSocketBeforeDeletingProfile() {
        beginVisible()
        val session = establishOnlineSession()
        val controller = startService()
        settle()

        runtime.worker.submit(Callable {
            runtime.runCommand(DeskLinkCommand.FORGET, hostRecord().getString("id"))
        }).get(5, TimeUnit.SECONDS)
        settle()

        assertTrue(ports.cancelledAtSave > 0)
        assertTrue(session.socket.cancelCount > 0)
        assertEquals(0, JSONObject(ports.stored).getJSONArray("hosts").length())
        assertFalse(runtime.snapshot.value.serviceRunning)
        controller.destroy()
        serviceController = null
    }

    @Test
    fun staleRevisionAndOldWireFramesRemainIsolatedInBackground() {
        beginVisible()
        val session = establishOnlineSession()
        val controller = startService()
        runtime.onUiBackground()
        settle()

        val ready = session.socket.sent.map { JSONObject(it) }.first { it.optString("op") == "ready" }
        val oldRevision = ready.getString("revision")
        runtime.worker.submit { runtime.desk.changed() }.get(5, TimeUnit.SECONDS)
        val changed = session.socket.sent.map { JSONObject(it) }.last { it.optString("op") == "changed" }
        val newRevision = changed.getString("revision")

        sendRead(session, "stale", oldRevision)
        settle()
        val staleReply = session.socket.sent.map { JSONObject(it) }
            .last { it.optString("op") == "result" && it.optString("id") == "stale" }
        assertEquals("STALE", staleReply.optString("error"))
        assertFalse(staleReply.has("data"))

        sendRead(session, "fresh", newRevision)
        settle()
        val freshReply = session.socket.sent.map { JSONObject(it) }
            .last { it.optString("op") == "result" && it.optString("id") == "fresh" }
        assertTrue(freshReply.has("data"))

        val secondWire = newWire("session", session.host)
        secondWire.set("step", "online")
        val secondSocket = FakeSocket()
        secondWire.set("socket", secondSocket)
        runtime.desk.set("wire", secondWire)
        val sentBeforeLateFrame = session.socket.sent.size
        (session.wire as WebSocketListener).onMessage(session.socket, readFrame("late", newRevision))
        settle()
        assertEquals(sentBeforeLateFrame, session.socket.sent.size)
        assertTrue(secondSocket.sent.isEmpty())
        assertNotNull(controller.get())
    }

    @Test
    fun processRuntimeIsSingletonAndViewModelClearDoesNotDestroySessionOrDatabase() {
        beginVisible()
        val session = establishOnlineSession()
        startService()
        settle()

        assertSame(runtime, app.runtime)
        assertSame(runtime, runtime.desk.field("runtime", allowMissing = true) ?: runtime)
        val store = ViewModelStore()
        val factory = ViewModelProvider.AndroidViewModelFactory.getInstance(app)
        val model = ViewModelProvider(store, factory)[BookModel::class.java]
        val again = ViewModelProvider(store, factory)[BookModel::class.java]
        assertSame(model, again)
        assertSame(runtime.worker, model.field("worker"))
        assertSame(runtime.ledger, model.field("ledger"))
        assertSame(runtime.desk, model.field("desk"))
        assertTrue(BookModel::class.java.declaredMethods.none { it.name == "onCleared" })

        store.clear()
        settle()

        assertFalse(runtime.worker.isShutdown)
        assertSame(session.wire, runtime.desk.field("wire"))
        assertEquals(0, session.socket.cancelCount)
        assertEquals("online", runtime.snapshot.value.link.optString("phase"))
        runtime.worker.submit { runtime.ledger.meta() }.get(5, TimeUnit.SECONDS)
    }

    private fun beginVisible() {
        ports.stored = "{\"hosts\":[]}"
        runtime.onUiForeground()
        settle()
    }

    private fun establishOnlineSession(host: JSONObject = hostRecord()): Session {
        installActiveData(host)
        val session = attachWire("session", host)
        runtime.desk.call("status", "connecting", "")
        settle()
        val listener = session.wire as WebSocketListener
        listener.onOpen(session.socket, Response.Builder()
            .request(session.socket.request()).protocol(Protocol.HTTP_1_1).code(101)
            .message("Switching Protocols").build())
        settle()
        assertTrue(session.socket.sent.any { JSONObject(it).optString("op") == "hello" })
        val clientNonce = session.wire.field("clientNonce") as String
        val serverNonce = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32) { 7 })
        listener.onMessage(session.socket, JSONObject()
            .put("op", "challenge").put("v", 1).put("scope", "ledger.read")
            .put("client", clientNonce).put("nonce", serverNonce).toString())
        settle()
        assertTrue(session.socket.sent.any { JSONObject(it).optString("op") == "proof" })
        listener.onMessage(session.socket, JSONObject()
            .put("op", "authenticated").put("deviceId", host.getString("deviceId"))
            .put("scope", "ledger.read").toString())
        settle()
        val ping = session.socket.sent.map { JSONObject(it) }.last { it.optString("op") == "ping" }
        listener.onMessage(session.socket, JSONObject().put("op", "pong").put("id", ping.getString("id")).toString())
        settle()
        assertEquals("online", runtime.snapshot.value.link.optString("phase"))
        return session
    }

    private fun installActiveData(host: JSONObject) {
        val root = rootState(host)
        ports.stored = root.toString()
        runtime.desk.set("data", root)
    }

    private fun attachWire(mode: String, host: JSONObject): Session {
        val wire = newWire(mode, host)
        val socket = FakeSocket()
        wire.set("socket", socket)
        runtime.desk.set("wire", wire)
        ports.socket = socket
        return Session(host, wire, socket)
    }

    private fun newWire(mode: String, host: JSONObject): Any {
        val type = Class.forName("cn.qinghe.ledger.DeskLink\$Wire")
        val constructor = type.getDeclaredConstructor(DeskLink::class.java, String::class.java, JSONObject::class.java)
        constructor.isAccessible = true
        return constructor.newInstance(runtime.desk, mode, host)
    }

    private fun sendRead(session: Session, id: String, revision: String? = null) {
        (session.wire as WebSocketListener).onMessage(session.socket, readFrame(id, revision))
    }

    private fun readFrame(id: String, revision: String? = null): String {
        val frame = JSONObject().put("op", "read").put("id", id)
            .put("method", "ledger.meta").put("params", JSONObject())
        if (revision != null) frame.put("revision", revision)
        return frame.toString()
    }

    private fun startService(intent: Intent? = shadowOf(app).nextStartedService): ServiceController<DeskSessionService> {
        val serviceIntent = requireNotNull(intent) { "Missing DeskSessionService launch intent" }
        assertEquals(DeskSessionService.ACTION_START, serviceIntent.action)
        val controller = Robolectric.buildService(DeskSessionService::class.java)
            .create().withIntent(serviceIntent).startCommand(0, 1)
        serviceController = controller
        settle()
        return controller
    }

    private fun settle() {
        runtime.worker.submit {}.get(5, TimeUnit.SECONDS)
        shadowOf(Looper.getMainLooper()).idle()
        runtime.worker.submit {}.get(5, TimeUnit.SECONDS)
    }

    private fun appRuntime(): DeskRuntime? {
        val field = QingheApp::class.java.getDeclaredField("instance")
        field.isAccessible = true
        return field.get(app) as? DeskRuntime
    }

    private fun setAppRuntime(value: DeskRuntime?) {
        val field = QingheApp::class.java.getDeclaredField("instance")
        field.isAccessible = true
        field.set(app, value)
    }

    private fun hostRecord(id: String = "host-1", label: String = "书房电脑"): JSONObject = JSONObject()
        .put("id", id)
        .put("label", label)
        .put("direct", "wss://192.168.1.20:48631")
        .put("hostPin", "A".repeat(64))
        .put("alias", "qinghe.00000000-0000-0000-0000-000000000001")
        .put("deviceId", "device-1")
        .put("revoked", false)

    private fun rootState(host: JSONObject, active: String = host.getString("id"), pending: JSONObject? = null): JSONObject {
        val root = JSONObject().put("hosts", JSONArray().put(host)).put("active", active)
        if (pending != null) root.put("pending", pending)
        return root
    }

    private fun inviteCode(): String {
        val payload = "{\"v\":1,\"aud\":\"qinghe.mobile\",\"inviteId\":\"" +
            Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(16) { 9 }) +
            "\",\"hostPin\":\"" + "A".repeat(64) +
            "\",\"label\":\"电脑\",\"direct\":\"wss://192.168.1.20:48631\",\"expiresAt\":" +
            (System.currentTimeMillis() + 60_000) + ",\"relay\":false}"
        return Base64.getUrlEncoder().withoutPadding().encodeToString(payload.toByteArray(StandardCharsets.UTF_8))
    }

    private data class Session(val host: JSONObject, val wire: Any, val socket: FakeSocket)

    private class FakePorts : DeskLink.Ports {
        var stored = "{\"hosts\":[]}"
        var socket: FakeSocket? = null
        var cancelledAtSave = 0
        val saves = mutableListOf<Pair<Int, String>>()
        val dropped = mutableListOf<String>()
        private val keys = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()

        override fun route(ip: String): SocketFactory = throw IllegalStateException("network is unavailable in this test")
        override fun keys(alias: String, create: Boolean): KeyPair = keys
        override fun drop(alias: String) { dropped.add(alias) }
        override fun read(): String = stored
        override fun save(state: String) {
            cancelledAtSave = socket?.cancelCount ?: 0
            saves.add(cancelledAtSave to state)
            stored = state
        }
        override fun event(state: JSONObject) = Unit
    }

    private class FakeSocket : WebSocket {
        val sent = mutableListOf<String>()
        var cancelCount = 0

        override fun request(): Request = Request.Builder().url("https://192.168.1.20:48631/qinghe/v1").build()
        override fun queueSize(): Long = 0
        override fun send(text: String): Boolean = sent.add(text)
        override fun send(bytes: ByteString): Boolean = false
        override fun close(code: Int, reason: String?): Boolean = true
        override fun cancel() { cancelCount++ }
    }
}

@Implements(Service::class)
class ThrowingForegroundShadow : ShadowService() {
    @Implementation
    override fun startForeground(id: Int, notification: Notification) {
        throw SecurityException("foreground service denied by test")
    }

    @Implementation
    override fun startForeground(id: Int, notification: Notification, foregroundServiceType: Int) {
        throw SecurityException("foreground service denied by test")
    }
}

abstract class BackgroundShareSettingsFixture : ActivityFixture() {
    protected fun openComputers() {
        awaitText("我的")
        tap("我的")
        awaitText("连接电脑")
        tap("连接电脑")
        awaitText("切到后台后继续共享")
    }

    protected fun setBackgroundShare(enabled: Boolean) {
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[BookModel::class.java] }
        if (ui.runOnIdle { model.backgroundShare } == enabled) return
        ui.onNode(isToggleable()).performClick()
        ui.waitForIdle()
        assertTrue(ui.runOnIdle { model.backgroundShare == enabled })
    }

    protected fun assertNotificationPermissionRequested() {
        val request = requireNotNull(shadowOf(ui.activity).lastRequestedPermission)
        assertArrayEquals(
            arrayOf(Manifest.permission.POST_NOTIFICATIONS),
            request.requestedPermissions
        )
    }
}

class BackgroundShareUiTest : BackgroundShareSettingsFixture() {
    @Test
    fun settingsShowsBackgroundSwitchPermissionHintAndUpdatedCopy() {
        val app = ApplicationProvider.getApplicationContext<QingheApp>()
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[BookModel::class.java] }
        ui.runOnIdle {
            shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
            model.refreshNotificationPermission()
        }
        openComputers()
        awaitText("开启后，切到其他应用或锁屏时，电脑仍可只读查看账单、备注和统计。共享期间会显示常驻通知，随时可以断开。关闭后仅在青禾记账处于前台时共享。\n\n电脑可以读取所有账单、金额、日期、备注、分类、标签、统计和图片数量，无法修改账单或查看照片。")
        awaitText("无法显示常驻通知，建议在系统设置中允许通知")
        awaitText("允许通知")
        awaitText("通知设置")
    }
}

class BackgroundSharePermissionRequestUiTest : BackgroundShareSettingsFixture() {
    @Test
    fun turningBackgroundShareOnRequestsNotificationPermission() {
        val app = ApplicationProvider.getApplicationContext<QingheApp>()
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[BookModel::class.java] }
        ui.runOnIdle { shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS) }
        openComputers()
        setBackgroundShare(false)
        assertNull(shadowOf(ui.activity).lastRequestedPermission)

        setBackgroundShare(true)

        assertNotificationPermissionRequested()
        assertTrue(ui.runOnIdle { model.backgroundShare })
    }
}

class BackgroundSharePermissionGrantedUiTest : BackgroundShareSettingsFixture() {
    @Test
    fun turningBackgroundShareOnSkipsRequestWhenPermissionIsGranted() {
        val app = ApplicationProvider.getApplicationContext<QingheApp>()
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[BookModel::class.java] }
        ui.runOnIdle { shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS) }
        openComputers()
        setBackgroundShare(false)

        setBackgroundShare(true)

        assertNull(shadowOf(ui.activity).lastRequestedPermission)
        assertTrue(ui.runOnIdle { model.backgroundShare })
    }
}

class BackgroundSharePermissionPreAndroid13UiTest : BackgroundShareSettingsFixture() {
    @Test
    fun turningBackgroundShareOnSkipsRequestBeforeAndroid13() {
        val app = ApplicationProvider.getApplicationContext<QingheApp>()
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[BookModel::class.java] }
        ui.runOnIdle { shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS) }
        openComputers()
        setBackgroundShare(false)
        val sdk = Build.VERSION.SDK_INT
        try {
            ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", 32)
            setBackgroundShare(true)
            assertNull(shadowOf(ui.activity).lastRequestedPermission)
            assertTrue(ui.runOnIdle { model.backgroundShare })
            assertFalse(ui.runOnIdle { model.notificationDenied })
        } finally {
            ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", sdk)
        }
    }
}

class BackgroundSharePermissionDeniedUiTest : BackgroundShareSettingsFixture() {
    @Test
    fun deniedNotificationPermissionKeepsSwitchOnAndShowsSettingsHint() {
        val app = ApplicationProvider.getApplicationContext<QingheApp>()
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[BookModel::class.java] }
        ui.runOnIdle { shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS) }
        openComputers()
        setBackgroundShare(false)
        setBackgroundShare(true)
        val request = requireNotNull(shadowOf(ui.activity).lastRequestedPermission)

        ui.runOnIdle {
            ui.activity.onRequestPermissionsResult(
                request.requestCode,
                request.requestedPermissions,
                intArrayOf(PackageManager.PERMISSION_DENIED)
            )
        }
        ui.waitForIdle()

        assertTrue(ui.runOnIdle { model.backgroundShare })
        assertTrue(ui.runOnIdle { model.notificationDenied })
        assertFalse(ui.runOnIdle { ui.activity.isFinishing })
        ui.onNode(isToggleable()).assertIsOn()
        awaitText("无法显示常驻通知，建议在系统设置中允许通知")
        awaitText("允许通知")
        awaitText("通知设置")
    }
}

class BackgroundShareManualPermissionUiTest : BackgroundShareSettingsFixture() {
    @Test
    fun manualAllowNotificationStillRequestsPermission() {
        val app = ApplicationProvider.getApplicationContext<QingheApp>()
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[BookModel::class.java] }
        ui.runOnIdle {
            shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
            model.refreshNotificationPermission()
        }
        openComputers()
        awaitText("允许通知")

        tap("允许通知")

        assertNotificationPermissionRequested()
    }
}

private fun Any.field(name: String, allowMissing: Boolean = false): Any? {
    val owner = generateSequence(javaClass) { it.superclass }.firstOrNull { type ->
        try { type.getDeclaredField(name); true } catch (_: NoSuchFieldException) { false }
    }
    if (owner == null) return if (allowMissing) null else throw NoSuchFieldException(name)
    val field = owner.getDeclaredField(name)
    field.isAccessible = true
    return field.get(this)
}

private fun Any.set(name: String, value: Any?) {
    val field = javaClass.getDeclaredField(name)
    field.isAccessible = true
    field.set(this, value)
}

private fun Any.call(name: String, vararg args: Any?): Any? {
    val method = javaClass.getDeclaredMethod(name, *args.map { it!!::class.java }.toTypedArray())
    method.isAccessible = true
    return method.invoke(this, *args)
}
