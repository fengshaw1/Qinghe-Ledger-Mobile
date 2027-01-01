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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import cn.qinghe.ledger.R.drawable as I
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction

@Composable internal fun Overview(m: BookModel, totals: Totals, title: String) {
    val c = accent
    val bg = tint
    val hidden = m.hidden
    val main = money(totals.expense, hidden)
    Box(Modifier.fillMaxWidth().clip(rounded).background(bg)) {
        Canvas(Modifier.matchParentSize()) {
            drawCardScene(m.scene, c, bg)
            drawRect(Brush.horizontalGradient(0f to bg, .44f to bg, .81f to Color.Transparent))
        }
        Column(Modifier.padding(horizontal = 19.dp, vertical = 15.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${title}支出（元）", color = muted, fontSize = 14.sp)
                Box(Modifier.size(34.dp).clip(soft).clickable { m.hidden = !hidden }, Alignment.Center) {
                    Glyph(if (hidden) I.ic_eyeoff else I.ic_eye, "显示或隐藏金额", 17, muted)
                }
            }
            AmountText(main, size = when {main.length > 15 -> 19.sp; main.length > 10 -> 25.sp; else -> 35.sp})
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                listOf("收入" to totals.income,"结余" to totals[ "balance" ]).forEach { (name, v) ->
                    val s = money(v,hidden)
                    Column(Modifier.widthIn(min = 80.dp).weight(1f, false)) {
                        Hint(name)
                        AmountText(s, size = if (s.length > 11) 13.sp else 17.sp)
                    }
                }
            }
        }
    }
}
@Composable internal fun Book(m: BookModel, scroll: LazyListState) {
    val cal = m.tab == Tab.CALENDAR
    val detail = m.detail
    val filtered = !cal && (m.filters != Filter() || detail != null)
    var dialog by remember { mutableStateOf("") }
    LaunchedEffect(m.tab, detail, m.filters, m.day) { scroll.scrollToItem(0) }
    Column(Modifier.fillMaxSize().padding(horizontal = 15.dp)) {
        Line(Modifier.heightIn(min = 65.dp)) {
            if (detail != null) {
                Action(I.ic_arrowleft, "返回统计") { m.navigate(Tab.STATS) }
                Title(detail.name + "明细", Modifier.weight(1f), 19)
            } else {
                Title(m.tab.title, size = 25)
                SelectorPill(
                    if (filtered) "筛选结果" else m.day.monthText(),
                    Modifier.padding(start = 8.dp),
                    emphasized = filtered
                ) { dialog = "month" }
                Spacer(Modifier.weight(1f))
                if (cal) Link("今天") { m.date(m.today) }
                else {
                    Action(I.ic_search, "搜索备注") { dialog = "search" }
                    Action(I.ic_slidershorizontal, "筛选", if (filtered) accent else ink) { dialog = "filter" }
                }
            }
        }
        if (filtered) {
            val f = detail?.filter ?: m.filters
            val info = listOfNotNull(f.kind.takeIf(String::isNotEmpty)?.let(::kindName),
                m.meta.categories[f.category]?.let { it.filterText(f.kind) }, m.meta.tags[f.tag]?.display,
                f.q.takeIf(String::isNotEmpty), when (f.photo) { "yes" -> "有图片"; "no" -> "无图片"; else -> null },
                if (f.start == null && f.end == null) "全部日期" else "${f.start ?: "最早"} 至 ${f.end ?: "不限"}"
            ).joinToString(" · ")
            Line {
                Text(info, Modifier.weight(1f).clickable(enabled = detail == null) { dialog = "filter" }.padding(vertical = 8.dp),
                    fontSize = 14.sp, color = accent, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (detail == null) Action(I.ic_x, "清除筛选") { m.filter(Filter()) }
            }
        }
        val p = m.page
        if (p == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        else LazyColumn(state = scroll, contentPadding = PaddingValues(bottom = 28.dp)) {
            item {
                if (cal) Calendar(m, p)
                else Overview(m, p.total, if (filtered) "合计" else "本月")
                if (filtered) Hint("共 ${p.count} 笔账单", Modifier.padding(top = 12.dp))
            }
            if (p.count == 0) item {
                EmptyBook(when {
                    cal -> "当天还没有账单"
                    m.meta.count == 0L -> "账本还没有记录"
                    filtered -> "当前条件下没有记录"
                    else -> "这个月还没有账单"
                }, if (cal) "补记这一天" else "记一笔", { m.start(if (filtered || m.day == m.today) null else m.day) }) {
                    if (detail != null) Link("返回统计") { m.navigate(Tab.STATS) }
                    else if (filtered) Link("清除筛选") { m.filter(Filter()) }
                }
            }
            itemsIndexed(p.rows, key = { _, b -> b.id }) { i, b ->
                val first = p.rows.getOrNull(i-1)?.day != b.day
                val last = p.rows.getOrNull(i+1)?.day != b.day
                if (first) DaySummary(m, b.day, p.days.getValue(b.day))
                Bill(m, b, first, last)
            }
            if (p.rows.size < p.count) item {
                if (!m.pageError) LaunchedEffect(p.rows.size) { m.more() }
                Box(Modifier.fillMaxWidth(), Alignment.Center) {
                    Link(if (m.pageError) "加载失败，点此重试" else if (m.paging) "加载中…" else "加载更多") { m.more() }
                }
            }
        }
    }
    when (dialog) {
        "month" -> Months(m) { dialog = "" }
        "search" -> Search(m) { dialog = "" }
        "filter" -> Filters(m) { dialog = "" }
    }
}

@Composable internal fun EmptyBook(message: String, label: String, add: () -> Unit, more: @Composable () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(16.dp,30.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(75.dp).background(tint,rounded),Alignment.Center) { Glyph(I.ic_bookopen,size = 40,color = accent) }
        Title(message)
        Hint("选择其他日期，或在这里记下一笔收支。")
        Button(onClick = add,shape = soft) { Glyph(I.ic_plus,size = 18,color = MaterialTheme.colorScheme.onPrimary); Text(label) }
        more()
    }
}
@Composable private fun DaySummary(m: BookModel, d: LocalDate, t: Totals) {
    val week = when (d) { m.today -> "今天"; m.today.minusDays(1) -> "昨天"; else -> "周" + "一二三四五六日"[d.dayOfWeek.value-1] }
    Line(Modifier.padding(top = 10.dp)) {
        Row(Modifier.clip(soft).clickable { m.start(d) }.padding(vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Title(week, size = 14)
            Hint(if (d.year == m.today.year) d.dayText() else d.toString())
            Glyph(I.ic_circleplus, "补记 $d", 15, muted)
        }
        val text = listOfNotNull(t.income.takeIf { it>0 }?.let { "收 "+money(it,m.hidden) },
            t.expense.takeIf { it>0 }?.let { "支 "+money(it,m.hidden) }).joinToString("  ")
        AmountText(text, Modifier.weight(1f), size = 12.sp, weight = FontWeight.Medium, color = muted, textAlign = TextAlign.End)
    }
}
@Composable internal fun Badge(emoji: String, selected: Boolean = false, size: Int = 42) {
    val palette = listOf(Color(0xffeda53c),Color(0xff66a6f8),Color(0xfffb91b9),Color(0xff47b8a5),Color(0xffa68cf1))
    Box(Modifier.size(size.dp).background(if (selected) tint else lerp(paper, palette[Math.floorMod(emoji.hashCode(),palette.size)],.2f), soft)
        .then(if (selected) Modifier.border(1.5.dp,accent,soft) else Modifier),Alignment.Center) {
        Text(emoji.ifEmpty { "#" },fontSize = (size/2).sp, maxLines = 1)
    }
}
@Composable private fun Bill(m: BookModel, b: Draft, first: Boolean, last: Boolean) {
    val cat = m.meta.categories[b.category]
    val top = if (first) 20.dp else 0.dp
    val bottom = if (last) 20.dp else 0.dp
    val value = if (m.hidden) "••••" else (if (b.kind == OUT) "−" else "+") + money(Ledger.money(b.amount))
    Column(Modifier.clip(RoundedCornerShape(top,top,bottom,bottom)).background(paper).clickable { m.edit(b) }) {
        Row(Modifier.fillMaxWidth().padding(13.dp,12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Badge(cat?.emoji.orEmpty())
            Column(Modifier.weight(1f)) {
                Title(cat?.title.orEmpty(), size = 15)
                if (b.tags.isNotEmpty()) Text(b.tags.mapNotNull { m.meta.tags[it]?.name }.joinToString(" ") { "#$it" },
                    fontSize = 12.sp,color = accent,maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (b.note.isNotEmpty()) Text(b.note,fontSize = 13.sp,color = muted,maxLines = 1,overflow = TextOverflow.Ellipsis)
            }
            b.photos.firstOrNull()?.let { Photo(m,it,true,Modifier.size(34.dp).clip(soft)) }
            AmountText(value, color = if (b.kind == IN) accent else ink, size = if (value.length>11) 13.sp else 16.sp)
        }
        if (!last) HorizontalDivider(Modifier.padding(start = 64.dp,end = 14.dp),color = base)
    }
}

@Composable private fun Calendar(m: BookModel, p: Page) {
    val day = m.day
    val start = month(day).start
    val offset = start.dayOfWeek.value-1
    Panel {
        Line {
            Action(I.ic_chevronleft, "上月") { m.date(day.minusMonths(1)) }
            Title(day.monthText())
            Action(I.ic_chevronright,"下月") { m.date(day.plusMonths(1)) }
        }
        Line { "一二三四五六日".forEach { Text(it.toString(),Modifier.weight(1f),textAlign = TextAlign.Center,fontSize = 13.sp,color = muted) } }
        repeat((offset + day.lengthOfMonth() + 6)/7) { week ->
            Line {
                repeat(7) { col ->
                    val n = week*7+col-offset
                    if (n !in 0 until day.lengthOfMonth()) Spacer(Modifier.weight(1f))
                    else {
                        val date = start.plusDays(n.toLong())
                        val t = p.days[date] ?: Totals()
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(9.dp))
                            .background(if (date == day) tint else Color.Transparent).clickable { m.date(date) }
                            .semantics { contentDescription = date.toString() }.padding(vertical = 3.dp),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Text((n+1).toString(),color = if (date == m.today) accent else ink,fontWeight = FontWeight.Bold,fontSize = 14.sp)
                            listOf(t.expense,t.income).forEachIndexed { i,v ->
                                val display = calendarAmount(v, i == 1, m.hidden)
                                AmountText(display, size = if (display.length >= 6) 9.sp else 10.sp, lineHeight = 12.sp,
                                    weight = FontWeight.Medium, color = if (i==0) muted else accent)
                            }
                        }
                    }
                }
            }
        }
        HorizontalDivider(color = base)
        Line {
            AmountText("月支出 "+money(p.total.expense,m.hidden), Modifier.weight(1f), size = 13.sp, weight = FontWeight.Medium, color = muted)
            AmountText("月收入 "+money(p.total.income,m.hidden), Modifier.weight(1f), size = 13.sp, weight = FontWeight.Medium, color = muted)
        }
    }
}
@Composable private fun Months(m: BookModel, close: () -> Unit) {
    var y by remember { mutableIntStateOf(m.day.year) }
    Modal("选择月份",close,{ Primary("回到本月") { m.date(m.today);close() } }) {
        Line {
            Action(I.ic_chevronleft,"上一年") { if (y>1) y-- }
            Title("${y}年")
            Action(I.ic_chevronright,"下一年") { if (y<9999) y++ }
        }
        repeat(4) { row ->
            Line { repeat(3) { col ->
                val n = row*3+col+1
                Box(Modifier.weight(1f),Alignment.Center) {
                    Chip("${n}月",m.day.year==y && m.day.monthValue==n) {
                        val date = LocalDate.of(y,n,1)
                        m.date(if (date == month(m.today).start) m.today else date)
                        close()
                    }
                }
            } }
        }
    }
}
@Composable private fun Search(m: BookModel, close: () -> Unit) {
    var q by remember { mutableStateOf(m.filters.q) }
    fun apply() { m.filter(m.filters.copy(q = q.trim()));close() }
    Modal("搜索备注",close,{ Primary("搜索",click = ::apply) }) {
        OutlinedTextField(q,{ q = it },Modifier.fillMaxWidth(),placeholder = { Text("输入备注关键词") },singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),keyboardActions = KeyboardActions(onSearch = { apply() }))
    }
}
@Composable private fun Filters(m: BookModel, close: () -> Unit) {
    var f by remember { mutableStateOf(m.filters) }
    val valid = f.start == null || f.end == null || f.start!! <= f.end!!
    Modal("筛选账单", close, {
        Line {
            Link("重置") { f = Filter() }
            Box(Modifier.weight(1f)) { Primary("查看账单",valid) { m.filter(f.copy(q=f.q.trim())); close() } }
        }
    }) {
        Title("收支类型",size = 15)
        Chips {
            listOf("",OUT,IN).forEach { k ->
                Chip(if (k.isEmpty()) "全部" else kindName(k), f.kind==k) {
                    f = f.copy(kind=k,category=if (k.isEmpty() || m.meta.categories[f.category]?.kind==k) f.category else "")
                }
            }
        }
        Title("日期范围",size = 15)
        Chips {
            DayButton(f.start,"开始日期") { f=f.copy(start=it) }
            DayButton(f.end,"结束日期") { f=f.copy(end=it) }
        }
        if (!valid) Text("结束日期不能早于开始日期", color=danger)
        Chips {
            presets(m.today).filterKeys { it in listOf("本月","上月","今年") }.forEach { (key,p) ->
                Chip(key) { f=f.range(p) }
            }
            Chip("不限日期") { f=f.range(null) }
        }
        Title("分类",size = 15)
        Chips {
            Chip("全部",f.category=="") { f=f.copy(category="") }
            m.meta.categories.values.filter { f.kind=="" || it.kind==f.kind }.forEach { c ->
                Chip(c.filterText(f.kind),f.category==c.id) { f=f.copy(category=c.id) }
            }
        }
        Title("标签",size = 15)
        Chips {
            Chip("全部",f.tag=="") { f=f.copy(tag="") }
            m.meta.tags.values.forEach { t -> Chip(t.display,f.tag==t.id) { f=f.copy(tag=t.id) } }
        }
        Title("账单图片",size = 15)
        Chips {
            mapOf("" to "全部","yes" to "有图片","no" to "无图片").forEach { (k,v) -> Chip(v,f.photo==k) { f=f.copy(photo=k) } }
        }
        OutlinedTextField(f.q,{ f=f.copy(q=it) }, Modifier.fillMaxWidth(), label={Text("备注关键词")},singleLine=true)
    }
}
