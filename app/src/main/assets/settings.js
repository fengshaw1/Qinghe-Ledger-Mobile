'use strict'
const themes=[['jade','青禾','#07836a'],['blue','湖蓝','#386acf'],['violet','紫藤','#8153b6'],['orange','琥珀','#b55420']]
function menu(a,k,i,name,hint=''){
  return btn(a,k,`<span class="menuIcon">${ico(i,19)}</span><span class="grow">${name}</span><small>${esc(hint)}</small>${ico('ChevronRight',17)}`,'menu')
}
function renderMe(){
  const when=new Date(meta.last)
  const last=meta.last?local(when)+' '+pad(when.getHours())+':'+pad(when.getMinutes()):'尚未备份'
  $('#main').innerHTML=`<div class="head"><h1>我的</h1></div>
    <div class="profile card"><div class="brand">${ico('BookOpen',29)}${ico('Leaf',17)}</div>
      <div><h2>青禾记账</h2><p>本地账本 · 共 ${meta.count} 笔</p></div>
      <span class="safe">${ico('LockKeyhole',13)}本地存储</span></div>
    <div class="settingsTitle">账本管理</div>
    <section class="card menuList">${menu('manage','category','LayoutGrid','分类管理',meta.categories.length+' 个')+menu('manage','tag','Tags','标签管理',meta.tags.length+' 个')+menu('computers','','Monitor','连接电脑',deskSummary())}</section>
    <div class="settingsTitle between"><span>本地备份</span><small>上次完整备份 · ${last}</small></div>
    <section class="card menuList backupList">
      ${menu('archiveMenu','','FolderOpen','完整备份 ZIP','账单和图片')}
      ${menu('exportMenu','','Download','导出 CSV','仅表格，不含图片')}
      ${menu('importMenu','','Upload','导入与恢复','ZIP / CSV')}
    </section>
    <div class="settingsTitle">外观</div>
    <section class="card menuList">
    <div class="menu"><span class="menuIcon">${ico('Moon',19)}</span><span class="grow">深色模式</span>${strip([['auto','系统'],['light','浅色'],['dark','深色']],pref.mode,'mode','mini')}</div>
    <div class="menu"><span class="menuIcon">${ico('Palette',19)}</span><span class="grow">主题色</span>
    <div class="swatches">${themes.map(([key,label,value])=>btn('color',key,`<i style="background:${value}">${pref.color===key?ico('Check',16):''}</i>`,pref.color===key?'selected':'',label)).join('')}</div></div></section>
    <div class="footnote">账本保存在本机，请定期备份。<br>青禾记账 1.1.0</div>`
}
async function setPref(){
  theme(await api('settings',pref));renderMe()
}
click.color=k=>{pref.color=k;return setPref()}
click.mode=k=>{pref.mode=k;return setPref()}
let managerKind='expense'
click.manage=k=>{manage=k;managerKind=draft?draft.kind:'expense';renderManager()}
click.managerKind=k=>{managerKind=k;renderManager();$('#manager').scrollTop=0}
function renderManager(){
  const tag=manage==='tag',name=tag?'标签':'分类',items=tag?meta.tags:meta.categories.filter(c=>c.kind===managerKind)
  const body=items.map(t=>btn('label',t.id,(tag?'<span class="badge">'+esc(t.emoji||'#')+'</span>':badge(cats[t.id]))+
    '<span class="grow ellipsis">'+esc(tag?t.name:categoryName(t))+'</span>'+(t.historical?'<small>仅旧账</small>':'')+ico('Pencil',17),'menu')).join('')
  $('#manager').hidden=false
  $('#manager').innerHTML=`<div class="subhead">${ib('endManage','ArrowLeft','返回')}<h2>${name}管理</h2>${ib('label','Plus','新建'+name,'','accent',24)}</div>
  <div class="manageBody">
  ${tag?'':strip([['expense','支出分类'],['income','收入分类']],managerKind,'managerKind','managerSwitch')}
  <section class="card menuList">${body}</section>
  ${!items.length?'<p class="noData">还没有标签，可以用它标记旅行、家庭等开销。</p>':''}
  ${btn('label','',ico('Plus',18)+'新建'+name,'secondary newLabel')}</div>`
}
click.endManage=()=>{
  manage=null;$('#manager').hidden=true
  if(draft)displayEntry(true)
  return render(true)
}
click.label=id=>labelForm(manage==='tag',id)

function labelForm(tag,id,quick=false){
  const t=id?(tag?tags:cats)[id]:{name:'',emoji:tag?'':'📁'}
  const kind=tag?'':managerKind,name=tag?'标签':kindLabel(kind)+'分类'
  const again=()=>labelForm(tag,id,quick)
  sheet((id?'编辑':'新建')+name,`<div class="row labelFields"><input class="field" id="emoji" aria-label="表情" placeholder="表情" maxlength="32" value="${esc(t.emoji)}"><input class="field" id="name" maxlength="60" placeholder="${name}名称" value="${esc(t.name)}"></div>
  ${t.historical?'<p class="hint">此分类仅用于旧账。保存后，新建收入也可选择它。</p>':''}
  ${emojiPicker()}`,
  (id?btn('dropLabel','','删除','secondary negative'):'')+btn('putLabel','','保存','primary'),quick?tagPicker:null)
  wireEmoji()
  click.putLabel=async()=>{
    const name=$('#name').value.trim(),emoji=$('#emoji').value.trim()
    if(!name)return toast('请输入名称')
    if(emoji&&Array.from(emoji).length>12)return toast('请输入一个简短表情')
    await locked(async()=>{
      const key=await api('putLabel',{id,tag,name,emoji,kind})
      await refresh()
      closeSheet(false)
      if(quick){tempTags.push(key);tagPicker()}
      else {
        if(!tag&&draft&&draft.kind===kind&&!id)draft.category=key
        renderManager()
      }
    })
  }
  click.dropLabel=()=>{
    const options=categoriesFor(kind).filter(c=>c.id!==id)
    if(!tag&&!options.length)return toast('请至少保留一个'+name)
    sheet('删除'+name,`<p class="explain">${tag?'将移除所有账单中的这个标签，保留账单和其他标签。':'选择一个分类接收「'+esc(t.name)+'」下的全部账单。'}</p>`+
      (tag?'':`<select class="field moveTo" id="moveTo">${options.map(c=>`<option value="${c.id}">${esc(c.emoji+' '+categoryName(c))}</option>`).join('')}</select>`),
      btn('close','','取消','secondary')+btn('dropNow','','确认删除','danger'),again)
    click.dropNow=async()=>{
      const to=tag?'':$('#moveTo').value
      await api('dropLabel',{id,tag,to,kind})
      if(draft){
        if(draft.category===id)draft.category=to
        draft.tags=draft.tags.filter(k=>k!==id)
      }
      if(filters.category===id||filters.tag===id)filters={}
      await refresh();closeSheet(false);renderManager()
    }
  }
}
