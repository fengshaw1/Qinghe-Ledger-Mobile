package cn.qinghe.ledger

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import cn.qinghe.ledger.R.drawable as I
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import android.app.DatePickerDialog
import kotlinx.coroutines.launch

internal val accent @Composable get() = MaterialTheme.colorScheme.primary
internal val muted @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
internal val tint @Composable get() = MaterialTheme.colorScheme.primaryContainer
internal val paper @Composable get() = MaterialTheme.colorScheme.surface
internal val base @Composable get() = MaterialTheme.colorScheme.background
internal val ink @Composable get() = MaterialTheme.colorScheme.onSurface
internal val danger @Composable get() = MaterialTheme.colorScheme.error
internal val colors = linkedMapOf(
    "jade" to Color(0xff057460), "blue" to Color(0xff315fc1),
    "violet" to Color(0xff7c4bb2), "orange" to Color(0xffa74c18)
)
internal val soft = RoundedCornerShape(14.dp)
internal val rounded = RoundedCornerShape(22.dp)
internal val hairline @Composable get() = ink.copy(alpha = .08f)

@Composable internal fun QingheTheme(m: BookModel, content: @Composable (Boolean) -> Unit) {
    val dark = m.mode == "dark" || m.mode == "auto" && isSystemInDarkTheme()
    val primary = colors[m.color] ?: colors.getValue("jade")
    val scheme = if (dark) darkColorScheme(
        primary = lerp(primary, Color.White, .53f), onPrimary = Color(0xff10201c),
        background = Color(0xff101816), surface = Color(0xff1b2724),
        onSurface = Color(0xffedf7f3), onBackground = Color(0xffedf7f3),
        onSurfaceVariant = Color(0xffb2c7bf), primaryContainer = lerp(Color(0xff18221f), primary, .4f)
    ) else lightColorScheme(
        primary = primary, onPrimary = Color.White, background = Color(0xfff5f8f7),
        surface = Color.White, onSurface = Color(0xff14251f), onBackground = Color(0xff14251f),
        onSurfaceVariant = Color(0xff50645d), primaryContainer = lerp(Color.White, primary, .115f)
    )
    MaterialTheme(colorScheme = scheme) { content(dark) }
}

@Composable internal fun Glyph(id: Int, label: String? = null, size: Int = 21, color: Color = ink) =
    Icon(painterResource(id), label, Modifier.size(size.dp), tint = color)

@Composable internal fun Action(id: Int, label: String, color: Color = ink, click: () -> Unit) {
    Box(Modifier.size(42.dp).clip(soft).clickable(onClick = click), Alignment.Center) { Glyph(id, label, 21, color) }
}
@Composable internal fun Title(s: String, modifier: Modifier = Modifier, size: Int = 17) {
    Text(s, modifier, fontSize = size.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
}
@Composable internal fun Hint(s: String, modifier: Modifier = Modifier) = Text(s, modifier, fontSize = 13.sp, lineHeight = 20.sp, color = muted)
@Composable internal fun SectionLabel(s: String, modifier: Modifier = Modifier) {
    Text(s, modifier, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = muted)
}
@Composable internal fun AmountText(
    text: String,
    modifier: Modifier = Modifier,
    size: TextUnit = 14.sp,
    weight: FontWeight = FontWeight.Bold,
    color: Color = ink,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified
) {
    Text(text, modifier, color = color, fontSize = size, fontWeight = weight, textAlign = textAlign,
        lineHeight = lineHeight, maxLines = 1, overflow = TextOverflow.Ellipsis,
        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"))
}
@Composable internal fun SelectorPill(
    text: String,
    modifier: Modifier = Modifier,
    icon: Int? = null,
    iconLabel: String? = null,
    emphasized: Boolean = false,
    click: () -> Unit
) {
    Row(
        modifier.clip(soft).background(paper).border(1.dp, hairline, soft)
            .clickable(onClick = click).padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) Glyph(icon, iconLabel, 17, accent)
        Text(text, fontSize = 14.sp, color = if (emphasized) accent else ink, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Glyph(I.ic_chevrondown, size = 16, color = muted)
    }
}
@Composable internal fun MenuCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier.fillMaxWidth().shadow(1.dp, rounded, clip = false).clip(rounded)
            .background(paper).border(1.dp, hairline, rounded),
        content = content
    )
}
@Composable internal fun Link(s: String, color: Color = accent, click: () -> Unit) {
    Text(s, Modifier.clip(soft).clickable(onClick = click).padding(9.dp, 11.dp),
        fontSize = 14.sp, color = color, fontWeight = FontWeight.SemiBold)
}
@Composable internal fun Chip(s: String, selected: Boolean = false, click: () -> Unit) {
    Text(s, Modifier.clip(soft).background(if (selected) tint else base)
        .then(if (selected) Modifier.border(1.dp, accent, soft) else Modifier)
        .clickable(onClick = click).padding(12.dp, 10.dp), color = if (selected) accent else muted,
        fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
}
@Composable internal fun Primary(s: String, enabled: Boolean = true, destructive: Boolean = false, click: () -> Unit) {
    Button(onClick = click, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = enabled, shape = soft,
        colors = ButtonDefaults.buttonColors(containerColor = if (destructive) danger else accent,
            contentColor = if (destructive) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary)) {
        Text(s, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}
@Composable internal fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().shadow(1.dp, rounded, clip = false).clip(rounded)
            .background(paper).border(1.dp, hairline, rounded).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp), content = content
    )
}
@Composable internal fun Line(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, content = content)
}
@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun Chips(content: @Composable () -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)) { content() }
}
@Composable internal fun Switches(values: List<String>, selected: Int, large: Boolean = false, pick: (Int) -> Unit) {
    Row(Modifier.background(base, soft).padding(4.dp)) {
        values.forEachIndexed { i, value ->
            val active = i == selected
            Text(value, Modifier.clip(RoundedCornerShape(10.dp)).background(if (active) paper else Color.Transparent)
                .clickable { pick(i) }.padding(if (large) 20.dp else 10.dp, 8.dp),
                color = if (active) accent else muted, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                fontSize = if (large) 16.sp else 14.sp)
        }
    }
}
@Composable internal fun Kinds(k: String, large: Boolean = false, pick: (String) -> Unit) =
    Switches(listOf("支出","收入"), if (k == OUT) 0 else 1, large) { pick(if (it == 0) OUT else IN) }

@Composable internal fun Modal(title: String, close: () -> Unit, footer: @Composable ColumnScope.() -> Unit = {},
                               body: @Composable ColumnScope.() -> Unit) {
    val bars = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // A floating window can report only the part of the IME above the navigation bar.
        // Reserve the host bar separately, even when the dialog covers that bar.
        Box(Modifier.fillMaxSize().padding(WindowInsets.safeDrawing.asPaddingValues())
            .padding(bottom = bars + 12.dp).padding(12.dp), Alignment.BottomCenter) {
            Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().clip(rounded).background(paper).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Line { Title(title, Modifier.weight(1f), 19); Action(I.ic_x, "关闭", click = close) }
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp), content = body)
                footer()
            }
        }
    }
}
@Composable internal fun Confirm(title: String, text: String, button: String, cancel: () -> Unit, destructive: Boolean = false, ok: () -> Unit) {
    Modal(title, cancel, { Primary(button, destructive = destructive, click = ok) }) { Text(text, lineHeight = 24.sp) }
}
@Composable internal fun DayButton(d: LocalDate?, placeholder: String, pick: (LocalDate) -> Unit) {
    val ctx = LocalContext.current
    val dark = ink.red > .5
    Chip(d?.toString() ?: placeholder, d != null) {
        val initial = d ?: LocalDate.now()
        val theme = if (dark) android.R.style.Theme_Material_Dialog_Alert else android.R.style.Theme_Material_Light_Dialog_Alert
        DatePickerDialog(ctx, theme, { _, y, month, day -> pick(LocalDate.of(y, month+1, day)) },
            initial.year, initial.monthValue-1, initial.dayOfMonth).apply {
            datePicker.minDate = -62135596800000L
            datePicker.maxDate = 253402214400000L
            show()
        }
    }
}

@Composable internal fun LedgerApp(m: BookModel, action: (String) -> Unit) {
    val toast = remember { SnackbarHostState() }
    LaunchedEffect(m.tab, m.detail) { toast.currentSnackbarData?.dismiss() }
    LaunchedEffect(m.draft != null) { if (m.draft != null) toast.currentSnackbarData?.dismiss() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(m) {
        for (notice in m.notices) {
            toast.currentSnackbarData?.dismiss()
            launch {
                val r = toast.showSnackbar(notice.text, if (notice.undo != null) "撤销" else null, duration = SnackbarDuration.Short)
                if (r == SnackbarResult.ActionPerformed) notice.undo?.let(m::undo)
            }
        }
    }
    val reportState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val reportScroll = rememberLazyListState()
    val bookScroll = rememberLazyListState()
    val selectedTab = m.tab
    val detail = m.detail
    val currentDraft = m.draft
    val managing = m.manager
    val root = !m.computers && managing == null && currentDraft == null
    BackHandler(root && (detail != null || m.tab != Tab.BOOK || m.filters != Filter())) {
        when {
            detail != null -> m.navigate(Tab.STATS)
            m.tab != Tab.BOOK -> m.navigate(Tab.BOOK)
            else -> m.filter(Filter())
        }
    }
    Surface(Modifier.fillMaxSize(), color = base) {
        Box(Modifier.safeDrawingPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.widthIn(max = 640.dp).fillMaxSize()) {
                when {
                    m.computers -> Computers(m, action)
                    managing != null -> Manager(m, managing)
                    currentDraft != null -> Editor(m, currentDraft, action)
                    else -> Column {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            when {
                                m.failure != null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Hint(m.failure.orEmpty()); Link("重新加载") { m.reload(true) }
                                }
                                !m.ready -> CircularProgressIndicator()
                                selectedTab == Tab.ME -> SettingsPage(m, action)
                                selectedTab == Tab.STATS -> reportState.SaveableStateProvider("report") { Statistics(m, reportScroll) }
                                else -> Book(m, bookScroll)
                            }
                        }
                        if (m.ready) Navigation(m) { t ->
                            if (t == m.tab && detail == null) {
                                scope.launch { (if (t == Tab.STATS) reportScroll else bookScroll).scrollToItem(0) }
                            } else m.navigate(t)
                        }
                    }
                }
                SnackbarHost(toast, Modifier.align(Alignment.BottomCenter).padding(bottom = if (root) 72.dp else 0.dp))
            }
        }
    }
    if (m.cameraDenied) Confirm("相机权限未开启", "可从相册选图或粘贴配对码，也可以在系统设置中开启相机权限。",
        "打开设置", { m.cameraDenied = false }) { m.cameraDenied = false; action("settings") }
    m.preview?.let { ImportPreview(m, it) }
    m.message?.let { Confirm("青禾记账", it, "知道了", { m.message = null }) { m.message = null } }
    if (m.busy) Dialog(onDismissRequest = {}) { CircularProgressIndicator() }
}

@Composable private fun Navigation(m: BookModel, tap: (Tab) -> Unit) {
    Column(Modifier.fillMaxWidth().background(paper)) {
        HorizontalDivider(color = hairline)
        Line(Modifier.padding(horizontal = 4.dp, vertical = 6.dp)) {
            Tab.entries.forEach { t ->
                if (t == Tab.STATS) Box(Modifier.size(54.dp).shadow(2.dp, RoundedCornerShape(18.dp), clip = false)
                    .clip(RoundedCornerShape(18.dp)).background(accent)
                    .clickable { m.start() }, Alignment.Center) { Glyph(I.ic_plus, "记一笔", 30, MaterialTheme.colorScheme.onPrimary) }
                val active = m.tab == t || t == Tab.ME && m.online
                val c = if (active) accent else muted
                Column(Modifier.weight(1f).clip(soft).clickable { tap(t) }.padding(vertical = 5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Glyph(t.icon, color = c, size = 23)
                    Text(if (t == Tab.ME && m.online) "共享中" else t.title, fontSize = 12.sp, color = c,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
                    Spacer(Modifier.size(16.dp, 3.dp).clip(RoundedCornerShape(2.dp))
                        .background(if (active) c else Color.Transparent))
                }
            }
        }
    }
}
