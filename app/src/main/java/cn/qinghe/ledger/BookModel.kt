package cn.qinghe.ledger

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.LocalDate

internal enum class Tab(val title: String, val icon: Int) {
    BOOK("账单", R.drawable.ic_bookopen), CALENDAR("日历", R.drawable.ic_calendardays),
    STATS("统计", R.drawable.ic_chartnoaxescolumn), ME("我的", R.drawable.ic_userround)
}
internal data class Detail(val name: String, val filter: Filter)
internal data class Notice(val text: String, val undo: String? = null)

internal class BookModel(app: Application) : AndroidViewModel(app) {
    private val runtime = (app as QingheApp).runtime
    private val worker = runtime.worker
    private val io = runtime.io
    private val ledger = runtime.ledger
    val files = runtime.files
    private val prefs = app.getSharedPreferences("view", Context.MODE_PRIVATE)
    private val desk = runtime.desk

    var tab by mutableStateOf(Tab.BOOK)
        private set
    var today by mutableStateOf(LocalDate.now())
    var day by mutableStateOf(today)
        private set
    var filters by mutableStateOf(Filter())
        private set
    var detail by mutableStateOf<Detail?>(null)
        private set
    var period by mutableStateOf(month(today))
        private set
    var page by mutableStateOf<Page?>(null)
        private set
    var stats by mutableStateOf<Stats?>(null)
        private set
    var meta by mutableStateOf(Meta())
        private set
    var ready by mutableStateOf(false)
    var failure by mutableStateOf<String?>(null)
    var paging by mutableStateOf(false)
    var pageError by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var hidden by mutableStateOf(false)
    var mode by mutableStateOf(prefs.getString("mode", "auto") ?: "auto")
    var color by mutableStateOf(prefs.getString("color", "jade") ?: "jade")
    var scene by mutableStateOf(prefs.getString("scene", "landscape") ?: "landscape")
    var draft by mutableStateOf<Draft?>(null)
        private set
    private var original: Draft? = null
    val dirty get() = draft != original
    var manager by mutableStateOf<String?>(null)
    var link by mutableStateOf(JSONObject())
    val online get() = link.optString("phase") == "online"
    var backgroundShare by mutableStateOf(runtime.backgroundShareEnabled)
        private set
    var backgroundSharing by mutableStateOf(false)
        private set
    var serviceIssue by mutableStateOf<String?>(null)
        private set
    var notificationDenied by mutableStateOf(false)
        private set
    var computers by mutableStateOf(false)
    var preview by mutableStateOf<JSONObject?>(null)
    var message by mutableStateOf<String?>(null)
    var cameraDenied by mutableStateOf(false)
    val notices = Channel<Notice>(Channel.UNLIMITED)
    val shares = Channel<Uri>(Channel.BUFFERED)
    private var generation = 0L
    private var read: Job? = null
    private var refreshed = false

    init {
        viewModelScope.launch {
            var initial = true
            runtime.snapshot.collect { snapshot ->
                val wasOnline = online
                val nextOnline = snapshot.link.optString("phase") == "online"
                link = snapshot.link
                backgroundShare = snapshot.backgroundShare
                backgroundSharing = snapshot.serviceRunning
                serviceIssue = snapshot.serviceIssue
                notificationDenied = snapshot.notificationDenied
                if (!initial && !wasOnline && nextOnline) notify("已连接电脑，正在只读共享")
                initial = false
            }
        }
        reload(true)
    }

    fun setBackgroundShareEnabled(enabled: Boolean) = runtime.setBackgroundShareEnabled(enabled)
    fun refreshNotificationPermission() = runtime.refreshNotificationPermission()
    fun updateNotificationPermission(granted: Boolean) = runtime.updateNotificationPermission(granted)
    fun notify(text: String, undo: String? = null) { notices.trySend(Notice(text, undo)) }
    fun theme(key: String, value: String) {
        when (key) {
            "mode" -> mode = value
            "color" -> color = value
            "scene" -> scene = value
        }
        prefs.edit().putString(key, value).apply()
    }
    private fun reason(e: Exception) = when (e) {
        is IllegalArgumentException -> e.message?.takeIf { s -> s.any { it in '一'..'龥' } } ?: "请检查输入内容"
        is IOException, is SecurityException -> "读写失败，请检查文件权限和剩余存储空间"
        else -> "操作未完成，请检查数据与存储空间后重试"
    }

    // A cancelled SQLite read may finish on the worker. Never publish it to a new selection.
    fun reload(metadata: Boolean = false) {
        val token = ++generation
        read?.cancel()
        paging = false
        pageError = false
        failure = null
        page = null
        stats = null
        if (metadata) refreshed = false
        val date = day
        val target = tab
        val range = period
        val calendar = date.takeIf { target == Tab.CALENDAR }
        val query = detail?.filter ?: filters.takeIf { calendar == null && it != Filter() } ?: Filter().range(month(date))
        val needMeta = !refreshed
        val saved = if (!ready) prefs.getString("draft", "").orEmpty() else ""
        var pending: Draft? = null
        read = viewModelScope.launch {
            try {
                val (info, list, report) = withContext(io) {
                    val m = if (needMeta) ledger.meta().metaData() else null
                    if (m != null && saved.isNotEmpty()) pending = ledger.pendingDraft(saved, m)
                    val p = if (target == Tab.BOOK || target == Tab.CALENDAR) ledger.page(query, calendar) else null
                    Triple(m, p, if (target == Tab.STATS) ledger.summary(range) else null)
                }
                if (token != generation) return@launch
                if (info != null) {
                    meta = info
                    refreshed = true
                }
                page = list
                stats = report
                if (!ready) {
                    ready = true
                    draft = pending
                    if (saved.isNotEmpty() && pending == null) rememberDraft()
                    if (draft != null) notify("已恢复上次草稿")
                    worker.execute { files.cleanup(saved) }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (token == generation) failure = reason(e) }
        }
    }

    fun more() {
        val base = page ?: return
        if (paging || base.rows.size >= base.count) return
        val token = generation
        paging = true
        pageError = false
        viewModelScope.launch {
            try {
                val rows = withContext(io) { ledger.list(base.query.params(base.rows.size)).rows() }
                if (token == generation && page === base) {
                    if (rows.isEmpty()) pageError = true else page = base.copy(rows = base.rows + rows)
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (token == generation) pageError = true }
            finally { if (token == generation) paging = false }
        }
    }
    fun navigate(to: Tab) {
        if (to == Tab.CALENDAR && month(day) == month(today) && tab != to) day = today
        tab = to
        detail = null
        reload()
    }
    fun date(d: LocalDate) {
        if (d.year !in 1..9999) return
        day = d
        if (tab == Tab.BOOK) filters = Filter()
        reload()
    }
    fun filter(f: Filter) { filters = f; reload() }
    fun range(r: Period) { period = r; reload() }
    fun drill(name: String, f: Filter) {
        detail = Detail(name, f)
        tab = Tab.BOOK
        reload()
    }

    private fun <T> runTask(task: () -> T, done: (T) -> Unit) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try { done(withContext(io) { task() }) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { message = reason(e) }
            finally { busy = false }
        }
    }
    private fun change(op: String, data: JSONObject, done: (String) -> Unit) {
        runTask({
            val result = ledger.call(op, data)
            desk.changed()
            result.toString()
        }) { done(it); reload(true) }
    }
    fun statDate(): LocalDate {
        updateDate(LocalDate.now())
        return if (today in period.start..period.end) today else period.end
    }
    fun start(d: LocalDate? = null, kind: String = OUT) {
        if (draft != null || busy) return
        updateDate(LocalDate.now())
        edit(Draft(d ?: if (tab == Tab.CALENDAR) day else today, kind, meta.choices(kind).first().id))
    }
    fun updateDraft(change: (Draft) -> Draft) {
        if (!busy) draft = draft?.let(change)
    }
    fun key(key: String) {
        if (key == "保存") save() else updateDraft { it.copy(amount = keypad(it.amount, key)) }
    }
    fun changeKind(kind: String) = updateDraft {
        if (it.kind == kind) it else it.copy(kind = kind, category = meta.choices(kind).first().id)
    }
    fun edit(d: Draft) { if (draft == null && !busy) { original = d; draft = d } }
    fun rememberDraft() {
        if (ready) prefs.edit().putString("draft", draft?.json()?.toString()).apply()
    }
    fun discard() { original = null; draft = null; rememberDraft() }
    fun save() {
        val d = draft ?: return
        val cents = evaluateAmountCents(d.amount)
        if (cents == null) return notify("请先输入金额")
        if (cents <= 0L) return notify("金额需要大于零")
        val value = decimal(cents)
        change("save", d.copy(amount = value).json()) {
            day = d.day
            if (d.id.isEmpty()) {
                filters = Filter()
                detail = null
                if (tab != Tab.CALENDAR) tab = Tab.BOOK
            }
            discard()
            notify(if (d.id.isEmpty()) "已记一笔" else "修改已保存")
        }
    }
    fun remove(id: String) = change("delete", Ledger.obj("id", id)) { discard(); notify("已删除账单", id) }
    fun undo(id: String) = change("undo", Ledger.obj("id", id)) { notify("已恢复账单") }

    fun label(tag: Boolean, kind: String, id: String, name: String, emoji: String, to: String?, done: (String) -> Unit) {
        change(if (to == null) "putLabel" else "dropLabel",
            Ledger.obj("tag", tag, "kind", kind, "id", id, "name", name, "emoji", emoji, "to", to ?: "")) { key ->
            if (to != null) {
                if (filters.category == id || filters.tag == id) filters = Filter()
                if (detail?.filter?.let { it.category == id || it.tag == id } == true) {
                    detail = null
                    tab = Tab.STATS
                }
                draft = draft?.let { it.copy(category = if (it.category == id) to else it.category, tags = it.tags - id) }
            } else if (!tag && id.isEmpty() && draft?.kind == kind) draft = draft?.copy(category = key)
            done(key)
        }
    }

    fun photos(uris: List<Uri>, capture: File? = null) {
        runTask({ if (capture != null) listOf(files.capture(capture)) else uris.map(files::selectedPhoto) }) { names ->
            draft = draft?.let { it.copy(photos = it.photos + names) }
            rememberDraft()
        }
    }
    fun export(uri: Uri, full: Boolean) = runTask({ files.export(uri, full) }) {
        message = if (full) "完整备份已保存\n共 ${it.getInt("count")} 笔账单、${it.getInt("photos")} 张图片。"
            else "CSV 已保存\n共 ${it.getInt("count")} 笔，不含图片。"
        reload(true)
    }
    fun share() = runTask({ files.share() }) { shares.trySend(it) }
    fun inspect(uri: Uri) = runTask({ files.preview(uri) }) { preview = it }
    fun cancelRestore() { preview = null; worker.execute { files.snapshot.delete() } }
    fun restore() {
        preview = null
        runTask({ files.restore().also { desk.changed() } }) {
            message = "导入完成\n新增 ${it.optInt("added")} 笔，跳过 ${it.optInt("skipped")} 笔，恢复 ${it.optInt("newPhotos")} 张图片。" +
                "\n新增 ${it.optInt("newCategories")} 个分类、${it.optInt("newTags")} 个标签。"
            reload(true)
        }
    }

    private var dayWatch: Job? = null
    fun resume() {
        runtime.onUiForeground()
        dayWatch?.cancel()
        dayWatch = viewModelScope.launch {
            while (isActive) {
                updateDate(LocalDate.now())
                delay(30_000)
            }
        }
    }
    fun updateDate(now: LocalDate) {
        if (today != now) {
            if (day == today) day = now
            if (period == month(today)) period = month(now)
            today = now
            reload()
        }
    }
    fun pause() { dayWatch?.cancel(); rememberDraft(); runtime.onUiBackground() }
    fun review(code: String, paste: Boolean = false) {
        computers = true
        runTask({ runtime.review(code, paste) }) { link = it }
    }
    fun command(op: String, id: String = "", done: () -> Unit = {}) {
        runTask({ runtime.runCommand("desk.$op", id) }) { link = it; done() }
    }
    fun leaveDesk() {
        if (link.optString("phase") == "saving") return
        if (link.has("preview") || link.optString("phase") == "recovering")
            command("cancel", link.optJSONObject("preview")?.optString("handle").orEmpty()) { computers = false }
        else computers = false
    }

}
