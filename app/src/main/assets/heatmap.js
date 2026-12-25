'use strict'
// Each column is a Monday–Sunday week. A short date range fits horizontally.
// Only the visible weeks are mounted for long ranges, including multi-year ranges.
let heatDay=null,heatOffset=null
function drawHeatmap(){
  const {start,end}=statsRange
  const first=dayNumber(start),last=dayNumber(end),base=first-mondayIndex(start)
  const weeks=Math.ceil((last-base+1)/7)
  const daily=new Map(stat.daily.map(row=>[row.day,row]))
  const expenses=stat.daily.filter(row=>row.expense>0)
  const peak=expenses.reduce((max,row)=>Math.max(max,row.expense),0)
  if(!heatDay||heatDay<start||heatDay>end){
    heatDay=expenses.length?expenses[expenses.length-1].day:
      (today()>=start&&today()<=end?today():end)
  }
  const short=weeks<=3,side=weeks>=4&&weeks<=7
  const level=value=>value?Math.min(4,1+Math.floor(4*Math.sqrt(value/peak))):0
  const legend=`<div class="heatLegend">少${[0,1,2,3,4].map(n=>`<i class="heat${n}"></i>`).join('')}多</div>`
  const days='一二三四五六日'.split('')
  const labels=days.map((d,i)=>'<span>'+(!short&&!side&&i%2?'':d)+'</span>').join('')
  const card=$('#heatmap')
  card.innerHTML=`<div class="between"><h3>支出热力图</h3>${legend}</div>
    <div class="heatLayout ${side?'compactMap':short?'shortMap':'wideMap'}">
      <div class="heatBody">
        <div class="weekdays">${labels}</div>
        <div id="weekScroll"><div id="heatGrid" aria-label="每日支出"></div></div>
      </div>
      <div id="heatInfo" aria-live="polite"></div>
    </div>`
  function cell(index){
    if(index<first||index>last)return '<span class="heatPad"></span>'
    const d=isoDay(index),amount=(daily.get(d)||{}).expense||0
    const label=d+' '+weekday(d)+(amount?(hidden?' 有支出':' 支出 '+money(amount)+' 元'):' 无支出')
    return btn('heatDay',d,short||side?Number(d.slice(-2)):'','heatCell heat'+level(amount)+(d===heatDay?' picked':''),label)
  }
  const grid=$('#heatGrid'),scroller=$('#weekScroll')
  const selectedWeek=Math.floor((dayNumber(heatDay)-base)/7)
  const crossYear=start.slice(0,4)!==end.slice(0,4)
  function updateInfo(){
    const row=daily.get(heatDay)||{expense:0,expenseCount:0}
    const count=row.expenseCount
    const date=(crossYear?heatDay.slice(0,4)+'年':'')+cnDate(heatDay)
    const amount=hidden?'••••':'¥'+money(row.expense)
    const info=`<span class="heatText"><span>${date} ${weekday(heatDay)}</span><small>${count?count+' 笔支出':'当天无支出'}</small></span>
      <strong class="num ${amount.length>10?'longSum':''}">${amount}</strong>`
    $('#heatInfo').innerHTML=count?btn('heatDetail',heatDay,info+(side?' <span class="heatLink">查看明细'+ico('ChevronRight',14)+'</span>':ico('ChevronRight',16)),'heatChosen','查看 '+date+' 支出明细'):
      '<div class="heatChosen">'+info+'</div>'
    $$('#heatGrid .picked').forEach(b=>b.classList.remove('picked'))
    const b=$('#heatGrid button[data-k="'+heatDay+'"]')
    if(b)b.classList.add('picked')
  }
  click.heatDay=d=>{heatDay=d;updateInfo()}
  click.heatDetail=d=>drill({start:d,end:d,kind:'expense'},cnDate(d)+' · 支出')
  if(short||side){
    grid.style.setProperty('--weeks',weeks)
    grid.innerHTML=Array.from({length:7*weeks},(_,i)=>cell(base+i)).join('')
  }else{
    const w=scroller.clientWidth
    const columns=Math.max(1,Math.min(weeks,14,Math.floor(w/20)))
    if(weeks>columns)card.querySelector('h3').insertAdjacentHTML('beforeend','<span class="heatHint">左右滑动</span>')
    const col=w/columns
    grid.style.width=(weeks*col)+'px'
    grid.style.setProperty('--col',col+'px')
    let prev=-1
    function drawColumns(){
      const left=Math.max(0,Math.floor((scroller.scrollLeft+.5)/col))
      if(left===prev)return
      prev=left
      let markup=''
      for(let i=Math.max(0,left-3);i<Math.min(weeks,left+columns+3);i++){
        const day=base+i*7
        const mid=isoDay(Math.min(last,day+6))
        const firstOfMonth=i===0||monthOf(isoDay(day-1))!==monthOf(mid)
        const month=crossYear&&mid.slice(5,7)==='01'?mid.slice(2,4)+'年':moText(mid)
        if(firstOfMonth&&i<weeks-1&&!(i===0&&monthOf(isoDay(day+13))!==monthOf(mid))){
          markup+=`<small class="monthMark" style="left:${i*col+2}px">${month}</small>`
        }
        markup+=`<div class="heatWeek" style="left:${i*col}px">${Array.from({length:7},(_,j)=>cell(day+j)).join('')}</div>`
      }
      grid.innerHTML=markup
    }
    scroller.scrollLeft=heatOffset==null?Math.max(0,(selectedWeek+1-Math.round(columns*.78))*col):heatOffset
    drawColumns()
    scroller.onscroll=()=>{
      if(!scroller.isConnected)return
      heatOffset=scroller.scrollLeft
      drawColumns()
    }
  }
  updateInfo()
}
