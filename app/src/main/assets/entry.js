'use strict'
let original='',tempTags=[],pictureIndex=0
function remember(){ Phone.remember(draft?JSON.stringify(draft):'') }
function openDraft(record,resume=false){
  draft=record
  original=resume?'':JSON.stringify(draft)
  $('#editor').hidden=false
  displayEntry()
}
click.add=day=>newEntry(day,'expense')
function newEntry(day,kind){
  if(!day)day=tab==='calendar'?selected:today()
  openDraft({kind,day,amount:'',category:categoriesFor(kind)[0].id,note:'',tags:[],photos:[]})
}
click.edit=id=>{
  const b=listing.find(row=>row.id===id)
  const {day,category,kind,note}=b
  openDraft({id,day,category,kind,note,amount:(b.cents/100).toFixed(2),tags:b.tags.slice(),photos:b.photos.slice()})
}
function endEntry(){
  draft=null;remember()
  $('#editor').hidden=true;$('#editor').innerHTML=''
}
click.discard=()=>{
  if(JSON.stringify(draft)===original)return endEntry()
  ask('放弃这次修改？','尚未保存的内容会丢失。','放弃修改',endEntry,true)
}
click.remove=()=>ask('删除这笔账单？','删除后，这笔收支将从账单和统计中移除。','删除',async()=>{
  const id=draft.id
  await api('delete',{id})
  endEntry();await refresh();await render(true);toast('已删除账单',id)
},true)
click.undo=async id=>{
  $('#toast').hidden=true
  await api('undo',{id});await refresh();await render(true);toast('已恢复账单')
}
function displayEntry(keep=false){
  const d=draft
  const choices=categoriesFor(d.kind,d.id?d.category:null)
  if(!choices.some(c=>c.id===d.category))d.category=choices[0].id
  d.tags=d.tags.filter(k=>tags[k])
  const pos=keep&&$('.entryScroll')?$('.entryScroll').scrollTop:0
  const categories=choices.map(c=>btn('cat',c.id,badge(c)+`<span class="ellipsis">${esc(categoryName(c))}</span>`,c.id===d.category?'on':'')).join('')
  const dateLabel=d.day===today()?'今天':d.day===step(today(),'day',-1)?'昨天':d.day.slice(0,4)===today().slice(0,4)?cnDate(d.day):d.day
  const pills=d.tags.map(id=>btn('selectTags','',tagName(tags[id]),'tagPill')).join('')
  const images=d.photos.map((src,i)=>btn('picture',i,`<img src="thumb-${src}" alt="查看图片 ${i+1}">`,'imageBtn')).join('')
  const keys=['1','2','3','del','4','5','6','clear','7','8','9','save','.','0','00']
  const keypad=keys.map(v=>btn('key',v,v==='del'?ico('Delete',23):v==='clear'?'清空':v==='save'?'保存':v,'key k'+(v==='.'?'dot':v),v==='del'?'退格':'')).join('')
  $('#editor').innerHTML=`<div class="subhead">${ib('discard','X','取消记账')}${strip(selectKinds,d.kind,'type','entrySwitch')}
    ${d.id?ib('remove','Trash2','删除账单','','negative',20):'<span style="width:34px"></span>'}</div>
    <div class="entryScroll">
      <section class="amountPanel">
      <div class="between"><span>${d.id?'编辑':'新增'}${kindLabel(d.kind)}</span>${btn('entryDate','',ico('CalendarDays',16)+dateLabel+ico('ChevronDown',14),'dateBtn')}</div>
      <div class="amountLine"><span>¥</span><strong class="num" id="amount"></strong><i></i></div>
      </section>
      <div class="between catLabel"><h3>分类</h3>${btn('manage','category',ico('Settings2',15)+'管理','link')}</div>
      <div class="categories">${categories}</div>
      ${pills?'<div class="tagRow">'+pills+'</div>':''}
      ${images?'<div class="imageRow">'+images+'</div>':''}
    </div>
      <div class="entryExtras">
        ${btn('note','',ico('Pencil',17)+`<span class="ellipsis ${d.note?'':'muted'}">${esc(d.note)||'添加备注'}</span>`,'noteButton grow')}
        ${btn('selectTags','',ico('Tag',18)+'标签'+(d.tags.length?' '+d.tags.length:''),'optionBtn '+(d.tags.length?'accent':''))}
        ${btn('attach','',ico('Camera',19)+'图片','optionBtn')}
      </div>
    <section class="keypad">${keypad}</section>`
  renderAmount()
  $('.entryScroll').scrollTop=pos
  remember()
}
function renderAmount(){
  const [a,b]=draft.amount.split('.')
  const f=(a||'0').replace(/\B(?=(\d{3})+(?!\d))/g,',')+(b!==undefined?'.'+b:'')
  $('#amount').textContent=f
  $('#amount').style.fontSize=Math.min(41,Math.floor((Math.min(620,innerWidth)-95)/(f.length*.57)))+'px'
  $('#amount').classList.toggle('zero',!draft.amount)
}
click.type=k=>{
  if(draft.kind===k)return
  draft.kind=k
  draft.category=categoriesFor(k)[0].id
  displayEntry()
}
click.cat=k=>{draft.category=k;displayEntry(true)}
click.key=k=>{
  if(k==='save')return save()
  let a=draft.amount
  if(k==='del')a=a.slice(0,-1)
  else if(k==='clear')a=''
  else {
    if(k==='.'&&a.includes('.'))return
    a=(a+(k==='.'&&!a?'0.':k)).replace(/^0+(?=\d)/,'')
    if(!/^\d{1,10}(\.\d{0,2})?$/.test(a))return
  }
  draft.amount=a
  renderAmount();remember()
}
async function save(){
  if(!Number(draft.amount))return toast('请先输入金额')
  await locked(async()=>{
    await api('save',{...draft,amount:draft.amount.replace(/\.$/,'')})
    const fresh=!draft.id
    selected=draft.day
    if(fresh){filters={};detail=null;if(tab!=='calendar')tab='book'}
    endEntry()
    await refresh()
    await render(!fresh)
    toast(fresh?'已记一笔':'修改已保存')
  })
}
click.entryDate=()=>{
  sheet('记账日期',`<input id="recordDay" type="date" class="field" min="1000-01-01" max="9999-12-31" value="${draft.day}">
    <div class="quickDates">${['今天','昨天','前天'].map((v,i)=>btn('quickDay',i,v,'chip')).join('')}</div>`,btn('acceptDay','','确定','primary'))
}
click.quickDay=k=>{$('#recordDay').value=step(today(),'day',-k);click.acceptDay()}
click.acceptDay=()=>{
  const day=$('#recordDay').value
  if(!day||day<'1000-01-01'||day.length!==10)return toast('请选择有效日期')
  draft.day=day;closeSheet();displayEntry(true)
}
click.note=()=>{
  sheet('账单备注',`<textarea class="field" rows="4" id="memo" maxlength="20000" placeholder="写下这笔钱的用途…">${esc(draft.note)}</textarea>`,btn('acceptNote','','完成','primary'))
  $('#memo').focus()
  $('#memo').setSelectionRange($('#memo').value.length,$('#memo').value.length)
}
click.acceptNote=()=>{draft.note=$('#memo').value;closeSheet();displayEntry(true)}
click.selectTags=()=>{tempTags=draft.tags.slice();tagPicker()}
function tagPicker(){
  sheet('选择标签',`<div class="chips">${meta.tags.map(t=>btn('tag',t.id,tagName(t),'chip '+(tempTags.includes(t.id)?'on':''))).join('')}
    ${btn('newTag','',ico('Plus',15)+'新建标签','chip accent')}</div>`,
    btn('acceptTags','','完成'+(tempTags.length?' · '+tempTags.length:''),'primary'))
}
click.tag=(k,b)=>{
  if(tempTags.includes(k))tempTags=tempTags.filter(x=>x!==k)
  else tempTags.push(k)
  b.classList.toggle('on')
  $('.sheet footer button').textContent='完成'+(tempTags.length?' · '+tempTags.length:'')
}
click.newTag=()=>labelForm(true,'',true)
click.acceptTags=()=>{draft.tags=tempTags;closeSheet();displayEntry(true);$('.entryScroll').scrollTop=$('.entryScroll').scrollHeight}
click.attach=()=>sheet('添加图片',`<div class="photoChoices">${btn('source','camera',ico('Camera',25)+'拍照')+btn('source','photo',ico('Images',25)+'从相册选择')}</div><p class="hint">请使用完整备份 ZIP 保存图片，CSV 不含图片。</p>`)
click.source=k=>{closeSheet();remember();Phone.action(k)}
click.picture=i=>{
  pictureIndex=+i
  $('#viewer').hidden=false
  $('#viewer').innerHTML=`<div class="between">${ib('hideImage','X','关闭预览')}<span>${+i+1} / ${draft.photos.length}</span>${ib('removeImage','Trash2','移除图片')}</div><section class="picture"><img src="photo-${draft.photos[i]}" alt="点按放大账单图片"></section>
    <div class="between">${+i>0?ib('picture','ChevronLeft','上一张',+i-1):'<i></i>'}${+i+1<draft.photos.length?ib('picture','ChevronRight','下一张',+i+1):''}</div>`
  const area=$('.picture')
  area.onclick=e=>{
    const bounds=area.getBoundingClientRect()
    if(area.classList.toggle('zoom')){
      area.scrollLeft=(e.clientX-bounds.left)*2
      area.scrollTop=(e.clientY-bounds.top)*2
    }
  }
}
click.hideImage=()=>{$('#viewer').hidden=true;$('#viewer').innerHTML=''}
click.removeImage=()=>{draft.photos.splice(pictureIndex,1);click.hideImage();displayEntry(true)}
