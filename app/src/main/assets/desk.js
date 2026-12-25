'use strict'
icons.Monitor='<rect x="2" y="3.5" width="20" height="13.5" rx="2.5"/><path d="M12 17v4m-5 0h10"/>'
icons.Scan='<path d="M3 8V5a2 2 0 0 1 2-2h3m8 0h3a2 2 0 0 1 2 2v3M3 16v3a2 2 0 0 0 2 2h3m8 0h3a2 2 0 0 0 2-2v-3M3 12h18M8 8h2m4 8h2"/>'
let desk={phase:'idle',active:'',hosts:[]},deskTimer
const online=()=>desk.phase==='online'
const deskSummary=()=>online()?'在线 · 只读':desk.pending?'待核实':desk.phase==='blocked'?'连接已停止':desk.phase==='offline'?'已配对 · 离线':desk.hosts.length?'已配对 '+desk.hosts.length+' 台':'扫码配对'
function deskUpdate(s){
  const first=!online()&&s.phase==='online'
  const reset=desk.phase!==s.phase
  desk=s
  const link=$('[data-a="computers"] small')
  if(link)link.textContent=deskSummary()
  document.body.classList.toggle('sharing',online())
  const nav=$('[data-a="tab"][data-k="me"] span')
  if(nav)nav.textContent=online()?'共享中':'我的'
  if(!$('#computers').hidden){
    drawDesk()
    if(reset)$('#computers').scrollTop=0
  }
  if(first)toast('已连接电脑，正在只读共享')
}
function showDesk(s){
  if(!$('#shade').hidden)closeSheet()
  $('#computers').hidden=false
  $('#computers').scrollTop=0
  Phone.action('protect')
  deskUpdate(s)
}
click.computers=async()=>showDesk(await api('desk.state'))
click.leaveDesk=async()=>{
  if(desk.phase==='saving')return
  if(desk.preview||desk.phase==='recovering')await click.stopPair()
  $('#computers').hidden=true
  $('#computers').innerHTML=''
  clearInterval(deskTimer)
  Phone.action('unprotect')
}
const deskCmd=async(op,id)=>deskUpdate(await api('desk.'+op,{id}))
click.scanDesk=()=>Phone.action('scan')
click.stopPair=()=>deskCmd('cancel',desk.preview?desk.preview.handle:'')
click.approveDesk=id=>deskCmd('confirm',id)
click.retryDesk=id=>deskCmd('connect',id)
click.stopDesk=id=>deskCmd('disconnect',id)
click.recoverDesk=()=>deskCmd('recover')
click.switchDesk=id=>ask('连接这台电脑？','将停止当前连接，允许所选电脑在本应用处于前台时只读访问账本。','允许连接',()=>deskCmd('connect',id))
click.forgetDesk=id=>ask('忘记这台电脑？','将断开连接并删除手机上的配对信息。请同时在电脑的设备列表中撤销本手机。','忘记电脑',()=>deskCmd('forget',id),true)
click.abandonDesk=()=>ask('放弃核实？','本机将删除此次临时密钥。若电脑已批准，请在电脑端撤销该授权。','放弃申请',()=>deskCmd('abandon'),true)
click.pasteDesk=()=>{
  sheet('粘贴配对码','<p class="explain">复制电脑配对页上的完整配对码或链接，长按下方输入框粘贴。</p><input type="password" class="field pairCode" maxlength="2049" id="pairCode" placeholder="粘贴配对码" autocomplete="off" autocapitalize="off" spellcheck="false" aria-label="配对码">',
    btn('close','','取消','secondary')+btn('checkCode','','核对电脑','primary'))
  $('#pairCode').focus()
}
click.checkCode=async()=>{
  const code=$('#pairCode').value
  if(!code.trim())return toast('请先粘贴配对码')
  $('#pairCode').value=''
  closeSheet()
  deskUpdate(await api('desk.review',{code}))
}
function cameraDenied(scan){
  sheet('相机权限未开启','<p class="explain">'+(scan?'可以改用配对码，也可以在系统设置中允许使用相机后重新扫码。':'拍照需要相机权限，也可以从相册选择已有图片。')+'</p>',
    btn(scan?'pasteDesk':'close','',scan?'粘贴配对码':'取消','secondary')+btn('cameraSettings','','打开设置','primary'))
}
click.cameraSettings=()=>{closeSheet();Phone.action('cameraSettings')}
function deskArt(){
  return `<svg class="deskArt" viewBox="0 0 196 102" fill="none" stroke="currentColor" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
    <ellipse cx="98" cy="91" rx="90" ry="7" fill="currentColor" opacity=".08" stroke="none"/>
    <path d="M108 74l-2 14h28l-2-14M97 89h46"/>
    <rect x="58" y="9" width="122" height="67" rx="8" fill="var(--card)"/>
    <path d="M59 64h120"/><g transform="translate(105 23)"><rect width="11" height="11" rx="2"/><rect x="18" width="11" height="11" rx="2"/><rect y="18" width="11" height="11" rx="2"/><path d="M18 18h4v6h7m0-6v1M18 29h4m7 0h0"/></g>
    <g transform="rotate(-8 42 61)"><rect x="22" y="26" width="39" height="65" rx="7" fill="var(--tint)"/><path d="M38 33h8m-6 51h4M32 59l6 6 13-14"/></g>
    <path d="M6 40h5m-2-3v6m172 40h6m-3-3v6" stroke="#d79533"/>
    <path d="M65 44q14-12 29-4" stroke-dasharray="2 5"/>
  </svg>`
}
function deskDetails(c){
  return `<h2>${esc(c.label)}</h2><p>局域网 · ${esc(c.ip)}</p><div class="finger">${esc(c.fingerprint)}</div>`
}
function hostCard(h){
  const current=desk.active===h.id
  const state=h.revoked?'授权已撤销':!current?'已断开':({online:'在线 · 只读',connecting:'连接中',blocked:'连接已停止',offline:'已配对 · 离线'}[desk.phase]||'已配对 · 离线')
  let actions=''
  if(!h.revoked){
    if(!current)actions=btn('switchDesk',h.id,'连接','link')
    else{
      if(!online()&&desk.phase!=='connecting')actions=btn('retryDesk',h.id,'重连','link')
      actions+=btn('stopDesk',h.id,'断开连接','link')
    }
  }
  const at=new Date(desk.lastRead)
  const read=current&&online()&&desk.lastRead?'最近读取 '+pad(at.getHours())+':'+pad(at.getMinutes()):''
  return `<section class="card host">
    <div class="between"><span class="row">${ico('Monitor',19)}<strong>${state}</strong></span><small>${read}</small></div>
    ${deskDetails(h)}<div class="hostActions">${actions+btn('forgetDesk',h.id,'忘记电脑','link negative')}</div>
  </section>`
}
function drawDesk(){
  clearInterval(deskTimer)
  const d=desk,preview=d.preview,c=preview||d.pending
  const access='允许电脑读取全部账单、金额、日期、备注、分类、标签和统计，以及图片数量。电脑无法修改账单或查看照片。'
  let body=''
  if(c){
    const review=d.phase==='review',recheck=d.phase==='pending'
    const heading={review:'核对电脑身份',checking:'正在验证电脑',approving:'等待电脑批准',saving:'正在保存授权',pending:'核实配对结果',recovering:'正在核实原申请'}[d.phase]||'正在配对'
    body=`<section class="card deskIntro"><div class="deskRound">${ico('Monitor',29)}</div>
      <div class="stepTitle">${heading}</div>${deskDetails(c)}
      ${review?'<p>请逐组核对电脑显示的指纹</p><strong id="ttl" role="timer"></strong>':''}
      ${d.check?'<p>请在电脑上核对以下申请编号后批准</p><strong class="checkCode">'+esc(d.check)+'</strong>':''}
      ${d.message?'<p class="negative">'+esc(d.message)+'</p>':''}
      </section><div class="deskInfo"><h3>只读共享</h3><p>${access}</p><p>配对后，青禾记账回到前台时会自动重连。你可以随时断开。</p></div>`
    if(review)body+=btn('approveDesk',c.handle,'指纹一致，申请配对','primary full')
    if(recheck)body+=btn('recoverDesk','','查询原申请','primary full')+btn('abandonDesk','','放弃申请','link full negative')
    else if(d.phase!=='saving')body+=btn('stopPair','',review?'取消':'停止等待','link full')
  }else{
    if(d.message)body+=`<div class="deskWarning" role="status">${ico('Info',18)}<span>${esc(d.message)}</span></div>`
    if(d.hosts.length)body+=`<h3 class="deskLabel">我的电脑</h3>`+d.hosts.map(hostCard).join('')
    body+=`<section class="card deskIntro">${d.hosts.length?'':deskArt()}
      <h2>${d.hosts.length?'添加或重新配对':'在电脑上查看账本'}</h2>
      <p>让手机和电脑接入同一局域网<br>在青禾电脑版选择「添加手机」</p>
      ${btn('scanDesk','',ico('Scan',20)+'扫描电脑二维码','primary full')}
      ${btn('pasteDesk','','粘贴配对码','link full')}</section>
      <div class="deskInfo"><h3>${ico('LockKeyhole',16)}只读共享</h3><p>${access}</p>
      <p>仅在应用处于前台时共享。切到后台暂停，回到前台自动重连。点击断开连接可停止自动重连。</p></div>`
  }
  $('#computers').innerHTML=`<div class="subhead">${ib('leaveDesk','ArrowLeft','返回')}<h2>连接电脑</h2><span style="width:34px"></span></div><div class="deskBody">${body}</div>`
  if(preview&&d.phase==='review'){
    const tick=()=>{
      const left=Math.ceil((preview.expiresAt-Date.now())/1000)
      $('#ttl').textContent=left>0?'配对码剩余 '+left+' 秒':'配对码已过期，请重新生成'
      $('[data-a=approveDesk]').disabled=left<=0
    }
    tick();deskTimer=setInterval(tick,500)
  }
}
