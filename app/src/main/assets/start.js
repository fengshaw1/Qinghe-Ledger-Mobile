'use strict'
let lastDay=today()
function nativeEvent(event,value){
  switch(event){
    case 'desk':deskUpdate(value);break
    case 'deskOpen':showDesk(value);break
    case 'cameraDenied':cameraDenied(value);break
    case 'photos':if(draft){draft.photos.push(...value);displayEntry(true);$('.entryScroll').scrollTop=$('.entryScroll').scrollHeight}break
    case 'theme':theme(value);break
    case 'exported':exportResult(value);break
    case 'exportError':transferError(value,true);break
    case 'importError':transferError(value);break
    case 'busy':$('#busy').hidden=!value;break
    case 'error':toast(value);break
    case 'preview':preview(value);break
    case 'resume':
      if(lastDay!==today()){
        if(selected===lastDay)selected=today()
        lastDay=today()
        render(true).catch(report)
      }
      break
  }
}
async function start(){
  // Register the response channel before the very first SQLite request.
  Phone.init()
  await refresh()
  await render()
  if(boot.draft)openDraft(JSON.parse(boot.draft),true)
  Phone.shown()
}
start().catch(err=>{
  report(err)
  $('#main').innerHTML='<div class="empty">暂时无法打开账本，请重试。</div>'
  Phone.failed()
})
