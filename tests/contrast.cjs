/** Evaluate rendered text and field hints against their CSS backgrounds in every theme. */
module.exports=async function audit(page,screen){
  return page.evaluate(name=>{
    function parse(s){return (s.match(/[\d.]+/g)||[]).map(Number)}
    function over(a,b,k=1){
      const alpha=(a[3]??1)*k
      return a.slice(0,3).map((v,i)=>v*alpha+b[i]*(1-alpha))
    }
    function lum(rgb){
      const t=rgb.slice(0,3).map(c=>c/255).map(x=>x<=.04045?x/12.92:((x+.055)/1.055)**2.4)
      return .2126*t[0]+.7152*t[1]+.0722*t[2]
    }
    const root=document.documentElement,old=root.className
    const result={min:50,low:[],count:0}
    const selector=['#shade','#viewer','#computers','#manager','#editor'].find(sel=>!document.querySelector(sel).hidden)||'#main,#nav'
    const nodes=Array.from(document.querySelectorAll(selector.split(',').map(sel=>sel+' *').join(','))).filter(el=>
      el.getClientRects().length&&el.namespaceURI==='http://www.w3.org/1999/xhtml'&&
      (el.matches('input,textarea,select')||Array.from(el.childNodes).some(t=>t.nodeType===3&&/[一-龥0-9A-Za-z¥#]/.test(t.nodeValue))))
    try{
      for(const hue of ['jade','violet','blue','orange'])for(const dark of [false,true]){
        root.className=hue+(dark?' dark':'')
        const memo=new Map()
        function background(el){
          if(!el)return [[255,255,255]]
          if(memo.has(el))return memo.get(el)
          const css=getComputedStyle(el)
          const color=parse(css.backgroundColor)
          let values
          if(css.backgroundImage.startsWith('linear-gradient(')){
            values=css.backgroundImage.match(/rgb\([^)]+\)/g).map(parse)
          }else if(color.length===3)values=[color]
          else values=background(el.parentElement).map(bg=>over(color,bg))
          memo.set(el,values)
          return values
        }
        for(const el of nodes){
          const hint=!!el.placeholder&&!el.value
          const style=getComputedStyle(el,hint?'::placeholder':null)
          for(const bg of background(el)){
            const fg=over(parse(style.color),bg,+style.opacity)
            const a=lum(fg),b=lum(bg)
            const ratio=(Math.max(a,b)+.05)/(Math.min(a,b)+.05)
            result.min=Math.min(result.min,ratio)
            result.count++
            if(!(ratio>=4.5)&&result.low.length<8)
              result.low.push([name,root.className,el.className||el.id,(el.placeholder||el.innerText||'').slice(0,10),ratio.toFixed(2),style.color,bg])
          }
        }
      }
    } finally{root.className=old}
    return result
  },screen)
}
