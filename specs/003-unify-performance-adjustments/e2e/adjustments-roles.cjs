// Only the expanded 23437 fixture may be used. The proxy must point to 28037.
const assert = require('node:assert/strict')
const base = 'http://127.0.0.1:25137/api'
const month = '/performance/reviews/2026-11'
const list = month + '/adjustments'
const session = Date.now()
let seq = 0
const requestId = () => 'matrix-' + session + '-' + ++seq
async function login(userNo, id) {
  const response = await fetch(base+'/auth/login', {
    method:'POST', headers:{'Content-Type':'application/json'},
    body: JSON.stringify({userNo,password:process.env.PRD_DEMO_CRED})
  })
  assert.equal(response.status,200,userNo)
  const {accessToken,user} = (await response.json()).data
  assert.equal(user.id,String(id))
  assert.equal(user.userNo,userNo)
  assert.equal(user.monthlyAdjustmentEntry,['e2eadmin','adjust1','adjust2'].includes(userNo))
  return async (path,method='GET',data,code=200) => {
    const res = await fetch(base+path,{method,body:JSON.stringify(data),
      headers:{Authorization:'Bearer '+accessToken,'Content-Type':'application/json'}})
    const body=await res.json()
    assert.equal(res.status,code,[userNo,path,body.code,body.message].join(' '))
    return body.data
  }
}
async function run() {
  const admin=await login('e2eadmin',991000)
  const accounts={}
  for(let n=1;n<=6;n++) accounts[n]=await login('adjust'+n,993000+n)
  const context=await admin('/performance-adjustments/context')
  assert.equal(context.activationMonth,'2026-11')
  let state=await admin(list)
  if(state.availability==='NOT_CALCULATED') {
    await admin(month+'/calculate','POST',{requestId:requestId()})
    state=await admin(list)
  } else {
    await admin(month+'/calculate','POST',{requestId:requestId(),revision:state.revision})
  }
  const rows=async api=>(await api(list+'?pageSize=100')).page.items
  const tasks=await rows(admin)
  for(const employee of ['993003','993004']) {
    const own=tasks.filter(t=>t.userId===employee)
    assert.deepEqual(own.map(x=>x.sourceType).sort(),['BSAL05','BSCM04','COM04','RD_TASK','SER01','SER02'])
  }
  const add = async (api, id, status=200) => {
    state=await admin(list)
    return api(list+'/changes','POST',{operation:'ADD',userId:String(id),indicator:'STANDARD',
      description:'考核依据',requestId:requestId(),revision:state.revision,version:'0',periodVersion:state.periodVersion,
      event:{kind:'VIOLATION',quantity:1,provider:'研发部',evidenceRef:requestId()}},status)
  }
  async function group(api,id,status) {
    state=await admin(list)
    return api(month+'/users/'+id+'/events','POST',{requestId:requestId(),revision:state.revision,
      indicator:'TRAINING',version:'0',confirmedZero:true,events:[]},status)
  }
  for (const [n,member,cross] of [[1,993003,993004],[2,993004,993003]]) {
    const lead=accounts[n]
    const candidate=await lead(list+'/editor-context?revision='+(await lead(list)).revision+'&indicator=MANAGEMENT&userId='+member)
    assert.equal(candidate.scoringMode,'RECORD_ONLY')
    assert.deepEqual(candidate.actions,['ADD','EDIT','REMOVE'])
    assert.equal(candidate.lines,undefined)
    await add(lead,member)
    assert.equal(Object.hasOwn(await group(lead,member,200),'pendingCount'),false)
    for (const denied of [993000+n,cross,993005]) {
      await add(lead,denied,403)
      await group(lead,denied,403)
    }
  }
  for(const n of [3,4,5,6]) {
    await add(accounts[n],993003,403)
    await group(accounts[n],993003,403)
  }
  await add(admin,993001)
  assert.ok((await group(admin,993002,200)).pendingCount > 0)
  let controls
  async function verifyDevelopment(step, effective, expectedRevision) {
    const current=await admin(list+'?userId=993004&indicator=RD')
    const version='?revision='+current.revision
    if (expectedRevision) assert.equal(current.revision,expectedRevision)
    assert.equal(current.page.total,1)
    const owner=month+'/users/993004'
    const employee=await admin(owner+version)
    const line=await admin(owner+'/lines/RD'+version)
    assert.equal(employee.revision,current.revision)
    assert.equal(line.page.total,1)
    for(const item of [current.page.items[0],line.page.items[0]]) {
      assert.equal(item.sourceKey,'993007')
      assert.equal(item.overdueDays,2)
      assert.equal(item.originalDeduction,1)
      assert.equal(item.effectiveDeduction,effective)
    }
    assert.equal(line.score,50-effective)
    assert.equal(employee.scores.RD,line.score)
    assert.equal(employee.scores.SUPPORT,10)
    assert.equal(employee.total,87-effective)
    const support=await admin(owner+'/lines/SUPPORT'+version)
    assert.equal(support.bonus,0)
    const others=[]
    for(const id of [993001,993002,993003]) {
      const sheet=await admin(month+'/users/'+id+version)
      const technical=await admin(month+'/users/'+id+'/lines/SUPPORT'+version)
      others.push([id,sheet.scores,sheet.total,technical.bonus])
    }
    if (controls) assert.deepEqual(others,controls)
    else controls=others
    console.log(JSON.stringify({step,revision:current.revision,effective,rd:line.score,total:employee.total}))
  }
  for(const [n,id,key] of [[1,'993003','SUPPORT'],[2,'993004','RD']]){
    const lead=accounts[n]
    async function amount(api) {return (await rows(api)).find(t=>t.userId===id && t.indicator===key)}
    const before=await amount(lead)
    if (key==='RD') await verifyDevelopment('BASE',1)
    assert.ok(before.originalDeduction>0)
    for(const operation of ['SET','RESTORE']) {
      state=await admin(list)
      const row=await amount(lead)
      const payload={operation,description:'调整验收',requestId:requestId(),userId:id,
        inputId:row.inputId,version:row.version,revision:state.revision,periodVersion:state.periodVersion,indicator:key}
      if(operation==='SET') payload.fixedDeduction=0
      const saved=await lead(list+'/changes','POST',payload)
      assert.deepEqual(await lead(list+'/changes','POST',payload),saved)
      if (key==='RD') await verifyDevelopment(operation,operation==='SET'?0:1,saved.revision)
      assert.equal((await amount(admin)).effectiveDeduction,operation==='SET'?0:before.originalDeduction)
      assert.ok((await rows(admin)).filter(r=>r.sourceType===row.sourceType && r.userId!==id && r.sourceKey===row.sourceKey)
        .every(r=>r.effectiveDeduction===r.originalDeduction))
    }
  }
  const events=await rows(admin)
  for(let i=0;i<3;i++) {
    state=await admin(list)
    const calculated=await admin(month+'/calculate','POST',{requestId:requestId(),revision:state.revision})
    assert.equal((await rows(admin)).length,events.length)
    await verifyDevelopment('RECALCULATE-'+(i+1),1,calculated.revision)
  }
  console.log('PASSED two group leaders, administrator, member, former, pending, shared tasks, both paths, three recalculations')
}
run().catch(e=>{console.error(e);process.exitCode=1})
