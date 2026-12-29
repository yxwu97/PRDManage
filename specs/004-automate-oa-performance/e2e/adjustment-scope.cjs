// Disposable 23437 + 26437 only. Run after 002/003 and adjustment-scope.sql, with no existing member events.
const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const { randomUUID } = require('node:crypto')
const base = 'http://127.0.0.1:25137/api'
const month = '/performance/reviews/2026-11'
const list = month + '/adjustments'
const seed = Date.now()
const admin = 'e2eadmin'
const actors = {e2eadmin:'991000',adjust1:'993001',adjust2:'993002'}
const roles = {adjust1:'SUPPORT_MEMBER', adjust2:'RD_MEMBER'}
const kinds = {STANDARD:'VIOLATION',TRAINING:'EXTRA',CUSTOMER:'GENERAL',MANAGEMENT:'VIOLATION',PROPOSAL:'PROPOSAL'}
const matrix = fs.readFileSync(path.join(__dirname,'adjustment-matrix.csv'),'utf8').trim().split(/\r?\n/).slice(1)
const clients = {}
function checkFixture(){
  assert.equal(process.env.PRD_DB_NAME,'prdmanage_review_e2e7')
  assert.equal(process.env.PRD_DB_PORT,'23437')
  assert.equal(process.env.PRD_REDIS_PORT,'26437')
  assert.ok(process.env.PRD_DEMO_CRED)
  assert.equal(new Set(matrix).size,72)
  assert.equal(matrix.length,72)
}
async function originalAccess(userNo, accessToken){
  const allowed=userNo===admin
  async function probe(url, kind, body){
    const response=await fetch(base+url,{method:body?'POST':'GET',redirect:'error',body:JSON.stringify(body),
      headers:{Authorization:'Bearer '+accessToken,'Content-Type':'application/json'}})
    const label=userNo+' '+url
    const content=await response.text()
    if(!allowed){
      assert.equal(response.status,kind==='file'?404:403,label)
      assert.ok(!response.headers.has('content-disposition') && !content.includes('T086OK'),label)
      assert.ok(!JSON.parse(content).data?.id,label)
    }else{
      assert.equal(response.status,200,label)
      if(kind==='file') assert.equal(content,'T086OK',label)
      if(kind==='detail') assert.equal(String(JSON.parse(content).data.id),url.split('/').at(-1),label)
      if(kind==='export'){
        assert.match(response.headers.get('content-disposition')||'',/\.csv/,label)
        assert.ok(content.trim().length>0,label)
      }
    }
  }
  for(const url of ['/issues/991003','/technical-support/operations/991003','/tasks/993007','/presales-supports/992025'])
    await probe(url,'detail')
  for(const id of [994021,994022,994023]) await probe('/files/'+id+'/content','file')
  for(const resource of ['issues','technical-support/operations','tasks','presales-supports','performance']){
    const body={scope:'FILTERED_ALL',format:'CSV',filters:resource==='performance'?{month:'2026-10'}:{}}
    await probe('/'+resource+'/exports','export',body)
    if(!resource.includes('/')) await probe('/exports','export',{...body,resource})
  }
  console.log('PASS',userNo,'4 details, 3 attachments, 9 exports',allowed?'allowed':'denied')
}
async function login(userNo){
  const response = await fetch(base+'/auth/login',{method:'POST',headers:{'Content-Type':'application/json'},
    body:JSON.stringify({userNo,password:process.env.PRD_DEMO_CRED})})
  assert.equal(response.status,200,userNo)
  const {accessToken,user} = (await response.json()).data
  assert.equal(user.id,actors[userNo])
  assert.equal(user.monthlyAdjustmentEntry,true)
  if (roles[userNo]) assert.ok(!user.permissions.PERFORMANCE_ADJUSTMENT?.includes('VIEW'))
  await originalAccess(userNo,accessToken)
  return async (url,body,code=200)=>{
    const res=await fetch(base+url,{method:body?'POST':'GET',body:JSON.stringify(body),
      headers:{Authorization:'Bearer '+accessToken,'Content-Type':'application/json'}})
    const reply=await res.json()
    assert.equal(res.status,code,[userNo,url,reply.code,reply.message].join(' '))
    return reply.data
  }
}
function hidden(row){
  for (const field of ['score','total','bonus','deduction','baselineTotal','baselineScore','pendingCount'])
    assert.ok(!Object.hasOwn(row,field),'unexpected '+field)
}
function limited(row){
  hidden(row)
  if(['SUPPORT','RD'].includes(row.indicator))
    for(const field of ['title','scopeReason','nodeName','completionField']) assert.ok(!Object.hasOwn(row,field),field)
  for(const value of [row.beforeValue,row.afterValue]) if(value) hidden(value)
}
const params = data => '?' + new URLSearchParams(data)
async function matrixEntry(actor,userId,indicator,operation) {
  const api=clients[actor]
  const state=await api(list+params({userId,indicator,pageSize:100}))
  const {revision,periodVersion}=state
  const target={userId,indicator,revision}
  const manual=!!kinds[indicator]
  const lead=!!roles[actor]
  const recordOnly=indicator==='MANAGEMENT' && ['993003','993004'].includes(userId)
  const ref='matrix-'+seed+'-'+actor+'-'+indicator
  const item=state.page.items.find(row=>manual ? row.evidenceRef===ref : row.originalDeduction>0)
  const editor=manual?await api(list+'/editor-context'+params(target)):item
  assert.ok(editor?.actions.includes(operation) || operation==='QUERY')
  if(manual) {
    assert.equal(editor.scoringMode,recordOnly?'RECORD_ONLY':'SCORED')
    for(const key of ['lines','events','scores','total','pendingCount']) assert.ok(!Object.hasOwn(editor,key))
    if(operation==='ADD') assert.equal(editor.eventCount,0,'expected empty isolated sample')
  }
  if(operation==='QUERY') {
    assert.ok(item)
    const locator=manual?{eventKey:item.eventKey}:{inputId:item.inputId}
    const detail=await api(list+'/detail'+params({...target,...locator}))
    assert.equal(detail.userId,userId)
    assert.equal(detail.indicator,indicator)
    if(!manual) {
      assert.ok(detail.plannedOn)
      assert.ok(detail.overdueDays>0)
      assert.equal(detail.originalDeduction,detail.overdueDays*0.5)
    }
    if(lead) { limited(item);limited(detail) }
    return
  }
  const command={...target,periodVersion,operation,version:editor.version,requestId:randomUUID(),description:ref+'-'+operation}
  if(!manual){
    command.inputId=item.inputId
    if(operation==='SET') command.fixedDeduction=0
  } else {
    if(operation!=='ADD') command.eventKey=item.eventKey
    if(operation!=='REMOVE'){
      const edited=operation==='EDIT'
      command.event={kind:kinds[indicator],quantity:edited && indicator!=='PROPOSAL'?2:1,provider:'研发部',evidenceRef:ref}
      if(indicator==='PROPOSAL') command.event.recognizedPoints=edited?4:3
      if(editor.confirmedZero) command.confirmReplaceZero=true
    }
  }
  const receipt=await api(list+'/changes',command)
  assert.equal(receipt.userId,userId)
  assert.equal(receipt.indicator,indicator)
  if(lead) hidden(receipt)
  const query=params({...target,revision:receipt.revision,changeId:receipt.changeId})
  const detail=await api(list+'/detail'+query)
  const history=await api(list+'/history'+query+'&focus=true')
  const change=history.items.find(r=>r.changeId===receipt.changeId)
  assert.equal(change?.operation,operation)
  assert.equal(change.description,command.description)
  if(lead){limited(detail);history.items.forEach(limited)}
  if(!manual) assert.equal(detail.effectiveDeduction,operation==='SET'?0:item.originalDeduction)
  if(operation==='REMOVE') {
    assert.equal(detail.deleted,true)
    assert.equal(detail.beforeValue.evidenceRef,ref)
    assert.equal(detail.afterValue.present,false)
  }
  if(recordOnly) for(const row of [detail,change]){
    assert.equal(row.scoringMode,'RECORD_ONLY')
    assert.equal(row.scoreDelta,0)
    assert.equal(row.totalDelta,0)
    assert.equal(row.signedPoints??null,null)
  }
  return detail
}
async function negative(actor,member,cross) {
  const api=clients[actor]
  const snapshot=await api(list+params({pageSize:100}))
  const roster=await api(list+'/people?pageSize=100')
  assert.equal(roster.items.length,roster.total)
  assert.ok(roster.items.some(row=>row.userId===member))
  for (const row of roster.items) assert.equal(row.roleCode,roles[actor])
  snapshot.page.items.forEach(limited)
  for(const q of ['跨月共享任务','共享支持单']) assert.equal((await api(list+params({q}))).page.total,0)
  const {revision,periodVersion}=snapshot
  await api('/performance-adjustments',undefined,403)
  await api(month+'/users/'+member+params({revision}),undefined,404)
  for(const userId of [actors[actor],cross,'993005','993006']){
    const target={userId,indicator:'STANDARD',revision}
    for(const route of ['','/people','/editor-context','/history']) await api(list+route+params(target),undefined,404)
    await api(list+'/changes',{...target,operation:'ADD',description:'越权反例',requestId:randomUUID(),periodVersion,version:'0',
      event:{kind:'VIOLATION',quantity:1,provider:'研发部',evidenceRef:'越权反例'}},404)
  }
  assert.equal((await api(list)).revision,revision)
  console.log('PASS',actor,'scope, totals, names, legacy, original sheet, forged targets')
}
async function scores(user){
  const api=clients[admin]
  const {revision}=await api(list)
  const {scores,total}=await api(month+'/users/'+user+params({revision}))
  return {scores,total}
}
async function run() {
  checkFixture()
  const dir=path.resolve(process.env.PRD_FILES_ROOT)
  assert.equal(path.basename(dir),'files')
  assert.equal(path.basename(path.dirname(dir)),'browser')
  assert.ok(dir.startsWith(path.resolve(__dirname,'../../../.local/plan004')+path.sep))
  for(const id of [994021,994022,994023]){
    const file=path.join(dir,String(id).padStart(32,'0'))
    if(!fs.existsSync(file)) fs.writeFileSync(file,'T086OK',{flag:'wx'})
    assert.equal(fs.readFileSync(file,'utf8'),'T086OK')
  }
  for(const actor of Object.keys(actors)){
    const api=clients[actor]=await login(actor)
    const context=await api('/performance-adjustments/context')
    assert.equal(context.activationMonth,'2026-11')
    assert.equal(context.cutoverState,'ACTIVE')
    assert.equal(context.canViewLegacy,actor===admin)
    assert.equal(context.canViewMonthly,true)
  }
  const api=clients[admin]
  const state=await api(list)
  if(state.availability==='NOT_CALCULATED') await api(month+'/calculate',{requestId:randomUUID()})
  assert.equal((await api(list)).availability,'READY')
  await negative('adjust1','993003','993004')
  await negative('adjust2','993004','993003')
  let before
  for(const line of matrix){
    const [actor,user,indicator,operation]=line.split(',')
    if(indicator==='MANAGEMENT' && operation==='ADD') before=await scores(user)
    await matrixEntry(actor,user,indicator,operation)
    if(operation==='SET') await matrixEntry(actor,user,indicator,'RESTORE')
    if(indicator==='MANAGEMENT') {
      if(operation==='EDIT') await api(month+'/calculate',{requestId:randomUUID(),revision:(await api(list)).revision})
      assert.deepEqual(await scores(user),before)
    }
    console.log('PASS',line)
  }
  for(const id of ['993001','993002']){
    const start=await scores(id)
    assert.equal(start.scores.MANAGEMENT,5)
    const detail=await matrixEntry(admin,id,'MANAGEMENT','ADD')
    assert.equal(detail.scoringMode,'SCORED')
    const middle=await scores(id)
    assert.equal(middle.scores.MANAGEMENT,3)
    assert.equal(middle.total,start.total-2)
    await matrixEntry(admin,id,'MANAGEMENT','REMOVE')
    assert.deepEqual(await scores(id),start)
  }
  console.log('PASS 72/72 plus restore, registration through calculation, leaders 5→3→5')
}
run().catch(e=>{console.error(e);process.exitCode=1})
