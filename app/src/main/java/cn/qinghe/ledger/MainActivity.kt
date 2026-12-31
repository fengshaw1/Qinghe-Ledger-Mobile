package cn.qinghe.ledger

import android.Manifest
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager.LayoutParams.FLAG_SECURE
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.activity.viewModels
import androidx.compose.runtime.*
import androidx.core.view.WindowCompat
import java.io.File
import java.time.LocalDate

class MainActivity : ComponentActivity() {
    private val model by viewModels<BookModel>()
    private var camera = ""
    private var scanning = false
    private var incoming: String? = null
    private var notificationPermissionPending = false

    private val scan = registerForActivityResult(StartActivityForResult()) {
        if (it.resultCode == RESULT_OK) incoming = it.data?.getStringExtra("code")
        else if (it.resultCode == RESULT_FIRST_USER) model.notify("相机不可用，请粘贴配对码")
    }
    private val capture = registerForActivityResult(TakePicture()) { ok ->
        if (camera.isNotEmpty()) {
            val file = File(cacheDir, camera)
            camera = ""
            if (ok) model.photos(emptyList(), file) else file.delete()
        }
    }
    private val permission = registerForActivityResult(RequestPermission()) {
        if (it) action(if (scanning) "scan" else "camera") else model.cameraDenied = true
    }
    private val notificationPermission = registerForActivityResult(RequestPermission()) { granted ->
        notificationPermissionPending = false
        model.updateNotificationPermission(granted)
        if (!granted) model.notify("无法显示常驻通知，建议在系统设置中允许通知")
    }
    private val photo = registerForActivityResult(object : OpenMultipleDocuments() {
        override fun createIntent(context: Context, input: Array<String>): Intent =
            super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
    }) {
        if (it.isNotEmpty()) model.photos(it)
    }
    private val zip = registerForActivityResult(object : CreateDocument("application/zip") {
        override fun createIntent(context: Context, input: String): Intent =
            super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
    }) { it?.let { u -> model.export(u, true) } }
    private val csv = registerForActivityResult(object : CreateDocument("text/csv") {
        override fun createIntent(context: Context, input: String): Intent =
            super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
    }) { it?.let { u -> model.export(u, false) } }
    private val load = registerForActivityResult(object : OpenDocument() {
        override fun createIntent(context: Context, input: Array<String>): Intent =
            super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
    }) { it?.let(model::inspect) }

    private fun requestNotificationPermissionIfNeeded() {
        model.refreshNotificationPermission()
        if (notificationPermissionPending || Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        ) return
        notificationPermissionPending = true
        try {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } catch (error: Exception) {
            notificationPermissionPending = false
            throw error
        }
    }

    internal fun action(which: String) {
        try {
            when (which) {
                "settings" -> startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                "notifications" -> requestNotificationPermissionIfNeeded()
                "notificationSettings" -> {
                    val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
                    try {
                        startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
                    } catch (_: Exception) { startActivity(details) }
                }
                "photo" -> photo.launch(arrayOf("image/*"))
                "camera", "scan" -> {
                    scanning = which == "scan"
                    if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
                        permission.launch(Manifest.permission.CAMERA)
                    else if (scanning) scan.launch(Intent(this, ScanActivity::class.java))
                    else {
                        camera = "capture-${Ledger.id()}.jpg"
                        capture.launch(ExchangeProvider.uri(this, File(cacheDir, camera)))
                    }
                }
                "archive" -> zip.launch("青禾完整备份-${LocalDate.now()}.zip")
                "export" -> csv.launch("青禾账单-${LocalDate.now()}.csv")
                "import" -> load.launch(arrayOf("*/*"))
            }
        } catch (_: Exception) { model.notify("没有找到可处理此操作的应用") }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        enableEdgeToEdge()
        camera = state?.getString("camera").orEmpty()
        scanning = state?.getBoolean("scanning") ?: false
        if (state == null) receive(intent)
        setContent {
            QingheTheme(model) { dark ->
                SideEffect {
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightNavigationBars = !dark
                        isAppearanceLightStatusBars = !dark
                    }
                    if (model.computers) window.addFlags(FLAG_SECURE) else window.clearFlags(FLAG_SECURE)
                }
                if (model.ready) LaunchedEffect(Unit) { withFrameNanos { }; reportFullyDrawn() }
                LaunchedEffect(Unit) {
                    for (u in model.shares) {
                        val send = Intent(Intent.ACTION_SEND).setType("text/csv")
                            .putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        send.clipData = ClipData.newRawUri("CSV", u)
                        try { startActivity(Intent.createChooser(send, "分享账单")) }
                        catch (_: ActivityNotFoundException) { model.notify("没有可用的分享应用") }
                    }
                }
                LedgerApp(model, ::action)
            }
        }
    }
    private fun receive(i: Intent) {
        if (i.getBooleanExtra(DeskRuntime.EXTRA_OPEN_COMPUTERS, false)) {
            model.computers = true
            i.removeExtra(DeskRuntime.EXTRA_OPEN_COMPUTERS)
        }
        if (i.action == Intent.ACTION_VIEW) {
            val raw = i.dataString.orEmpty()
            incoming = if (raw.length > 2048) "" else raw.replaceFirst("qinghe-v2preview://", "qinghe://")
            intent = Intent(this, MainActivity::class.java)
        }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); receive(intent) }
    override fun onResume() {
        super.onResume()
        model.resume()
        incoming?.let { model.review(it); incoming = null }
    }
    override fun onPause() { model.pause(); super.onPause() }
    override fun onSaveInstanceState(out: Bundle) {
        out.putString("camera", camera)
        out.putBoolean("scanning", scanning)
        super.onSaveInstanceState(out)
    }
}
