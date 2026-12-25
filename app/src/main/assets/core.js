'use strict'
const $=s=>document.querySelector(s), $$=s=>Array.from(document.querySelectorAll(s))
const esc=x=>String(x==null?'':x).replace(/[&<>"']/g,ch=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[ch]))
const ico=(name,n=21)=>`<svg class="ico" width="${n}" height="${n}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.85" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${icons[name]||''}</svg>`
const btn=(a,k,html,css='',label='')=>`<button type="button" data-a="${a}" data-k="${esc(k)}" class="${css}" ${label?'aria-label="'+esc(label)+'"':''}>${html}</button>`
const ib=(a,i,label,k='',css='',n=21)=>btn(a,k,ico(i,n),'ib '+css,label)
const strip=(items,value,action,css='')=>`<div class="strip ${css}">${items.map(([k,v])=>btn(action,k,v,k===value?'on':'')).join('')}</div>`
const click={}
document.addEventListener('click',async e=>{
  if(e.target===$('#shade')){closeSheet();return}
  const b=e.target.closest('button[data-a]')
  if(!b||b.disabled||!click[b.dataset.a])return
  try{await click[b.dataset.a](b.dataset.k,b)}catch(err){report(err)}
})
function report(err){
  if(err instanceof Error)console.error(err)
  toast(typeof err==='string'?err:'操作失败，请重试')
}
let toastTimer
function toast(s,undoId){
  clearTimeout(toastTimer)
  $('#toast').textContent=s
  if(undoId)$('#toast').insertAdjacentHTML('beforeend',btn('undo',undoId,'撤销','undo'))
  $('#toast').hidden=false
  toastTimer=setTimeout(()=>$('#toast').hidden=true,undoId?6500:2450)
}
let seq=0
const jobs=new Map()
function api(op,p={}){
  return new Promise((resolve,reject)=>{
    jobs.set(++seq,{resolve,reject})
    Phone.call(seq,op,JSON.stringify(p))
  })
}
function receive(i,ok,value){
  const job=jobs.get(i)
  if(job){jobs.delete(i);(ok?job.resolve:job.reject)(value)}
}
async function locked(fn){
  if(!$('#busy').hidden)return
  $('#busy').hidden=false
  try{return await fn()}finally{$('#busy').hidden=true}
}
const pad=n=>String(n).padStart(2,'0'), local=d=>d.getFullYear()+'-'+pad(d.getMonth()+1)+'-'+pad(d.getDate())
const today=()=>local(new Date()), toDate=s=>new Date(s+'T12:00:00')
const monthOf=s=>s.slice(0,7), moText=s=>Number(s.slice(5,7))+'月', yearMonth=s=>s.slice(0,4)+'年'+moText(s)
const cnDate=s=>moText(s)+Number(s.slice(-2))+'日', weekday=s=>'周'+'日一二三四五六'[toDate(s).getDay()]
const dayText=d=>d===today()?'今天':d===step(today(),'day',-1)?'昨天':weekday(d)
function days(m){const d=toDate(m+'-01');d.setMonth(d.getMonth()+1,0);return d.getDate()}
function step(day,unit,n){
  const d=toDate(day)
  if(unit==='day')d.setDate(d.getDate()+n)
  else {
    const orig=d.getDate()
    d.setDate(1)
    d.setMonth(d.getMonth()+n*(unit==='year'?12:1))
    d.setDate(Math.min(orig,days(monthOf(local(d)))))
  }
  return d.getFullYear()<1000||d.getFullYear()>9999?day:local(d)
}
function bounds(day,unit='month'){
  const m=monthOf(day),y=day.slice(0,4)
  return unit==='day'?{start:day,end:day}:unit==='month'?{start:m+'-01',end:m+'-'+days(m)}:{start:y+'-01-01',end:y+'-12-31'}
}
const number=c=> (Math.abs(c)/100).toFixed(2).replace(/\B(?=(\d{3})+\.)/g,',')
const money=c=>(c<0?'−':'')+number(c)
const compact=c=>Math.abs(c)>=1000000?+(c/1000000).toFixed(1)+'万':+(c/100).toFixed(2)
const signed=(c,k)=> (k==='income'?'+':'−')+number(c)
const kindLabel=k=>k==='income'?'收入':'支出'
let meta={categories:[],tags:[]},cats={},tags={}
const categoryName=c=>c.name==='其他'?kindLabel(c.kind)+'其他':c.name
const categoriesFor=(kind,keep)=>meta.categories.filter(c=>c.kind===kind&&(!c.historical||c.id===keep))
async function refresh(){
  meta=await api('meta')
  cats={};tags={}
  meta.categories.forEach((c,i)=>cats[c.id]={...c,i})
  meta.tags.forEach(t=>tags[t.id]=t)
}
function badge(c,small=false){
  const i=['餐饮','交通','购物','居住','娱乐','医疗','教育','其他'].indexOf(c.name)
  return `<span class="badge tint${i<0?(c.i||0)%8:i} ${small?'small':''}">${esc(c.emoji||'📁')}</span>`
}
const tagName=t=>esc((t.emoji?t.emoji+' ':'')+t.name)
const boot=JSON.parse(Phone.startup())
let tab='book', selected=today(), draft=null, manage=null, sheetCancel=null, generation=0
let pref={mode:boot.mode||'auto',color:boot.color||'jade'}
function theme(night){
  document.documentElement.className=pref.color+(night?' dark':'')
}
theme(boot.dark)
function sheet(title,body,footer='',cancel=null){
  sheetCancel=cancel
  $('#shade').innerHTML=`<section class="sheet"><i class="handle"></i><div class="sheetTitle"><h2>${esc(title)}</h2>${ib('close','X','关闭')}</div><div class="sheetBody">${body}</div>${footer?'<footer>'+footer+'</footer>':''}</section>`
  $('#shade').hidden=false
}
function closeSheet(cancel=true){
  $('#shade').hidden=true
  $('#shade').innerHTML=''
  const f=sheetCancel;sheetCancel=null
  if(cancel&&f)f()
}
click.close=()=>closeSheet()
function ask(title,text,yes,fn,danger=false,cancel=null){
  click.confirm=async()=>{closeSheet(false);await fn()}
  sheet(title,'<p class="explain">'+esc(text)+'</p>',btn('close','','取消','secondary')+btn('confirm','',esc(yes),danger?'danger':'primary'),cancel)
}
function renderNav(){
  const item=(k,icon,label)=>btn('tab',k,ico(icon,23)+'<span>'+label+'</span>',tab===k?'active':'')
  $('#nav').innerHTML=item('book','BookOpen','账单')+item('calendar','CalendarDays','日历')+
    btn('add','',ico('Plus',30),'fab','记一笔')+item('stats','ChartNoAxesColumn','统计')+item('me','UserRound',online()?'共享中':'我的')
}
function render(keep=false){
  renderNav()
  generation++
  if(!keep)$('#main').scrollTop=0
  if(tab==='me')return renderMe()
  if(tab==='stats')return renderStats(keep)
  return renderBook(keep)
}
click.tab=async k=>{
  if(k===tab&&!detail){$('#main').scrollTop=0;return}
  if(k==='stats'&&detail)return click.backStats()
  if(k==='stats'&&tab!=='stats'&&!detail)resetStatsRange()
  if(detail){filters={};detail=null}
  if(k==='calendar'){selected=monthOf(selected)===monthOf(today())?today():selected;filters={}}
  tab=k
  await render()
}
function goBack(){
  if(!$('#busy').hidden)return
  if(!$('#viewer').hidden){click.hideImage();return}
  if(!$('#shade').hidden){closeSheet();return}
  if(!$('#computers').hidden){click.leaveDesk().catch(report);return}
  if(manage){click.endManage();return}
  if(draft){click.discard();return}
  if(detail){click.backStats();return}
  if(tab!=='book'){click.tab('book');return}
  if(hasFilters()){click.clear();return}
  Phone.action('exit')
}
