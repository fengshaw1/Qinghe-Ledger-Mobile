'use strict'
// Test-only PC peer, bound exclusively to 127.0.0.1. No real app data or permanent certificate.
const https=require('https'),crypto=require('crypto'),fs=require('fs'),path=require('path'),assert=require('assert/strict')
const {spawn,execFileSync}=require('child_process'),{once}=require('events'),readline=require('readline')
let Server
try{Server=require('ws').WebSocketServer}catch{
 const p=path.dirname(require.resolve('playwright'))
 Server=require(path.resolve(p,'../playwright-core/lib/utilsBundle.js')).wsServer
}
const hash=x=>crypto.createHash('sha256').update(x).digest('hex').toUpperCase()
const rnd=n=>crypto.randomBytes(n).toString('base64url')
const scope='ledger.read',direct='wss://192.168.1.22:48631',deviceId='phone-1'
const pause=ms=>new Promise(r=>setTimeout(r,ms))
const certDir=fs.mkdtempSync(path.resolve('.cache','pair-'))
let server,wss,mobile,db,latest,scenario='allow',pin,invite,approved,requests=0,connections=0,expectedCheck
const states=[],results=[],wait=async(list,match)=>{
 for(let i=0;i<350;i++){
  const idx=list.findIndex(match)
  if(idx>=0)return list.splice(idx,1)[0]
  await pause(30)
 }
 throw Error('Timed out waiting for '+match+'; state '+latest?.phase+' '+latest?.message)
}
const state=p=>wait(states,m=>m.phase===p)
const result=id=>wait(results,m=>m.id===id)
const send=(socket,data)=>socket.send(JSON.stringify(data))
const command=(op,other={})=>mobile.stdin.write(JSON.stringify({op,...other})+'\n')
function peer(ws,req){
 connections++
 assert.equal(req.url,'/qinghe/v1')
 let mode,client,proofOk=false,health=false
 const nonce=rnd(32)
 ws.on('message',bytes=>{
  const m=JSON.parse(bytes)
  if(m.op==='hello'){
   mode=m.mode;client=m.client
   assert.equal(m.scope,scope)
   if(scenario==='before')return send(ws,{op:'read',id:'early',method:'ledger.meta',params:{}})
   return send(ws,{op:'challenge',client,nonce,scope,v:1})
  }
  if(m.op==='proof'){
   assert.equal(m.nonce,nonce);assert.equal(m.client,client);assert.equal(m.scope,scope);assert.equal(m.mode,mode)
   const bytes=['qinghe-ledger-v1',mode,pin,client,nonce,m.requestId,m.inviteId,m.deviceId,scope,m.publicKey].join('\n')
   const publicKey=crypto.createPublicKey({key:Buffer.from(m.publicKey,'base64url'),format:'der',type:'spki'})
   assert(crypto.verify('sha256',Buffer.from(bytes),publicKey,Buffer.from(m.signature,'base64url')))
   proofOk=true
   if(mode==='session'){
    assert.equal(m.publicKey,approved.publicKey);assert.equal(m.deviceId,deviceId)
    assert.equal(m.requestId+m.inviteId,'')
    return send(ws,{op:'authenticated',deviceId,scope})
   }
   const {requestId}=m
   if(mode==='pair'){
    requests++
    assert.equal(m.inviteId,invite)
    expectedCheck=hash(requestId+'\n'+m.publicKey).slice(0,8)
    if(scenario==='deny')return send(ws,{op:'refused',requestId})
    approved=m
    if(scenario==='lost')return ws.terminate()
    if(scenario==='hold')return send(ws,{op:'pending',requestId})
   }else{
    assert.equal(mode,'query');assert.equal(m.publicKey,approved.publicKey)
    assert.equal(requestId,approved.requestId);assert.equal(m.inviteId,'')
   }
   return send(ws,{op:'approved',requestId,deviceId,scope})
  }
  if(m.op==='ping'){
   assert(proofOk&&mode==='session');health=true
   return send(ws,{op:'pong',id:m.id})
  }
  if(m.op==='ready'){assert(health);db=ws;results.push(m);return}
  assert(health);results.push(m)
 })
}
async function review(which){
 scenario=which;invite=rnd(16)
 const o={v:1,aud:'qinghe.mobile',inviteId:invite,expiresAt:Date.now()+110000,label:'测试电脑',
 hostPin:which==='wrong'?hash('different'):pin,direct,relay:false}
 const code='qinghe://pair?code='+Buffer.from(JSON.stringify(o)).toString('base64url')
 command('review',{code})
 const s=await state('review')
 assert(!JSON.stringify(s).includes(invite))
 return s.preview.handle
}
async function main(){
 const key=path.join(certDir,'temp.key'),cert=path.join(certDir,'temp.crt')
 const config=path.join(certDir,'req.cnf')
 fs.writeFileSync(config,'[req]\ndistinguished_name=dn\n[dn]\n')
 execFileSync(process.env.OPENSSL_PATH||'openssl.exe',['req','-config',config,'-new','-x509','-newkey','ec','-pkeyopt','ec_paramgen_curve:P-256','-nodes','-days','1','-subj','/CN=Qinghe-Test','-addext','subjectAltName=IP:192.168.1.22','-keyout',key,'-out',cert],{stdio:'pipe'})
 const crt=fs.readFileSync(cert)
 pin=hash(new crypto.X509Certificate(crt).publicKey.export({format:'der',type:'spki'}))
 server=https.createServer({key:fs.readFileSync(key),cert:crt})
 fs.unlinkSync(config);fs.unlinkSync(key);fs.unlinkSync(cert);fs.rmdirSync(certDir)
 wss=new Server({server});wss.on('connection',peer)
 server.listen(0,'127.0.0.1');await once(server,'listening')
 mobile=spawn('java.exe',['-Dfile.encoding=UTF-8','-cp','.cache/classes;.cache/*;../app/libs/*','cn.qinghe.ledger.DeskChecks',String(server.address().port)])
 mobile.stderr.pipe(process.stderr)
 readline.createInterface({input:mobile.stdout}).on('line',l=>{latest=JSON.parse(l);states.push(latest)})
 await state('idle')
 const first=await review('allow')
 command('inspect');assert.equal((await state('inspect')).dials,0)
 command('cancel',{id:first});await state('idle')
 command('confirm',{id:first});await state('invalid')
 command('confirm',{id:await review('wrong')});assert.match((await state('error')).message,/身份/)
 assert.equal(connections,0)
 command('confirm',{id:await review('before')});await state('error')
 assert.equal(requests,0);assert.equal(results.length,0)
 command('confirm',{id:await review('deny')});await state('approving');await state('error')
 command('inspect');assert.equal((await state('inspect')).keys,0)
 const id=await review('lost')
 command('confirm',{id});command('confirm',{id})
 const a=await state('approving')
 await state('invalid');await state('pending')
 assert.equal(a.check.replace(' ',''),expectedCheck)
 command('recover')
 const host=(await state('online')).active
 assert.equal(requests,2)
 const {revision}=await wait(results,m=>m.op==='ready')
 const params={start:'2026-01-01',end:'2026-12-31'}
 const read=(id,method,rev=revision)=>send(db,{op:'read',id,method,revision:rev,params})
 read('meta','ledger.meta')
 const meta=(await result('meta')).data
 assert.equal(meta.count,1);assert.equal(meta.tags[0].name,'通勤');assert.equal(meta.last,undefined)
 read('list','ledger.bills')
 const bill=(await result('list')).data.rows[0]
 assert.equal(bill.note,'测试备注');assert.equal(bill.cents,1234);assert.equal(bill.photoCount,1)
 assert(!JSON.stringify(bill).includes('.jpg'));assert.equal(bill.tags[0],meta.tags[0].id)
 read('sum','ledger.stats');assert.equal((await result('sum')).data.overall.expense,1234)
 read('write','delete');assert.equal((await result('write')).error,'DENIED')
 command('change');const changed=await wait(results,m=>m.op==='changed')
 read('stale','ledger.meta');assert.equal((await result('stale')).error,'STALE')
 read('again','ledger.meta',changed.revision);assert.equal((await result('again')).data.count,2)
 states.length=0
 const closed=once(db,'close')
 command('pause');await closed
 command('resume');await wait(results,m=>m.op==='ready');await state('online')
 db.terminate();await state('offline');await wait(results,m=>m.op==='ready');await state('online')
 command('confirm',{id:await review('allow')})
 const saved=await state('online')
 assert.equal(saved.active,host);assert.equal(saved.hosts.length,1)
 await wait(results,m=>m.op==='ready')
 command('inspect');assert.equal((await state('inspect')).keys,1)
 send(db,{op:'revoked'})
 assert.equal((await state('error')).hosts[0].revoked,true)
 command('inspect');assert.equal((await state('inspect')).keys,0)
 command('connect',{id:host});await state('invalid')
 command('forget',{id:host});assert.equal((await state('idle')).hosts.length,0)
 console.log('PASS real WSS loopback: TLS pin mismatch, premature read rejection, denial, double confirm, recovery without reapply, signature verification, live data, no writes, revision, foreground, reconnect, re-pair, revoke and forget')
}
main().catch(e=>{console.error(e);process.exitCode=1}).finally(()=>{
 if(mobile){mobile.stdin.end('{"op":"quit"}\n');setTimeout(()=>mobile.kill(),1500).unref()}
 if(wss){for(const ws of wss.clients)ws.terminate();wss.close()}
 if(server)server.close()
})
