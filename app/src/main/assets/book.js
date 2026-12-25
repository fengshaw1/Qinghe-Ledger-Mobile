'use strict'
let filters={},detail=null,hidden=false,listing=[],byDay={},total=0,loading=false,query={},pick,editing
const hasFilters=()=>Object.values(filters).some(Boolean)
const all={start:'1000-01-01',end:'9999-12-31'}

function hills(){
  const grove=trees=>trees.map(([x,y,f])=>`<path transform="translate(${x} ${y}) scale(${f})" d="M0 -24 L-4 -13 -2 -14 -6 -6 -3 -7 -7 0 7 0 3 -7 6 -6 2 -14 4 -13Z"/>`).join('')
  return `<svg class="hills" viewBox="0 0 360 155" preserveAspectRatio="xMaxYMid slice" aria-hidden="true">
  <defs><linearGradient id="mist"><stop stop-color="white" stop-opacity="0"/><stop offset=".46" stop-color="white" stop-opacity="0"/><stop offset=".8" stop-color="white" stop-opacity=".72"/><stop offset="1" stop-color="white"/></linearGradient>
  <mask id="right"><rect width="360" height="155" fill="url(#mist)"/></mask></defs>
  <g mask="url(#right)" fill="currentColor">
  <circle cx="280" cy="41" r="19" fill="#ffbd62"/><path d="M218 35h41m-26 5h35m40-15h32" stroke="white" stroke-width="2" stroke-linecap="round"/>
  <path d="M90 75 Q128 46 155 61 T214 54 Q238 36 263 59 Q282 73 304 51 T363 43 V94 H90" opacity=".16"/>
  <path d="M100 90 Q134 71 156 76 T216 69 Q236 57 265 69 T305 64 T362 52 V94 H100" opacity=".18"/>
  <path d="M105 92 Q156 54 212 78 Q241 92 282 77 T318 70 T362 58 V94 H105" opacity=".21"/>
  <path d="M110 94 H370 V162 H110" opacity=".11"/>
  <g opacity=".46"><path d="M274 96 Q306 89 321 81 Q345 73 368 66 V98 Z"/>
  ${grove([[293,93,.4],[301,91,.55],[308,89,.4],[314,87,.78],[321,84,.72],[328,83,.5],[333,84,1.1],[342,80,.86],[350,80,1.23],[360,79,1.44]])}</g>
  <path d="M216 98h46m-34 6h52m-69 5h34m51-6h45m-57 5h25m-58 11h62m-74 6h28m-55 12h81" fill="none" stroke="white" stroke-opacity=".88" stroke-linecap="round" stroke-width="1.6"/>
  <g transform="translate(267 112)"><path d="M-13 0 H11 L7 4 H-9Z" opacity=".9"/>
  <path d="M0 -2 H-10 L0 -20 Z" fill="#fff"/><path d="M2 -2 H9 L2 -15 Z" fill="#ffbc63"/></g>
  <g opacity=".55"><path d="M183 156 Q249 144 282 129 Q306 117 364 111 L365 160 H183Z"/>
  ${grove([[283,133,.7],[292,130,.8],[303,126,1.15],[311,124,.85],[320,122,1.4],[332,119,1.1],[350,115,1.9]])}</g>
  <g opacity=".76"><path d="M232 160 Q287 151 313 138 T369 125 V163Z"/>
  ${grove([[306,143,.61],[315,140,.84],[327,140,1.23],[336,135,1.7],[349,134,1.3],[358,130,2.26]])}</g>
  </g><path d="M217 33q4 -1 7 3q2 -5 7 -6m-27 -7q3 0 5 3q1 -4 5 -5m30 -4q3 0 5 3q1 -4 5 -5" fill="none" stroke="currentColor" stroke-linecap="round" stroke-width="1.45" opacity=".68"/>
  </svg>`
}
function overview(s,label){
  const val=c=>hidden?'••••':money(c)
  const metric=(n,c)=>`<div><div class="metricLabel">${n}</div><div class="num ${val(c).length>10?'tiny':''}">${val(c)}</div></div>`
  return `<div class="hero">${hills()}<div class="heroText">
    <div class="row heroLabel">${label}支出（元）${ib('privacy',hidden?'EyeOff':'Eye','显示或隐藏金额','','',17)}</div>
    <div class="big num" style="font-size:${Math.min(36,Math.floor(Math.min(560,innerWidth*1.26)/val(s.expense).length))}px">${val(s.expense)}</div>
    <div class="row metrics">${metric('收入',s.income)}${metric('结余',s.income-s.expense)}</div></div></div>`
}
click.privacy=()=>{hidden=!hidden;render(true)}
function header(){
  const cal=tab==='calendar',f=hasFilters()&&!cal
  if(detail)return `<div class="subhead">${ib('backStats','ArrowLeft','返回统计')}<h2 class="ellipsis">${esc(detail.name)}明细</h2><span style="width:36px"></span></div>`
  return `<div class="head"><div class="row"><h1>${cal?'日历':'账单'}</h1>
    ${btn('month','book',(f?'筛选结果':yearMonth(selected))+ico('ChevronDown',16),'monthBtn')}</div>
    <div class="row">${cal?btn('today','','今天','link'):ib('search','Search','搜索备注')+ib('filter','SlidersHorizontal','筛选','',f?'accent':'')}</div></div>`
}
function chips(){
  if(detail)return `<div class="detailRange">${filters.start} 至 ${filters.end}</div>`
  if(!hasFilters()||tab==='calendar')return ''
  const f=filters, values=[f.kind&&kindLabel(f.kind),cats[f.category]&&esc((f.kind?'':kindLabel(cats[f.category].kind)+' · ')+cats[f.category].name),tags[f.tag]&&tagName(tags[f.tag]),
    f.photo&&(f.photo==='yes'?'有图片':'无图片'),f.q&&'“'+esc(f.q)+'”',f.start||f.end?(f.start||'最早')+' 至 '+(f.end||'不限'):'全部日期'].filter(Boolean)
  return `<div class="between summary">${btn('filter','',values.join(' · '),'ellipsis')}${ib('clear','X','清除筛选','','',17)}</div>`
}
function totals(ds){return ds.reduce((t,d)=>({income:t.income+d.income,expense:t.expense+d.expense,n:t.n+d.n}),{income:0,expense:0,n:0})}
async function renderBook(keep){
  const rev=generation,cal=tab==='calendar', f=!cal&&hasFilters()
  let q=f?{...filters,start:filters.start||all.start,end:filters.end||all.end}:bounds(selected)
  const data=await api('list',q)
  if(rev!==generation)return
  byDay={};data.days.forEach(d=>byDay[d.day]=d)
  const t=totals(data.days)
  let rows=data.rows
  if(cal){
    q=bounds(selected,'day')
    rows=(await api('list',q)).rows
    if(rev!==generation)return
  }
  loading=false;query=q;listing=rows;total=cal?(byDay[selected]||{}).n||0:t.n
  const scroll=keep?$('#main').scrollTop:0
  $('#main').innerHTML=header()+chips()+(cal?calendar(t):overview(t,f?'合计':'本月'))+
    (f?`<div class="resultCount">共 ${total} 笔账单</div>`:'')+`<div id="bills">${total?grouped(rows):empty(cal,f)}</div><div id="more"></div>`
  $('#main').scrollTop=scroll
  refreshMore()
}
function refreshMore(){
  if(!$('#more'))return
  $('#more').innerHTML=listing.length<total?btn('more','','加载更多','link'):''
}
click.more=async()=>{
  if(loading||listing.length>=total)return
  loading=true
  const rev=generation
  try{
    const result=await api('list',{...query,offset:listing.length})
    if(rev!==generation)return
    const el=$('#bills'), prev=listing[listing.length-1].day
    const split=result.rows.findIndex(b=>b.day!==prev)
    const i=split<0?result.rows.length:split
    if(i)el.lastElementChild.insertAdjacentHTML('beforeend',result.rows.slice(0,i).map(bill).join(''))
    el.insertAdjacentHTML('beforeend',grouped(result.rows.slice(i)))
    listing.push(...result.rows)
    refreshMore()
  }finally{loading=false}
}
$('#main').addEventListener('scroll',()=>{
  const el=$('#main')
  if($('#more')&&el.scrollTop+el.clientHeight>el.scrollHeight-220)click.more().catch(report)
},{passive:true})
function grouped(rows){
  const out=[]
  for(let i=0;i<rows.length;){
    const day=rows[i].day,d=byDay[day],items=[]
    do{items.push(bill(rows[i++]))}while(i<rows.length&&rows[i].day===day)
    const daily=(k,c)=>c?`<span>${k} ${hidden?'•••':money(c)}</span>`:''
    out.push(`<div class="daily">${btn('add',day,`<b>${dayText(day)}</b><span>${(day.slice(0,4)!==today().slice(0,4)?day.slice(0,4)+'年':'')+cnDate(day)}</span>${ico('CirclePlus',14)}`,'day','补记 '+day)}
      <div>${daily('收',d.income)}${daily('支',d.expense)}</div></div><div class="card group">${items.join('')}</div>`)
  }
  return out.join('')
}
function bill(b){
  const c=cats[b.category],tagList=b.tags.map(id=>tags[id]).filter(Boolean)
  const labels=tagList.length?' <span class="tag ellipsis">'+tagList.map(t=>'#'+tagName(t)).join('  ')+'</span>':''
  const thumb=b.photos.length?`<img alt="账单图片" class="thumb" src="thumb-${b.photos[0]}" loading="lazy">`:''
  return btn('edit',b.id,`${badge(c)}<span class="grow info"><span class="row"><strong class="ellipsis">${esc(categoryName(c))}</strong>${labels}</span>${b.note?'<span class="note ellipsis">'+esc(b.note)+'</span>':''}</span>${thumb}<span class="num sum ${b.kind} ${b.cents>=100000000?'small':''}">${hidden?'••••':signed(b.cents,b.kind)}</span>`,'bill')
}
function notebook(){
  return `<svg class="notebook" viewBox="0 0 146 112" fill="none" aria-hidden="true">
  <ellipse cx="74" cy="98" rx="53" ry="6" fill="currentColor" opacity=".09"/>
  <g transform="rotate(-10 70 60)">
  <rect x="40" y="12" width="65" height="84" rx="10" fill="currentColor" opacity=".85"/>
  <rect x="43" y="18" width="58" height="73" rx="7" fill="var(--card)"/>
  <rect x="40" y="10" width="62" height="77" rx="9" fill="var(--tint)" stroke="currentColor" stroke-width="2.2"/>
  <path d="M49 11v75" stroke="currentColor" stroke-width="1.6"/>
  <path d="M35 28h9m-9 13h9m-9 14h9m-9 13h9" stroke="currentColor" stroke-width="3.2" stroke-linecap="round"/>
  <path d="M74 57q0-20 17-20Q91 54 74 54M74 56Q57 56 58 42Q72 42 74 56" fill="currentColor"/>
  <path d="M74 56v7" stroke="currentColor" stroke-width="2.3"/></g>
  <g transform="rotate(26 98 73)"><rect x="92" y="44" width="12" height="45" rx="3" fill="#ffbe62"/><path d="M92 52h12" stroke="#fff" stroke-width="3"/><path d="M92 89h12l-6 11z" fill="#fedaa2"/><path d="M95 95h6l-3 5z" fill="#655140"/></g>
  <path d="M20 53h10m-5-5v10m88-37h12m-6-6v12" stroke="#eab158" stroke-width="3" stroke-linecap="round"/>
  </svg>`
}
function empty(cal,f){
  if(cal)return `<div class="empty calEmpty">${meta.count?'当天还没有账单':'账本还没有记录'}${btn('add',selected,ico('Plus',16)+'补记这一天','link')}</div>`
  const title=!meta.count?'账本还没有记录':!f?'这个月还没有账单':filters.tag?'当前标签下没有匹配的账单':filters.start||filters.end?'所选日期内没有匹配的账单':'当前条件下没有记录'
  const hint=!meta.count?'从第一笔收支开始，查看每月的变化。':f?'试试其他日期、分类或标签。':'切换月份，或补记这个月的收支。'
  const clear=detail?btn('backStats','','返回统计','link'):f?btn('clear','','清除筛选','link'):''
  return `<div class="empty">${f&&meta.count?ico('Search',36):notebook()}<h3>${title}</h3>
    <p>${hint}</p><div class="emptyActions">${btn('add',f?'':selected,ico('Plus',17)+'记一笔','emptyBtn')+clear}</div></div>`
}
function calendar(t){
  const m=monthOf(selected)
  let cells=''
  for(let i=1;i<=days(m);i++){
    const day=m+'-'+pad(i), d=byDay[day]
    cells+=btn('day',day,`<b>${i}</b><small>${d&&d.expense?(hidden?'•':'−'+compact(d.expense)):''}</small><small class="positive">${d&&d.income?(hidden?'•':'+'+compact(d.income)):''}</small>`,(day===selected?'on ':'')+(day===today()?'now':''))
  }
  return `<section class="card calendar"><div class="between">${ib('moveMonth','ChevronLeft','上月','-1')}<strong>${yearMonth(selected)}</strong>${ib('moveMonth','ChevronRight','下月','1')}</div>
  <div class="dates">${'一二三四五六日'.split('').map(x=>'<span>'+x+'</span>').join('')}${'<div></div>'.repeat((toDate(m+'-01').getDay()+6)%7)}${cells}</div>
  <div class="calTotal"><span>月支出 <b>${hidden?'•••':money(t.expense)}</b></span><span>月收入 <b class="positive">${hidden?'•••':money(t.income)}</b></span></div></section>`
}
click.day=d=>{selected=d;return render(true)}
click.moveMonth=k=>click.day(step(selected,'month',+k))
click.today=()=>click.day(today())
click.month=()=>{
  pick={d:selected}
  showMonths()
}
function showMonths(){
  const y=pick.d.slice(0,4)
  sheet('选择月份',`<div class="between">${ib('moveYear','ChevronLeft','上一年','-1')}<h2>${y}年</h2>${ib('moveYear','ChevronRight','下一年','1')}</div>
  <div class="months">${Array.from({length:12},(_,i)=>btn('setMonth',y+'-'+pad(i+1),i+1+'月',+pick.d.slice(5,7)===i+1?'on':'')).join('')}</div>`,btn('setMonth',monthOf(today()),'回到本月','secondary'))
}
click.moveYear=k=>{pick.d=step(pick.d,'year',+k);showMonths()}
click.setMonth=m=>{
  closeSheet()
  const d=m===monthOf(today())?today():m+'-01'
  selected=d;filters={}
  return render()
}
click.clear=()=>{filters={};return render()}
click.search=()=>{
  sheet('搜索备注',`<input class="field" type="search" id="search" enterkeyhint="search" placeholder="输入备注关键词" value="${esc(filters.q)}">`,btn('submitQ','','搜索','primary'))
  $('#search').onkeydown=e=>{if(e.key==='Enter')click.submitQ()}
  $('#search').focus()
}
click.submitQ=()=>{filters.q=$('#search').value.trim();closeSheet();return render()}
click.filter=()=>{editing={...filters};filterSheet()}
function filterSheet(){
  const f=editing, field=(key,name,items)=>`<h3>${name}</h3><div class="chips">${[['','全部'],...items].map(([v,label])=>btn('chooseFilter',key+':'+v,label,'chip '+((f[key]||'')===v?'on':''))).join('')}</div>`
  const pos=$('.sheetBody')?$('.sheetBody').scrollTop:0
  sheet('筛选账单',`<div class="filter">
    ${field('kind','收支类型',[['expense','支出'],['income','收入']])}
    <h3>日期范围</h3><div class="row range"><input type="date" aria-label="开始日期" id="from" value="${f.start||''}"><span>至</span><input aria-label="结束日期" type="date" id="to" value="${f.end||''}"></div>
    <div class="chips">${['本月','上月','今年','不限日期'].map((x,i)=>btn('range',i,x,'chip')).join('')}</div>
    ${field('category','分类',meta.categories.filter(c=>!f.kind||f.kind===c.kind).map(c=>[c.id,esc(c.emoji+' '+(f.kind?'':kindLabel(c.kind)+' · ')+c.name)]))}
    ${field('tag','标签',meta.tags.map(t=>[t.id,tagName(t)]))}
    ${field('photo','账单图片',[['yes','有图片'],['no','无图片']])}
    <h3>备注</h3><input class="field" id="keyword" value="${esc(f.q)}" placeholder="输入关键词"></div>`,
    btn('resetF','','重置','secondary')+btn('applyF','','查看账单','primary'))
  $('.sheetBody').scrollTop=pos
  $('#from').onchange=e=>editing.start=e.target.value
  $('#to').onchange=e=>editing.end=e.target.value
  $('#keyword').oninput=e=>editing.q=e.target.value
}
click.resetF=()=>{editing={};filterSheet()}
click.range=k=>{
  Object.assign(editing,k==='3'?{start:'',end:''}:bounds(k==='1'?step(today(),'month',-1):today(),k==='2'?'year':'month'))
  filterSheet()
}
click.chooseFilter=s=>{
  const [k,v]=s.split(':')
  editing[k]=v
  if(k==='kind'&&v&&editing.category&&cats[editing.category].kind!==v)editing.category=''
  filterSheet()
}
click.applyF=()=>{
  if(editing.start&&editing.end&&editing.start>editing.end)return toast('结束日期不能早于开始日期')
  filters=editing;closeSheet();return render()
}
