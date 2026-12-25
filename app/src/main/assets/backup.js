'use strict'
const doneButton=()=>btn('close','','知道了','primary')
const privacyHint='<p class="hint">文件未加密，含个人收支信息，请妥善保管。</p>'
click.archiveMenu=()=>{
  sheet('完整备份 ZIP',`<div class="backupInfo"><strong>${meta.count} 笔账单</strong> · 包含图片、分类和标签</div>
    <p class="explain">选择手机上的保存位置。换机前，请将 ZIP 另存到安全位置。</p>
    <p class="explain restoreGuide">恢复时，打开「我的 → 导入与恢复」，选择原始 ZIP，核对预览后确认导入。无需解压。</p>${privacyHint}`,
    btn('archive','',ico('FolderOpen',18)+'保存完整备份','primary'))
}
click.archive=()=>{closeSheet();Phone.action('archive')}
click.exportMenu=()=>{
  sheet('导出 CSV',`<div class="backupInfo">仅表格数据 · 不含图片附件</div>
    <p class="explain">导出全部 ${meta.count} 笔账单，可用 Excel 或 WPS 查看。换机或需要保留图片时，请用完整备份 ZIP。</p>
    ${privacyHint}<div class="exportChoices">${btn('export','',ico('Download',19)+'保存 CSV','primary')+btn('share','',ico('Share2',18)+'分享 CSV','secondary')}</div>`)
}
click.export=()=>{closeSheet();Phone.action('export')}
click.share=async()=>{closeSheet();await locked(()=>api('share'))}
click.importMenu=()=>ask('导入与恢复','选择青禾记账导出的原始文件，先预览再导入。\n\nZIP 可恢复账单和图片，无需解压。CSV 仅含表格，无法恢复图片。\n\n同一笔账单只导入一次。如有两种文件，请优先选择 ZIP。','选择文件',()=>Phone.action('import'))
function exportResult(v){
  sheet(v.full?'完整备份已保存':'CSV 已保存',`<p class="explain">共 ${v.count} 笔账单${v.full?'，已打包 '+v.photos+' 张图片。请保留原始 ZIP 以便恢复。':'，仅含表格数据，不含图片附件。'}</p>`,doneButton())
  refresh().then(()=>render(true)).catch(report)
}
function transferError(reason,saving=false){
  sheet(saving?'保存失败':'导入失败',`<p class="explain">${esc(reason)}</p><p class="hint">${saving?'请勿使用未写完的文件。请检查存储空间后重新导出。':'本次新增 0 笔，原账本保持不变。请检查文件后重新选择。'}</p>`,doneButton())
}
function labelChanges(v){
  return v.newCategories||v.newTags?'新增 '+v.newCategories+' 个分类、'+v.newTags+' 个标签。':''
}
function preview(v){
  const {added,skipped,samples,full,photos,newPhotos}=v
  const cancel=()=>api('cancelRestore').catch(report)
  const rows=samples.map(r=>`<div class="previewRow"><small>${esc(r.day)}</small><span class="ellipsis">${esc(r.category)}</span><b class="num">${hidden?'••••':signed(r.cents,r.kind)}</b></div>`).join('')
  sheet('导入预览',`<p class="fileName">${esc(v.name)}</p>
    <div class="backupInfo">${full?'ZIP':'CSV'} · 共 ${added+skipped} 笔账单${full?' · '+photos+' 张图片':' · 不含图片'}</div>
    ${rows?'<small>前 '+samples.length+' 笔记录</small>'+rows:''}
    <p class="explain restoreGuide">将新增 ${added} 笔${full?'，恢复 '+newPhotos+' 张图片':''}，跳过 ${skipped} 笔重复账单。${labelChanges(v)}</p>
    <p class="hint">账单 ID 相同会保留本机记录及图片，不覆盖原有内容。同类型的同名分类、同名标签会合并。</p>`,
    (added||v.newCategories||v.newTags)?btn('close','','取消','secondary')+btn('restore','','确认导入','primary'):doneButton(),cancel)
}
click.restore=async()=>{
  closeSheet(false)
  await locked(async()=>{
    let v
    try{v=await api('restore')}catch(err){transferError(err);return}
    await refresh();await render(true)
    sheet('导入完成',`<p class="explain">成功新增 ${v.added} 笔账单，跳过 ${v.skipped} 笔重复记录，失败 0 笔。${v.full?'已恢复 '+v.newPhotos+' 张图片。':'CSV 不含图片。'}${labelChanges(v)}</p>`,doneButton())
  })
}
