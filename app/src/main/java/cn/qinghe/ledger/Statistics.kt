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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.saveable.rememberSaveable
import java.util.Locale
import kotlin.math.*

@Composable internal fun Statistics(m: BookModel, scroll: LazyListState) {
    val range = m.period
    var previous by rememberSaveable { mutableStateOf(range.name) }
    LaunchedEffect(range) {
        if (previous != range.name) scroll.scrollToItem(0)
        previous = range.name
    }
    var filter by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(horizontal=15.dp)) {
        Line(Modifier.heightIn(min=65.dp)) {
            Title("统计",size=25)
            Row(Modifier.padding(start=10.dp).clip(soft).background(paper).clickable { filter=true }.padding(12.dp),
                horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically) {
                Glyph(I.ic_slidershorizontal,"自定义筛选",17,accent)
                Text(range.name,fontSize=14.sp,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f,false))
                Glyph(I.ic_chevrondown,size=16,color=muted)
            }
        }
        val s=m.stats
        if(s==null) LinearProgressIndicator(Modifier.fillMaxWidth())
        else LazyColumn(state=scroll,verticalArrangement=Arrangement.spacedBy(14.dp),contentPadding=PaddingValues(bottom=26.dp)) {
            if(s.total.n>0) item {
                Overview(m,s.total,when { range.isYear -> "年度";range.isMonth -> "月度";range.days==1L -> "当日";else -> "区间" })
            } else item {
                EmptyBook(if(m.meta.count==0L) "账本还没有记录" else "所选日期内没有记录","记一笔",{m.start(m.statDate())}) {
                    m.meta.range?.let { Link("查看全部收支") { m.range(it) } }
                }
            }
            if(m.meta.count>0) item { Heatmap(m,s) }
            if(s.total.n>0) {
                item { Distribution(m,s) }
                item { Trend(m,s) }
                item { Tags(m,s) }
            }
        }
    }
    if(filter) RangePicker(m) { filter=false }
}
@Composable private fun RangePicker(m: BookModel, close: () -> Unit) {
    var r by remember { mutableStateOf(m.period) }
    Modal("自定义筛选", close, {
        Line {
            Link("重置为本月") { r=month(m.today) }
            Box(Modifier.weight(1f)) { Primary("应用筛选",r.days>0) { m.range(r);close() } }
        }
    }) {
        Chips {
            presets(m.today).forEach { (title,p) -> Chip(title,r==p) {r=p} }
            m.meta.range?.let { Chip("全部日期",r==it) { r=it } }
        }
        Line { Title("日期范围");Link("只看开始日") { r=Period(r.start) } }
        Chips {
            DayButton(r.start,"开始日期") { r=r.copy(start=it) }
            DayButton(r.end,"结束日期") { r=r.copy(end=it) }
        }
        if(r.days>0) Line {
            Action(I.ic_chevronleft,"前一段时间") { r.shift(-1)?.let { r=it } }
            Hint("共 ${r.days} 天")
            Action(I.ic_chevronright,"后一段时间") { r.shift(1)?.let { r=it } }
        } else Text("结束日期不能早于开始日期",color=danger)
    }
}
@Composable private fun Heatmap(m: BookModel,s: Stats) {
    val range=m.period
    val baseDay=range.start.minusDays(range.start.dayOfWeek.value-1L)
    val weeks=((range.end.toEpochDay()-baseDay.toEpochDay())/7+1).toInt()
    val peak=remember(s) { s.days.values.maxOfOrNull { it.expense } ?: 0L }
    val activeDays=remember(s) { s.days.values.count { it.expense>0 } }
    var chosen by rememberSaveable(range) {
        mutableStateOf((s.days.entries.filter { it.value.expense>0 }.maxByOrNull { it.key }?.key
            ?: m.today.coerceIn(range.start,range.end)).toEpochDay())
    }
    val selected=LocalDate.ofEpochDay(chosen)
    val row=s.days[selected] ?: Totals()
    val baseColor=base
    val accentColor=accent
    val note=if(activeDays==0) "暂无支出记录" else "$activeDays 天有支出"
    val colors=remember(baseColor,accentColor) {
        listOf(baseColor,lerp(baseColor,accentColor,.22f),lerp(baseColor,accentColor,.45f),lerp(baseColor,accentColor,.7f),accentColor)
    }
    Panel {
        Line {
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(1.dp)) {
                Title("支出热力图")
                Hint(if(weeks>6) "$note · 左右滑动" else note)
            }
            HeatLegend(colors)
        }
        if(weeks<=6) CalendarHeatGrid(range,baseDay,weeks,selected,s.days,peak,colors,m.hidden) { chosen=it.toEpochDay() }
        else key(range) {
            ContributionHeatGrid(range,baseDay,weeks,selected,s.days,peak,colors,m.hidden) { chosen=it.toEpochDay() }
        }
        HeatSelection(m,selected,row)
    }
}
private fun heatLevel(amount:Long,peak:Long):Int {
    if(amount<=0L || peak<=0L) return 0
    val ratio=(amount.toDouble()/peak).coerceIn(0.0,1.0)
    return (1+(2.999*sqrt(ratio)).toInt()).coerceIn(1,4)
}
@Composable private fun HeatLegend(colors:List<Color>) {
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(3.dp)) {
        Hint("少")
        colors.forEach { Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(it)) }
        Hint("多")
    }
}
@Composable private fun CalendarHeatGrid(
    range:Period,baseDay:LocalDate,weeks:Int,selected:LocalDate,days:Map<LocalDate,Totals>,
    peak:Long,colors:List<Color>,hidden:Boolean,pick:(LocalDate)->Unit
) {
    val shape=RoundedCornerShape(11.dp)
    Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center) {
        Column(Modifier.widthIn(max=420.dp).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                "一二三四五六日".forEach {
                    Text(it.toString(),Modifier.weight(1f),textAlign=TextAlign.Center,fontSize=11.sp,
                        fontWeight=FontWeight.Medium,color=muted)
                }
            }
            repeat(weeks) { w ->
                val first=baseDay.plusWeeks(w.toLong())
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                    repeat(7) { i ->
                        val d=first.plusDays(i.toLong())
                        if(d<range.start || d>range.end) Spacer(Modifier.weight(1f).aspectRatio(1f))
                        else {
                            val amount=days[d]?.expense ?: 0L
                            HeatCell(Modifier.weight(1f).aspectRatio(1f),d,amount,hidden,heatLevel(amount,peak),
                                d==selected,colors,shape,true,pick)
                        }
                    }
                }
            }
        }
    }
}
@Composable private fun ContributionHeatGrid(
    range:Period,baseDay:LocalDate,weeks:Int,selected:LocalDate,days:Map<LocalDate,Totals>,
    peak:Long,colors:List<Color>,hidden:Boolean,pick:(LocalDate)->Unit
) {
    val selectedWeek=((selected.toEpochDay()-baseDay.toEpochDay())/7).toInt()
    val grid=rememberLazyListState(max(0,selectedWeek-8))
    val cell=20.dp
    val gap=3.dp
    val shape=RoundedCornerShape(6.dp)
    val weekdays=listOf("一","","三","","五","","日")
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        Column(Modifier.width(cell)) {
            Spacer(Modifier.height(18.dp))
            Column(verticalArrangement=Arrangement.spacedBy(gap)) {
                repeat(7) { i ->
                    Box(Modifier.size(cell),Alignment.Center) {
                        if(weekdays[i].isNotEmpty()) Text(weekdays[i],fontSize=10.sp,color=muted)
                    }
                }
            }
        }
        LazyRow(state=grid,modifier=Modifier.weight(1f),horizontalArrangement=Arrangement.spacedBy(gap),
            contentPadding=PaddingValues(end=4.dp)) {
            items(weeks) { w ->
                val first=baseDay.plusWeeks(w.toLong())
                Column(Modifier.width(cell)) {
                    Text(weekMonthLabel(first,range,w),Modifier.height(18.dp),fontSize=9.sp,lineHeight=18.sp,
                        color=muted,maxLines=1,softWrap=false,overflow=TextOverflow.Visible)
                    Column(verticalArrangement=Arrangement.spacedBy(gap)) {
                        repeat(7) { i ->
                            val d=first.plusDays(i.toLong())
                            if(d<range.start || d>range.end) Spacer(Modifier.size(cell))
                            else {
                                val amount=days[d]?.expense ?: 0L
                                HeatCell(Modifier.size(cell),d,amount,hidden,heatLevel(amount,peak),
                                    d==selected,colors,shape,false,pick)
                            }
                        }
                    }
                }
            }
        }
    }
}
private fun weekMonthLabel(first:LocalDate,range:Period,week:Int):String {
    val visible=(0L..6L).map { first.plusDays(it) }.filter { it>=range.start && it<=range.end }
    val day=visible.firstOrNull { it.dayOfMonth==1 } ?: visible.firstOrNull().takeIf { week==0 }
    return day?.let { "${it.monthValue}月" }.orEmpty()
}
@Composable private fun HeatCell(
    modifier:Modifier,date:LocalDate,amount:Long,hidden:Boolean,level:Int,selected:Boolean,
    colors:List<Color>,shape:RoundedCornerShape,showDay:Boolean,pick:(LocalDate)->Unit
) {
    val innerShape=when {
        showDay && selected -> RoundedCornerShape(7.dp)
        showDay -> shape
        selected -> RoundedCornerShape(3.dp)
        else -> shape
    }
    val textColor=when {
        level>=4 -> MaterialTheme.colorScheme.onPrimary
        level==0 -> muted
        else -> ink
    }
    Box(modifier.clip(shape)
        .then(if(selected) Modifier.border(if(showDay) 2.dp else 1.dp,accent,shape) else Modifier)
        .semantics { contentDescription="$date 支出 "+money(amount,hidden) }
        .clickable { pick(date) },Alignment.Center) {
        Box(Modifier.fillMaxSize().padding(if(selected) (if(showDay) 3.dp else 1.5.dp) else 0.dp)
            .clip(innerShape).background(colors[level.coerceIn(0,4)]))
        if(showDay) Text(date.dayOfMonth.toString(),color=textColor,fontSize=12.sp,
            fontWeight=if(level>=3 || selected) FontWeight.Bold else FontWeight.Medium)
    }
}
@Composable private fun HeatSelection(m:BookModel,selected:LocalDate,row:Totals) {
    val enabled=row.expenses>0
    val shape=RoundedCornerShape(16.dp)
    Row(Modifier.fillMaxWidth().clip(shape)
        .background(if(enabled) tint.copy(alpha=.72f) else base,shape)
        .clickable(enabled=enabled) {
            m.drill(selected.dayText()+" · 支出",Filter(kind=OUT).range(Period(selected)))
        }.padding(horizontal=12.dp,vertical=10.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(if(enabled) accent else paper),Alignment.Center) {
            Text(selected.dayOfMonth.toString(),fontSize=14.sp,fontWeight=FontWeight.Bold,
                color=if(enabled) MaterialTheme.colorScheme.onPrimary else muted)
        }
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(1.dp)) {
            Title(selected.toString(),size=14)
            Hint(if(row.expenses==0) "当天无支出" else "${row.expenses} 笔支出 · 查看明细")
        }
        Title("¥"+money(row.expense,m.hidden),size=16)
        if(enabled) Glyph(I.ic_chevronright,size=16,color=accent)
    }
}
private val chartColors=listOf(0xff149c82,0xffffb165,0xff79a3ed,0xffad90d6,0xfff38d88,0xff70bbc5,0xffb4c772,0xff8191a1).map { Color(it) }
private fun sliceColor(i:Int)=chartColors.getOrNull(i) ?: Color.hsl((i*137%360).toFloat(),.48f,.6f)

@Composable private fun Distribution(m:BookModel,s:Stats) {
    var kind by rememberSaveable(m.period) { mutableStateOf(if(s.total.expense>0) OUT else IN) }
    val parts=remember(s,kind) { s.categories.entries.filter { it.value[kind]>0 }.sortedByDescending { it.value[kind] } }
    val sum=s.total[kind]
    fun detail(id:String) = m.drill(m.meta.categories[id]?.title.orEmpty()+" · "+kindName(kind),Filter(category=id,kind=kind).range(m.period))
    Panel {
        Line { Title("分类占比"); Kinds(kind) { kind=it } }
        if (parts.isEmpty()) NoKind(m,kind)
        else {
            Box(Modifier.align(Alignment.CenterHorizontally).size(152.dp), Alignment.Center) {
                Canvas(Modifier.fillMaxSize().padding(13.dp).pointerInput(parts,kind) {
                    detectTapGestures { p ->
                        val dx=p.x-size.width/2
                        val dy=p.y-size.height/2
                        if(abs(hypot(dx,dy)-size.width/2)>18.dp.toPx()) return@detectTapGestures
                        var angle=(atan2(dy,dx)*180/PI+450)%360
                        parts.firstOrNull { angle-=it.value[kind]*360.0/sum;angle<=0 }?.let { detail(it.key) }
                    }
                }) {
                    var pos=-90f
                    parts.forEachIndexed { i,item ->
                        val sweep=(item.value[kind]*360.0/sum).toFloat()
                        drawArc(sliceColor(i),pos,if(parts.size>1) sweep-min(2f,sweep/4) else sweep,
                            false,style=Stroke(width=16.dp.toPx()))
                        pos+=sweep
                    }
                }
                Column(horizontalAlignment=Alignment.CenterHorizontally) { Hint(kindName(kind)+"分类");Title("${parts.size} 类",size=20) }
            }
            parts.forEachIndexed { i,item ->
                Row(Modifier.fillMaxWidth().clip(soft).clickable { detail(item.key) }.padding(vertical=10.dp),
                    horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
                    Spacer(Modifier.size(11.dp).background(sliceColor(i),soft))
                    Text(m.meta.categories[item.key]?.title.orEmpty(),Modifier.weight(1f),fontSize=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                    Hint(String.format(Locale.US,"%.1f%%",item.value[kind]*100.0/sum))
                    Title(money(item.value[kind],m.hidden),size=14)
                    Glyph(I.ic_chevronright,size=15,color=muted)
                }
            }
        }
    }
}
@Composable private fun NoKind(m:BookModel,kind:String) {
    Hint("这段时间没有"+kindName(kind)+"记录")
    Link("记一笔"+kindName(kind)) { m.start(m.statDate(),kind) }
}
@Composable private fun Trend(m:BookModel,s:Stats) {
    var index by rememberSaveable(m.period) { mutableIntStateOf(if(s.total.expense>0) 0 else 1) }
    val kind=listOf(OUT,IN,"balance")[index]
    val points=remember(s,m.period) { buckets(m.period,s.days) }
    val values=points.map { it.total[kind] }
    val high=max(0L,values.max())
    val low=min(0L,values.min())
    val span=max(1.0,high.toDouble()-low)
    var picked by remember(kind,points) { mutableIntStateOf(values.indices.maxBy { abs(values[it]) }) }
    val c=accent
    val line=muted
    val warm=danger
    Panel {
        Line { Title("收支趋势",size=16);Switches(listOf("支出","收入","结余"),index) { index=it } }
        if(kind!="balance" && s.total[kind]==0L) NoKind(m,kind)
        else {
            Line {
                Hint(points[picked].period.name,Modifier.weight(1f))
                Title(money(values[picked],m.hidden),size=15)
            }
            Canvas(Modifier.fillMaxWidth().height(132.dp).pointerInput(values) {
                detectTapGestures { p -> picked=(p.x*values.size/size.width).toInt().coerceIn(values.indices) }
            }) {
                val width=size.width/values.size
                val zero=(size.height*high.toDouble()/span).toFloat()
                drawLine(line.copy(.5f),Offset(0f,zero),Offset(size.width,zero))
                values.forEachIndexed { i,v ->
                    val x=(i+.5f)*width
                    drawLine((if(v<0) warm else c).copy(if(i==picked) 1f else .52f),Offset(x,zero),
                        Offset(x,zero-(v.toDouble()/span*size.height).toFloat()),min(width*.7f,26.dp.toPx()))
                }
            }
            Line { Hint(m.period.start.dayText());Hint("点按柱形查看");Hint(m.period.end.dayText()) }
        }
    }
}
@Composable private fun Tags(m:BookModel,s:Stats) {
    Panel {
        Title("标签统计")
        if(s.tags.isEmpty()) {
            Hint("这段时间还没有带标签的账单")
            Link("记一笔") { m.start(m.statDate()) }
        } else {
            Line { Hint("标签",Modifier.weight(1f));Hint("支出",Modifier.weight(1f));Hint("收入",Modifier.weight(1f)) }
            s.tags.entries.sortedByDescending { it.value.income.toDouble()+it.value.expense }.forEach { (id,t) ->
                val label="#"+m.meta.tags[id]?.name.orEmpty()
                Line(Modifier.clip(soft).clickable { m.drill(label,Filter(tag=id).range(m.period)) }.padding(vertical=10.dp)) {
                    Title(label,Modifier.weight(1f),14)
                    Text(money(t.expense,m.hidden),Modifier.weight(1f),fontSize=13.sp)
                    Text(money(t.income,m.hidden),Modifier.weight(1f),fontSize=13.sp,color=accent)
                }
            }
            Hint("一笔账单有多个标签时，会分别计入对应标签。")
        }
    }
}
