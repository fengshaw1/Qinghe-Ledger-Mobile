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
import android.graphics.BitmapFactory
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable internal fun Editor(m: BookModel, d: Draft, action: (String) -> Unit) {
    var dialog by remember { mutableStateOf("") }
    var photo by remember { mutableIntStateOf(0) }
    fun close() { dialog = "" }
    fun back() { if (m.dirty) dialog = "discard" else m.discard() }
    BackHandler { back() }
    val compact = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 660
    val scroll = rememberScrollState()
    LaunchedEffect(d.photos.size) { if (d.photos.isNotEmpty()) scroll.scrollTo(scroll.maxValue) }
    Column(Modifier.fillMaxSize().background(paper)) {
        Line(Modifier.padding(8.dp,4.dp)) {
            Action(I.ic_x,"取消记账",click=::back)
            Kinds(d.kind,true,m::changeKind)
            if (d.id.isNotEmpty()) Action(I.ic_trash2,"删除账单",danger) { dialog="delete" }
            else Spacer(Modifier.size(42.dp))
        }
        val amount = d.amount.ifEmpty { "0" }
        val result = if (hasAmountOperator(d.amount)) evaluateAmountCents(d.amount) else null
        val dateLabel = when (d.day) {
            m.today -> "今天"
            m.today.minusDays(1) -> "昨天"
            else -> d.day.toString()
        } + " ﹀"
        Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().background(tint,rounded)
            .padding(horizontal = 14.dp, vertical = if (compact) 2.dp else 10.dp)) {
            if (!compact || amount.length > 8) Line {
                Hint((if (d.id.isEmpty()) "新增" else "编辑") + kindName(d.kind))
                Link(dateLabel) { dialog="date" }
            }
            Line {
                Row(Modifier.weight(1f),verticalAlignment = Alignment.CenterVertically) {
                    Text("¥ ", fontSize=if (compact) 18.sp else 24.sp,fontWeight=FontWeight.Bold)
                    Title(amount, size=when { amount.length>10 -> 23; compact -> 24; amount.length>8 -> 30; else -> 39 })
                    Spacer(Modifier.padding(start=4.dp).size(2.dp,if(compact) 23.dp else 31.dp).background(accent))
                }
                result?.let {
                    AmountText("= "+decimal(it), Modifier.padding(start=4.dp), size=if(compact) 13.sp else 15.sp,
                        color=if (it>0L) accent else danger)
                }
                if (compact && amount.length <= 8 && result == null) Link(dateLabel) { dialog="date" }
            }
            if (!compact) Spacer(Modifier.height(8.dp))
        }
        Column(Modifier.weight(1f).verticalScroll(scroll).padding(horizontal=16.dp)) {
            Line(Modifier.padding(top=if(compact) 0.dp else 5.dp)) {
                Title("分类")
                Row(Modifier.clip(soft).clickable { m.manager=d.kind }.padding(10.dp,12.dp),verticalAlignment=Alignment.CenterVertically) {
                    Glyph(I.ic_settings2,size=18,color=accent)
                    Text("管理",Modifier.padding(start=4.dp),fontSize=14.sp,color=accent)
                }
            }
            val categories=m.meta.choices(d.kind,d.category)
            categories.chunked(4).forEach { group ->
                Line {
                    group.forEach { c ->
                        Column(Modifier.weight(1f).clip(soft).clickable { m.updateDraft { it.copy(category=c.id) } }.padding(vertical=7.dp),
                            horizontalAlignment=Alignment.CenterHorizontally) {
                            Badge(c.emoji,c.id==d.category,46)
                            Text(c.title,Modifier.padding(top=4.dp),fontSize=13.sp,color=if(c.id==d.category) accent else muted,
                                maxLines=1,overflow=TextOverflow.Ellipsis)
                        }
                    }
                    repeat(4-group.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            if(d.tags.isNotEmpty()) Chips {
                d.tags.mapNotNull { m.meta.tags[it] }.forEach { t -> Chip("#"+t.display,true) { dialog="tags" } }
            }
            if(d.photos.isNotEmpty()) LazyRow(Modifier.padding(vertical=8.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                itemsIndexed(d.photos) { i,name ->
                    Photo(m,name,true,Modifier.size(70.dp).clip(soft).clickable { photo=i;dialog="view" })
                }
            }
        }
        HorizontalDivider(color=base)
        Line(Modifier.padding(horizontal=12.dp)) {
            Row(Modifier.weight(1f).clip(soft).clickable { dialog="note" }.padding(vertical=15.dp),verticalAlignment=Alignment.CenterVertically) {
                Glyph(I.ic_pencil,size=17,color=muted)
                Text(d.note.ifBlank { "添加备注" }, Modifier.padding(start = 4.dp),fontSize=14.sp,color=muted,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
            listOf(Triple("tags",I.ic_tag,if (d.tags.isEmpty()) "标签" else "标签 ${d.tags.size}"),Triple("photo",I.ic_camera,"图片")).forEach { (key,icon,label) ->
                Row(Modifier.clip(soft).clickable { dialog=key }.padding(8.dp,14.dp),verticalAlignment=Alignment.CenterVertically) {
                    Glyph(icon,size=17)
                    Text(label, Modifier.padding(start = 4.dp), fontSize=14.sp)
                }
            }
        }
        Keyboard(m::key)
    }
    when (dialog) {
        "discard" -> Confirm("放弃这次修改？","尚未保存的内容会丢失。","放弃修改",::close,true) { m.discard() }
        "delete" -> Confirm("删除这笔账单？","删除后，这笔收支将从账单和统计中移除。","删除",::close,true) { close();m.remove(d.id) }
        "date" -> Modal("记账日期",::close) {
            DayButton(d.day,"选择日期") { date -> m.updateDraft { it.copy(day=date) };close() }
            Chips { listOf("今天","昨天","前天").forEachIndexed { i,label ->
                Chip(label) { m.updateDraft { it.copy(day=LocalDate.now().minusDays(i.toLong())) };close() }
            } }
        }
        "note" -> {
            var memo by remember { mutableStateOf(d.note) }
            Modal("账单备注",::close,{ Primary("完成") { m.updateDraft { it.copy(note=memo) };close() } }) {
                OutlinedTextField(memo,{ if(it.length<=20000) memo=it },Modifier.fillMaxWidth(),minLines=3,maxLines=7,
                    placeholder={Text("写下这笔钱的用途…")})
                Hint("${memo.length} / 20000")
            }
        }
        "tags" -> {
            var selected by remember { mutableStateOf(d.tags) }
            var creating by remember { mutableStateOf(false) }
            Modal("选择标签",::close,{ Primary("完成 · ${selected.size}") { m.updateDraft { it.copy(tags=selected) };close() } }) {
                Chips {
                    m.meta.tags.values.forEach { t -> Chip(t.display,t.id in selected) {
                        selected=if (t.id in selected) selected-t.id else selected+t.id
                    } }
                    Chip("＋ 新建标签") { creating=true }
                }
            }
            if(creating) LabelForm(m,"tag",null,{creating=false}) { selected=selected+it;creating=false }
        }
        "photo" -> Modal("添加图片",::close) {
            Primary("拍照") { close();action("camera") }
            Primary("从相册选择") { close();action("photo") }
            Hint("完整备份 ZIP 会保存图片，CSV 不含图片。")
        }
        "view" -> Viewer(m,d,photo,::close)
    }
}

@Composable private fun Keyboard(hit: (String) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().background(base).padding(10.dp)) {
        val h = if (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 600) 44.dp else (maxWidth/6).coerceIn(46.dp,54.dp)
        @Composable fun Key(s: String, modifier: Modifier) {
            val save = s=="保存"
            val op = s=="+" || s=="−"
            Box(modifier.clip(soft).background(if(save) accent else if(op) tint else paper).clickable { hit(s) },Alignment.Center) {
                if (s=="⌫") Glyph(I.ic_delete,"退格")
                else Text(s,color=if(save) MaterialTheme.colorScheme.onPrimary else if(op) accent else ink,fontWeight=FontWeight.Bold,
                    fontSize=when(s) { "清空" -> 15.sp; "保存" -> 17.sp; "+", "−" -> 25.sp; else -> 22.sp })
            }
        }
        val fullHeight = h * 4 + 7.dp * 3
        Row(horizontalArrangement=Arrangement.spacedBy(7.dp)) {
            listOf(
                listOf("1","4","7","."),
                listOf("2","5","8","0"),
                listOf("3","6","9","00"),
                listOf("⌫","+","−","清空"),
                listOf("保存")
            ).forEach { keys ->
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(7.dp)) {
                    keys.forEach { Key(it,Modifier.fillMaxWidth().height(if(it=="保存") fullHeight else h)) }
                }
            }
        }
    }
}

@Composable internal fun Photo(m: BookModel, name: String, thumb: Boolean, modifier: Modifier) {
    var bitmap by remember(name, thumb) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    LaunchedEffect(name, thumb) {
        bitmap = withContext(Dispatchers.IO) {
            if (!name.matches(Regex(Ledger.PHOTO))) return@withContext null
            BitmapFactory.decodeFile(File(m.files.pictures,if(thumb) "thumb-$name" else name).path)?.asImageBitmap()
        }
    }
    Box(modifier,Alignment.Center) {
        val b=bitmap
        if(b==null) Glyph(I.ic_images,"图片暂不可用",color=muted)
        else Image(b,"账单图片",Modifier.fillMaxSize(), contentScale=if(thumb) ContentScale.Crop else ContentScale.Fit)
    }
}
@Composable private fun Viewer(m: BookModel,d: Draft,initial: Int,close: () -> Unit) {
    var i by remember { mutableIntStateOf(initial) }
    val bars = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)) {
        Column(Modifier.fillMaxSize().background(paper).padding(WindowInsets.safeDrawing.asPaddingValues()).padding(bottom=bars + 12.dp)) {
            Line {
                Action(I.ic_x,"关闭预览",click=close)
                Title("${i+1} / ${d.photos.size}")
                Action(I.ic_trash2,"移除图片",danger) { m.updateDraft { it.copy(photos=it.photos.filterIndexed { j, _ -> j!=i }) };close() }
            }
            key(i) {
                var zoom by remember { mutableFloatStateOf(1f) }
                var pan by remember { mutableStateOf(Offset.Zero) }
                Box(Modifier.weight(1f).clip(RoundedCornerShape(0.dp)).pointerInput(Unit) {
                    detectTapGestures { zoom=if (zoom==1f) 2f else 1f;pan=Offset.Zero }
                }.pointerInput(Unit) {
                    detectTransformGestures { _, delta, z, _ ->
                        zoom=(zoom*z).coerceIn(1f,5f)
                        val maxX=size.width*(zoom-1)/2
                        val maxY=size.height*(zoom-1)/2
                        pan=Offset((pan.x+delta.x).coerceIn(-maxX,maxX),(pan.y+delta.y).coerceIn(-maxY,maxY))
                    }
                }) {
                    Photo(m,d.photos[i],false,Modifier.fillMaxSize().graphicsLayer {
                        scaleX=zoom;scaleY=zoom;translationX=pan.x;translationY=pan.y
                    })
                }
            }
            Line {
                if(i>0) Action(I.ic_chevronleft,"上一张") { i-- } else Spacer(Modifier.size(42.dp))
                Hint("点按或双指缩放")
                if(i<d.photos.lastIndex) Action(I.ic_chevronright,"下一张") { i++ } else Spacer(Modifier.size(42.dp))
            }
        }
    }
}
