package cn.qinghe.ledger

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import org.json.JSONObject
import kotlinx.coroutines.delay

private fun timestamp(t:Long) = Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
private const val privateFile = "文件未加密，含个人收支信息，请妥善保管。"
private const val access = "开启后，切到其他应用或锁屏时，电脑仍可只读查看账单、备注和统计。共享期间会显示常驻通知，随时可以断开。关闭后仅在青禾记账处于前台时共享。\n\n电脑可以读取所有账单、金额、日期、备注、分类、标签、统计和图片数量，无法修改账单或查看照片。"

@Composable private fun Menu(icon:Int,title:String,hint:String,click:()->Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick=click).padding(12.dp,13.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
        Box(Modifier.size(34.dp).background(tint,RoundedCornerShape(11.dp)),Alignment.Center) { Glyph(icon,size=19,color=accent) }
        Text(title,fontSize=15.sp)
        Text(hint,Modifier.weight(1f),textAlign=TextAlign.End,fontSize=12.sp,color=muted)
        Glyph(I.ic_chevronright,size=15,color=muted)
    }
}
@Composable private fun SceneOption(scene:CardScene,selected:Boolean,modifier:Modifier=Modifier,pick:()->Unit) {
    val sceneAccent=accent
    val sceneBackground=tint
    val shape=RoundedCornerShape(12.dp)
    Column(
        modifier.clip(soft).clickable(onClick=pick)
            .semantics { contentDescription="卡片背景：${scene.name}" }.padding(4.dp),
        horizontalAlignment=Alignment.CenterHorizontally,
        verticalArrangement=Arrangement.spacedBy(6.dp)
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(2.25f).clip(shape).background(sceneBackground)
            .then(if(selected) Modifier.border(2.dp,sceneAccent,shape) else Modifier)) {
            Canvas(Modifier.matchParentSize()) { drawCardScene(scene.key,sceneAccent,sceneBackground) }
            if(selected) {
                Box(Modifier.align(Alignment.TopEnd).padding(5.dp).size(18.dp).clip(CircleShape).background(sceneAccent),Alignment.Center) {
                    Glyph(I.ic_check,null,12,Color.White)
                }
            }
        }
        Text(scene.name,fontSize=13.sp,fontWeight=if(selected) FontWeight.Bold else FontWeight.Normal,
            color=if(selected) sceneAccent else ink,maxLines=1)
    }
}
@Composable internal fun SettingsPage(m:BookModel,action:(String)->Unit) {
    var dialog by remember { mutableStateOf("") }
    val count=m.meta.count
    val last=m.meta.last
    val state=m.link
    val hosts=state.optJSONArray("hosts")?.length() ?: 0
    val desk=when {
        m.online -> "在线 · 只读"
        state.has("pending") -> "待核实"
        state.optString("phase")=="blocked" -> "连接已停止"
        state.optString("phase")=="offline" -> "已配对 · 离线"
        hosts>0 -> "已配对 $hosts 台"
        else -> "扫码配对"
    }
    fun close() { dialog="" }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(15.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Title("我的",Modifier.padding(vertical=7.dp),25)
        Panel {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(49.dp).background(accent,soft),Alignment.Center) { Glyph(I.ic_bookopen,size=29,color=MaterialTheme.colorScheme.onPrimary) }
                Column(Modifier.weight(1f)) { Title("青禾记账");Hint("本地账本 · 共 $count 笔") }
                Glyph(I.ic_lockkeyhole,"本地存储",17,accent)
            }
        }
        SectionLabel("账本管理")
        MenuCard {
            Menu(I.ic_layoutgrid,"分类管理","${m.meta.categories.size} 个") {m.manager=OUT}
            Menu(I.ic_tags,"标签管理","${m.meta.tags.size} 个") {m.manager="tag"}
            Menu(I.ic_monitor,"连接电脑",desk) {m.computers=true;m.command("state")}
        }
        Line {
            SectionLabel("本地备份", Modifier.weight(1f))
            Hint(if(last==0L) "尚未备份" else "上次完整备份 · "+timestamp(last))
        }
        MenuCard {
            Menu(I.ic_folderopen,"完整备份 ZIP","账单和图片") {dialog="archive"}
            Menu(I.ic_download,"导出 CSV","仅表格，不含图片") {dialog="export"}
            Menu(I.ic_upload,"导入与恢复","ZIP / CSV") {dialog="import"}
        }
        SectionLabel("外观")
        Panel {
            Line {
                Text("深色模式",fontSize=15.sp)
                val modes=listOf("auto","light","dark")
                Switches(listOf("系统","浅色","深色"),modes.indexOf(m.mode)) { m.theme("mode",modes[it]) }
            }
            Line {
                Text("主题色",fontSize=15.sp)
                Row {
                    colors.entries.forEachIndexed { i,(key,value) ->
                        val label=listOf("青禾","湖蓝","紫藤","琥珀")[i]
                        Box(Modifier.size(40.dp).clip(soft).clickable { m.theme("color",key) }.padding(5.dp)
                            .background(value,soft).semantics { contentDescription=label },Alignment.Center) {
                            if(key==m.color) Glyph(I.ic_check,"已选",18,Color.White)
                        }
                    }
                }
            }
            Line(Modifier.clip(soft).clickable { dialog="scene" }.padding(vertical=4.dp)) {
                Text("卡片背景",fontSize=15.sp)
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                    Hint(cardSceneName(m.scene))
                    Glyph(I.ic_chevronright,size=15,color=muted)
                }
            }
        }
        MenuCard {
            Menu(I.ic_info,"关于",BuildConfig.VERSION_NAME) {dialog="about"}
        }
    }
    when(dialog) {
        "archive" -> Confirm("完整备份 ZIP","$count 笔账单，包含图片、分类和标签。\n\n恢复时，请在「我的 → 导入与恢复」中选择原始 ZIP，无需解压。\n\n$privateFile","保存完整备份",::close) {
            close();action("archive")
        }
        "export" -> Modal("导出 CSV",::close) {
            Text("导出全部 $count 笔账单，可用 Excel 或 WPS 查看。仅表格数据，不含图片附件。")
            Hint(privateFile)
            Primary("保存 CSV") { close();action("export") }
            Primary("分享 CSV") { close();m.share() }
        }
        "import" -> Confirm("导入与恢复","请选择青禾记账导出的原始文件，先预览再导入。\n\nZIP 可恢复图片，无需解压。CSV 仅含表格。同一笔账单只导入一次，请优先选择 ZIP。","选择文件",::close) {
            close();action("import")
        }
        "about" -> Modal("关于",::close,{Primary("知道了",click=::close)}) {
            Title("青禾记账 ${BuildConfig.VERSION_NAME}")
            Hint("账本保存在本机，请定期备份。")
        }
        "scene" -> Modal("卡片背景",::close,{Primary("完成",click=::close)}) {
            Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                cardScenes.chunked(2).forEach { row ->
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        row.forEach { scene ->
                            SceneOption(scene,scene.key==m.scene,Modifier.weight(1f)) { m.theme("scene",scene.key); close() }
                        }
                        repeat(2-row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}
@Composable internal fun ImportPreview(m:BookModel,v:JSONObject) {
    val added=v.optInt("added")
    val skipped=v.optInt("skipped")
    val cats=v.optInt("newCategories")
    val tags=v.optInt("newTags")
    val full=v.optBoolean("full")
    Modal("导入预览",m::cancelRestore,{
        if(added+cats+tags>0) Primary("确认导入",click=m::restore)
        else Primary("知道了",click=m::cancelRestore)
    }) {
        Text(v.optString("name"),maxLines=3,overflow=TextOverflow.Ellipsis)
        Title((if(full) "ZIP" else "CSV")+" · 共 ${added+skipped} 笔账单")
        Hint(if(full) "包含 ${v.optInt("photos")} 张图片，将恢复 ${v.optInt("newPhotos")} 张" else "CSV 不含图片")
        v.optJSONArray("samples")?.objects()?.forEach { row ->
            Line {
                Hint(row.getString("day"))
                Title(row.optString("category"),Modifier.weight(1f).padding(horizontal=8.dp),14)
                AmountText(money(row.getLong("cents")*(if(row.getString("kind")==IN) 1 else -1),m.hidden), size = 14.sp)
            }
        }
        Text("将新增 $added 笔，跳过 $skipped 笔重复账单。新增 $cats 个分类、$tags 个标签。")
        Hint("账单 ID 相同时保留本机记录和图片。同类型的同名分类、同名标签会合并。")
    }
}
@Composable private fun Identity(h:JSONObject) {
    Title(h.optString("label"),size=19)
    Hint("局域网 · "+h.optString("ip"))
    Text(h.optString("fingerprint"),Modifier.fillMaxWidth().background(tint,soft).padding(12.dp),color=accent,
        fontSize=16.sp,fontWeight=FontWeight.Bold)
}
@Composable internal fun Computers(m:BookModel,action:(String)->Unit) {
    val state=m.link
    val phase=state.optString("phase")
    val review=state.optJSONObject("preview")
    val pending=review ?: state.optJSONObject("pending")
    var dialog by remember { mutableStateOf("") }
    var target by remember { mutableStateOf("") }
    fun close() { dialog="" }
    fun confirm(op:String) { close();m.command(op,target) }
    BackHandler { m.leaveDesk() }
    val scroll=rememberScrollState()
    LaunchedEffect(phase) { scroll.scrollTo(0) }
    Column(Modifier.fillMaxSize().padding(horizontal=15.dp)) {
        Row(Modifier.heightIn(min=64.dp),verticalAlignment=Alignment.CenterVertically) {
            Action(I.ic_arrowleft,"返回",click=m::leaveDesk)
            Title("连接电脑",size=21)
        }
        Column(Modifier.verticalScroll(scroll).padding(bottom=22.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
            if(state.optString("message").isNotBlank()) Text(state.optString("message"),color=danger)
            Panel {
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                        Title("切到后台后继续共享",size=17)
                        Hint(when {
                            !m.backgroundShare -> "仅前台共享"
                            m.backgroundSharing -> "后台共享中"
                            else -> "前台共享"
                        })
                    }
                    Switch(checked=m.backgroundShare,onCheckedChange={ enabled ->
                        m.setBackgroundShareEnabled(enabled)
                        if(enabled) action("notifications")
                    })
                }
                Hint(access)
                if(m.notificationDenied) {
                    Text("无法显示常驻通知，建议在系统设置中允许通知",color=danger,fontSize=13.sp)
                    Chips {
                        Link("允许通知") { action("notifications") }
                        Link("通知设置") { action("notificationSettings") }
                    }
                }
                m.serviceIssue?.let { issue ->
                    Text("无法在后台保持连接，已降级为仅前台共享：$issue",color=danger,fontSize=13.sp)
                }
            }
            if(pending!=null) {
                Panel {
                    Title(when(phase) {
                        "review" -> "核对电脑身份"
                        "checking" -> "正在验证电脑"
                        "approving" -> "等待电脑批准"
                        "saving" -> "正在保存授权"
                        "pending" -> "核实配对结果"
                        "recovering" -> "正在核实原申请"
                        else -> "正在配对"
                    })
                    Identity(pending)
                    if(state.optString("check").isNotBlank()) {
                        Hint("请在电脑上核对以下申请编号后批准")
                        Title(state.optString("check"),size=26)
                    }
                }
                Panel { Title("只读共享");Hint("电脑可以读取所有账单、金额、日期、备注、分类、标签、统计和图片数量，无法修改账单或查看照片。") }
                val id=review?.optString("handle").orEmpty()
                if(phase=="review") {
                    val expires=pending.optLong("expiresAt")
                    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
                    LaunchedEffect(expires) { while(now<expires) { delay(500);now=System.currentTimeMillis() } }
                    Text(if(now<expires) "请逐组核对指纹，配对码剩余 ${(expires-now+999)/1000} 秒" else "配对码已过期，请重新生成")
                    Primary("指纹一致，申请配对",now<expires) { m.command("confirm",id) }
                }
                if(phase=="pending") {
                    Primary("查询原申请") { m.command("recover") }
                    Link("放弃申请",danger) {dialog="abandon"}
                } else if(phase!="saving") Link(if(phase=="review") "取消" else "停止等待") {m.command("cancel",id)}
            } else {
                state.optJSONArray("hosts")?.objects()?.forEach { h ->
                    val id=h.getString("id")
                    val current=id==state.optString("active")
                    val revoked=h.optBoolean("revoked")
                    Panel {
                        Title(when {
                            revoked -> "授权已撤销"
                            !current -> "已断开"
                            m.online -> "在线 · 只读"
                            phase=="connecting" -> "连接中"
                            phase=="blocked" -> "连接已停止"
                            else -> "已配对 · 离线"
                        })
                        Identity(h)
                        if(current && m.online && state.optLong("lastRead")>0) Hint("最近读取 "+timestamp(state.optLong("lastRead")))
                        Chips {
                            if(!revoked && !current) Link("连接") {target=id;dialog="connect"}
                            if(current && !revoked) {
                                if(!m.online && phase!="connecting") Link("重连") {m.command("connect",id)}
                                Link("断开连接") {m.command("disconnect",id)}
                            }
                            Link("忘记电脑",danger) {target=id;dialog="forget"}
                        }
                    }
                }
                Panel {
                    Box(Modifier.align(Alignment.CenterHorizontally).size(78.dp).background(tint,rounded),Alignment.Center) {
                        Glyph(I.ic_monitor,size=43,color=accent)
                    }
                    Title("在电脑上查看账本",Modifier.align(Alignment.CenterHorizontally),19)
                    Hint("让手机和电脑接入同一局域网，在青禾电脑版选择「添加手机」。")
                    Primary("扫描电脑二维码") {action("scan")}
                    Link("粘贴配对码") {dialog="paste"}
                }
                Panel { Title("只读共享");Hint("电脑可以读取所有账单、金额、日期、备注、分类、标签、统计和图片数量，无法修改账单或查看照片。") }
            }
        }
    }
    when(dialog) {
        "paste" -> {
            var code by remember { mutableStateOf("") }
            Modal("粘贴配对码",::close,{Primary("核对电脑",code.isNotBlank()) {close();m.review(code,true)}}) {
                Hint("复制电脑配对页上的完整配对码或链接，长按下方输入框粘贴。")
                OutlinedTextField(code,{ code=it.take(2049) },Modifier.fillMaxWidth(),label={Text("配对码")},
                    keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),
                    visualTransformation=PasswordVisualTransformation(),singleLine=true)
            }
        }
        "connect" -> Confirm("连接这台电脑？","将停止当前连接，并允许所选电脑只读访问账本。开启后台共享时，切到后台或锁屏仍可查看，并会显示常驻通知。","允许连接",::close) {confirm("connect")}
        "forget" -> Confirm("忘记这台电脑？","将断开连接并删除手机上的配对信息。请同时在电脑端撤销本手机。","忘记电脑",::close,true) {confirm("forget")}
        "abandon" -> Confirm("放弃核实？","本机将删除此次临时密钥。若电脑已批准，请在电脑端撤销该授权。","放弃申请",::close,true) {close();m.command("abandon")}
    }
}
