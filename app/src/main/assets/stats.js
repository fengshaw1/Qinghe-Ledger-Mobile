'use strict'
let statsRange=bounds(today()),statKind='expense',lineKind='expense',stat={},point=null,beforeDetail
const palette=['#159e83','#ffb36b','#80a7ed','#ac91d6','#f48d87','#7fc4ca','#b4c772','#8191a1']
const chartColor=i=>palette[i]||'hsl('+(i*137%360)+',48%,60%)'
const selectKinds=[['expense','支出'],['income','收入']]
// UTC day numbers are used only for arithmetic. Stored days are local calendar dates.
const dayNumber=day=>Date.parse(day+'T00:00:00Z')/86400000
const isoDay=n=>new Date(n*86400000).toISOString().slice(0,10)
const spanDays=r=>dayNumber(r.end)-dayNumber(r.start)+1
const mondayIndex=day=>(toDate(day).getDay()+6)%7
const matchesRange=(a,b)=>a.start===b.start&&a.end===b.end
const exactRangeUnit=r=>['day','month','year'].find(u=>matchesRange(r,bounds(r.start,u)))
const validDate=d=>/^[1-9]\d{3}-\d\d-\d\d$/.test(d)&&Number.isFinite(dayNumber(d))&&isoDay(dayNumber(d))===d
function rangeName(r){
  const a=r.start,b=r.end,u=exactRangeUnit(r)
  if(u==='day')return a.slice(0,4)+'年'+cnDate(a)
  if(u==='month')return yearMonth(a)
  if(u==='year')return a.slice(0,4)+'年'
  return a.slice(0,4)===b.slice(0,4)?a.replace(/-/g,'.')+' – '+b.slice(5).replace('-','.'):a+' – '+b
}
function resetStatsRange(r=bounds(today())){
  statsRange=r;point=null;heatDay=null;heatOffset=null
}
async function renderStats(keep){
  const rev=generation,range=statsRange
  const data=await api('stats',range)
  if(rev!==generation)return
  stat=data
  const scroll=keep?$('#main').scrollTop:0
  if(!keep&&data.overall.n){
    const preferred=data.overall.expense?'expense':'income'
    if(!data.overall[statKind])statKind=preferred
    if(lineKind!=='balance'&&!data.overall[lineKind])lineKind=preferred
  }
  const label={year:'年度',month:'月度',day:'当日'}[exactRangeUnit(range)]||'区间'
  const head=`<div class="head statHead"><h1>统计</h1>
  ${btn('statFilter','',ico('SlidersHorizontal',16)+esc(rangeName(range))+ico('ChevronDown',15),'statFilter','自定义筛选，当前 '+rangeName(range))}</div>
  `
  if(!stat.overall.n){
    const clear=meta.count?btn('clearStats','','清除筛选','link'):''
    $('#main').innerHTML=head+`<section class="card empty statsEmpty">
      ${meta.count?ico('CalendarDays',36):notebook()}
      <h3>${meta.count?'所选日期内没有记录':'账本还没有记录'}</h3>
      <p>${meta.count?'清除日期筛选，查看全部收支。':'记下第一笔收支，就能查看分类占比和趋势。'}</p>
      <div class="emptyActions">${btn('statAdd','expense',ico('Plus',17)+'记一笔','emptyBtn')+clear}</div>
      </section>`+(meta.count?'<section id="heatmap" class="card chart"></section>':'')
    if(meta.count)drawHeatmap()
    $('#main').scrollTop=scroll
    return
  }
  $('#main').innerHTML=head+`${overview(stat.overall,label)}
  <section id="heatmap" class="card chart"></section>
  <section id="breakdown" class="card chart"></section>
  <section id="trend" class="card chart"></section>
  <section id="byTag" class="card chart"></section>`
  drawHeatmap();drawShares();drawTrend();drawTags()
  $('#main').scrollTop=scroll
}
click.clearStats=()=>{resetStatsRange({...meta.range});return render()}
click.statAdd=k=>{
  const day=today()>=statsRange.start&&today()<=statsRange.end?today():statsRange.end
  newEntry(day,k)
}
function presets(){
  const d=today(),last=step(d,'day',-1)
  const week=step(d,'day',-mondayIndex(d))
  return {
    '今天':bounds(d,'day'),'昨天':bounds(last,'day'),'本周':{start:week,end:step(week,'day',6)},
    '本月':bounds(d),'上月':bounds(step(d,'month',-1)),'今年':bounds(d,'year'),
    '近 7 天':{start:step(d,'day',-6),end:d},'近 30 天':{start:step(d,'day',-29),end:d},
    '近一年':{start:step(step(d,'year',-1),'day',1),end:d}
  }
}
click.statFilter=()=>{
  const opts=presets()
  const dateField=(key,title)=>`<label><span>${title}</span><input class="field" type="date" id="${key}" min="1000-01-01" max="9999-12-31"></label>`
  sheet('自定义筛选',`<div class="presetGrid">${Object.keys(opts).map(name=>btn('preset',name,name)).join('')}</div>
    <div class="between rangeHead"><h3>日期范围</h3>${btn('singleDate','','只看开始日','link')}</div>
    <div class="rangeFields">${dateField('statFrom','开始日期')}${dateField('statTo','结束日期')}</div>
    <div class="between shiftRange">${ib('shiftRange','ChevronLeft','前一段时间','-1')}<span role="status" id="spanLabel"></span>${ib('shiftRange','ChevronRight','后一段时间','1')}</div>`,
    btn('resetStats','','重置为本月','secondary')+btn('applyStats','','应用筛选','primary'))
  const from=$('#statFrom'),to=$('#statTo')
  const read=()=>({start:from.value,end:to.value})
  function update(){
    const r=read(),valid=validDate(r.start)&&validDate(r.end)
    const err=!valid?'请选择完整日期':r.start>r.end?'结束日期不能早于开始日期':''
    $('#spanLabel').textContent=err?'⚠ '+err:'共 '+spanDays(r)+' 天'
    $('#spanLabel').className=err?'negative':'muted'
    $$('[data-a="preset"]').forEach(b=>b.classList.toggle('on',matchesRange(r,opts[b.dataset.k])))
    $$('.shiftRange button,[data-a="applyStats"]').forEach(b=>b.disabled=!!err)
  }
  function fill(r){from.value=r.start;to.value=r.end;update()}
  from.oninput=to.oninput=from.onchange=to.onchange=update
  click.preset=k=>fill(opts[k])
  click.singleDate=()=>{to.value=from.value;update()}
  click.resetStats=()=>fill(opts['本月'])
  click.shiftRange=k=>{
    const r=read(),unit=exactRangeUnit(r),offset=+k*spanDays(r)
    if(unit)return fill(bounds(step(r.start,unit,+k),unit))
    const next={start:isoDay(dayNumber(r.start)+offset),end:isoDay(dayNumber(r.end)+offset)}
    if(!validDate(next.start)||!validDate(next.end))return toast('日期超出范围')
    fill(next)
  }
  click.applyStats=()=>{
    const r=read()
    if(!validDate(r.start)||!validDate(r.end)||r.start>r.end)return update()
    resetStatsRange(r);closeSheet();return render()
  }
  fill(statsRange)
}
function drawShares(){
  const k=statKind, total=stat.overall[k]
  const data=stat.categories.filter(d=>d[k]).sort((a,b)=>b[k]-a[k])
  let pos=0
  const sectors=data.map((d,i)=>{
    const n=d[k]*100/total
    const p=`<circle cx="70" cy="70" r="55" fill="none" pathLength="100" stroke="${chartColor(i)}" stroke-width="16" stroke-dasharray="${Math.max(.04,n-(n<100?Math.min(n/4,.55):0))} 100" stroke-dashoffset="${-pos}" transform="rotate(-90 70 70)" data-cat="${d.id}"/>`
    pos+=n;return p
  }).join('')
  const ring=`<div class="donut"><svg viewBox="0 0 140 140">${sectors}</svg><div><small>${kindLabel(k)}分类</small><b>${data.length}<em> 类</em></b></div></div>`
  const legend=data.map((d,i)=>btn('categoryDetail',d.id,`<i style="background:${chartColor(i)}"></i><span class="grow ellipsis">${esc(categoryName(cats[d.id]))}</span><small>${+(d[k]*100/total).toFixed(1)}%</small><strong class="num">${hidden?'••••':money(d[k])}</strong>${ico('ChevronRight',15)}`,'legend')).join('')
  $('#breakdown').innerHTML=`<div class="between"><h3>分类占比</h3>${strip(selectKinds,k,'statKind','mini')}</div>`+(data.length?ring+legend:`<div class="noData">这段时间没有${kindLabel(k)}记录<br>${btn('statAdd',k,'记一笔'+kindLabel(k),'link')}</div>`)
  $$('[data-cat]').forEach(el=>el.onclick=()=>click.categoryDetail(el.dataset.cat))
}
click.statKind=k=>{statKind=k;drawShares()}
function trendBuckets(range,rows){
  const n=spanDays(range),a=dayNumber(range.start)
  const monthIndex=d=>+d.slice(0,4)*12+(+d.slice(5,7))-1
  const startMonth=monthIndex(range.start),months=monthIndex(range.end)-startMonth+1
  const size=n<=45?1:n<=124?7:0
  const width=Math.ceil(months/36)
  const count=size?Math.ceil(n/size):Math.ceil(months/width)
  const buckets=Array.from({length:count},(_,i)=>{
    const m=startMonth+i*width
    const key=size?isoDay(a+i*size):Math.floor(m/12)+'-'+pad(1+m%12)
    const lastMonth=Math.min(startMonth+months-1,m+width-1)
    const end=size?isoDay(a+Math.min(n-1,i*size+size-1)):Math.floor(lastMonth/12)+'-'+pad(1+lastMonth%12)
    const name=size?(size===1?cnDate(key):cnDate(key)+' – '+cnDate(end)):
        width===1?yearMonth(key):yearMonth(key)+' – '+yearMonth(end)
    let tick=size?(months===1?+key.slice(-2):+key.slice(5,7)+'/'+(+key.slice(-2))):
        months<=12?moText(key):width>1?key.slice(0,4):key.slice(2,4)+'/'+key.slice(5,7)
    return {key,name,tick,income:0,expense:0}
  })
  for(const d of rows){
    const index=Math.floor(size?(dayNumber(d.day)-a)/size:(monthIndex(d.day)-startMonth)/width)
    const b=buckets[index]
    b.income+=d.income;b.expense+=d.expense
  }
  return buckets
}
function drawTrend(){
  const k=lineKind
  const head=`<div class="between"><h3>收支趋势</h3>${strip([...selectKinds,['balance','结余']],k,'lineKind','mini')}</div>`
  if(k!=='balance'&&!stat.overall[k]){
    $('#trend').innerHTML=head+`<div class="noData">所选日期内没有${kindLabel(k)}记录<br>${btn('statAdd',k,'记一笔'+kindLabel(k),'link')}</div>`
    return
  }
  const entries=trendBuckets(statsRange,stat.daily)
  entries.forEach(b=>b.v=k==='balance'?b.income-b.expense:b[k])
  const max=Math.max(0,...entries.map(e=>e.v)),min=Math.min(0,...entries.map(e=>e.v))
  const span=max-min||1
  const focus=entries.findIndex(e=>e.key===point),peak=focus<0?entries.findIndex(e=>Math.abs(e.v)===Math.max(max,-min)):focus
  if(peak>=0)point=entries[peak].key
  const interval=Math.ceil(entries.length/(entries.some(e=>String(e.tick).length>2)&&entries.length!==12?5:7))
  const ticks=[]
  const bars=entries.map((e,i)=>{
    const h=100*Math.abs(e.v)/span
    const bottom=100*(Math.min(e.v,0)-min)/span
    if(i%interval===0){
      const pct=100*(i+.5)/entries.length
      ticks.push(`<small style="left:${Math.max(5,Math.min(95,pct))}%">${entries.length===1?e.name:e.tick}</small>`)
    }
    return btn('point',e.key,`<i style="height:${h}%;bottom:${bottom}%;background:${e.v<0?'var(--warm)':'var(--accent)'}"></i>`,'bar '+(i===peak?'focus':''),e.name)
  }).join('')
  $('#trend').innerHTML=head+`<div class="trendLabel between"><small>${entries[peak].name} · ${k==='balance'?'结余':kindLabel(k)}</small><strong class="num">${hidden?'••••':money(entries[peak].v)}</strong></div>
    <div class="bars"><span style="bottom:${-min*100/span}%"></span>${bars}${ticks.join('')}</div>`
}
click.point=k=>{point=k;drawTrend()}
click.lineKind=k=>{lineKind=k;point=null;drawTrend()}
function drawTags(){
  const sorted=stat.tags.slice().sort((a,b)=>(b.income+b.expense)-(a.income+a.expense))
  $('#byTag').innerHTML=`<h3>标签统计</h3>`+(sorted.length?`<div class="labelStats captions"><span>标签</span><span>支出</span><span>收入</span></div>`+
    sorted.map(d=>btn('tagDetail',d.id,`<span class="ellipsis"># ${tagName(tags[d.id])}</span><b>${hidden?'•••':money(d.expense)}</b><b class="positive">${hidden?'•••':money(d.income)}</b>${ico('ChevronRight',15)}`,'labelStats')).join('')+
    '<p class="hint">一笔账单有多个标签时，会分别计入对应标签。</p>':`<div class="noData">这段时间还没有带标签的账单<br>${btn('statAdd','expense','记一笔','link')}</div>`)
}
function drill(f,name){
  beforeDetail={filters,scroll:$('#main').scrollTop}
  filters={...statsRange,...f}
  detail={name};tab='book'
  return render()
}
click.categoryDetail=id=>drill({category:id,kind:statKind},cats[id].name+' · '+kindLabel(statKind))
click.tagDetail=id=>drill({tag:id},'#'+tags[id].name)
click.backStats=async()=>{
  filters=beforeDetail.filters;tab='stats';detail=null
  await render()
  $('#main').scrollTop=beforeDetail.scroll
}
