// Only against the T032 browser fixture. No manual calculation, sign-off or scheduler changes.
const {signIn, sync, login, withBrowser, startFixture, wait, assert, configure} = require('./client.cjs')
const root = '/performance/reviews'
const month = '2026-12'
const apiPath = root + '/' + month
const user = '991001'
const types = ['SER01','SER02']
const phases = [['clear',null,0], ['valid',15,1], ['changed',16,0.5], ['clear',null,0]]

async function snapshot(api, day, amount) {
  const list = await api(root+'?month='+month)
  if (!list.revision) return
  assert.equal(list.ruleVersion,'2E')
  assert.equal(Number(list.page.total),169)
  const {revision,periodVersion} = list
  const query = '?revision='+revision+'&periodVersion='+periodVersion
  const employee = apiPath+'/users/'+user
  const details = await api(employee+'/lines/SUPPORT'+query)
  const rows = details.page.items.filter(t=>t.sourceKey==='SC006-3' && types.includes(t.sourceType))
  if (rows.length!==2 || rows.some(t=>t.plannedOn!==(day?'2026-12-'+day:null))) return
  const personal = await api(employee+query)
  const adjustments = await api(apiPath+'/adjustments?userId='+user+'&indicator=SUPPORT&revision='+revision)
  for (const response of [details,personal,adjustments]) {
    assert.equal(response.revision,revision)
    assert.equal(response.periodVersion,periodVersion)
  }
  assert.equal(personal.ruleVersion,list.ruleVersion)
  assert.equal(personal.scores.SUPPORT,list.page.items.find(row=>row.userId===user).scores.SUPPORT)
  assert.equal(details.score,personal.scores.SUPPORT)
  for (const type of types) {
    const row = rows.find(t=>t.sourceType===type)
    assert.equal(row.state,'INCLUDED')
    assert.equal(row.completedOn,'2026-12-17')
    assert.equal(row.originalDeduction,amount)
    assert.equal(row.effectiveDeduction,amount)
    const adjustment = adjustments.page.items.find(t=>t.sourceType===type && t.sourceKey==='SC006-3')
    if (!day) {
      assert.equal(row.overdueStart,null)
      assert.match(row.reason,/不判延期/)
      assert.equal(adjustment,undefined)
    } else {
      assert.equal(adjustment?.originalDeduction,amount)
      assert.equal(adjustment?.effectiveDeduction,amount)
    }
  }
  return revision
}

async function visible(page,revision,amount) {
  const badge = new RegExp('月表版本\\s*'+revision+'(?![0-9])')
  await page.locator('.published-revision').filter({hasText:badge}).first().waitFor({timeout:55000})
  await page.getByRole('button',{name:'验收甲',exact:true}).click()
  await page.getByRole('button',{name:'技术支持计分依据',exact:true}).click()
  for (const type of types) {
    const row=page.locator('tbody tr').filter({hasText:type+' SC006-3'}).last()
    await row.waitFor()
    const cells=await row.locator('td').allTextContents()
    assert.equal(Number(cells[7]),amount)
    assert.equal(Number(cells[9]),amount)
  }
}

async function main() {
  let mode='clear'
  const server=startFixture(28999,'SC006',()=>mode)
  try {
    const api=await signIn()
    await withBrowser(async browser=>{
      const page=await login(browser)
      for (const [index,[phase,day,amount]] of phases.entries()) {
        await page.goto(root)
        await page.getByRole('button',{name:'验收甲',exact:true}).waitFor()
        mode=phase
        const start=Date.now()
        const batch=index===0
          ? [] : await Promise.all(types.map(type=>sync(api,type)))
        let revision
        while (!revision && Date.now()-start<60000) {
          try { revision=await snapshot(api,day,amount) }
          catch(error) { if (!error.message.includes(' 409 ')) throw error }
          if (!revision) await wait(500)
        }
        assert.ok(revision,phase+' publication not observed')
        await visible(page,revision,amount)
        // Start before dispatch so this bound includes the upstream response time.
        const elapsed=Date.now()-start
        console.log(JSON.stringify({phase,run:batch.map(b=>b.runId),revision,day,amount,elapsed}))
        assert.ok(elapsed<=60000)
        await page.goto('/performance-adjustments')
        await page.getByText(new RegExp('月表版本\\s*'+revision+'(?![0-9])')).first().waitFor()
      }
      const {revision}=await api(root+'?month='+month)
      for (const [id,ratio,bonus] of [['994001','34/35',6],['994002','20/35',1]]) {
        const path=apiPath+'/users/'+id
        const sheet=await api(path+'?revision='+revision)
        const evidence=await api(path+'/lines/SUPPORT?revision='+revision)
        assert.match(sheet.lines.find(line=>line.indicator==='SUPPORT').actual,new RegExp(ratio))
        assert.equal(evidence.bonus,bonus)
        console.log(ratio,bonus,revision)
      }
    })
  } finally {server.close();server.closeAllConnections()}
}
// T092. Run once after the dedicated matrix variant, never on the timed fixture.
// The only pre-seeded observations are old facts. Later revisions enter through the OA HTTP client.
const groups = [
  {type:'SER01', member:'991001', lead:'994166', role:'SUPPORT', base:50, owners:'验收甲、日期样本001',
    active:'05D工程师处理', done:'06任务关闭', field:'TJRQ05D'},
  {type:'SER02', member:'991002', lead:'994167', role:'RD', base:20, owners:'验收乙、日期样本005',
    active:'05工程师现场处理', done:'08任务关闭审批', field:'TJRQ05'}
]
const cases = [
  // Legacy applied 1 Dec, plan_on 8 Dec. Late completes the same two old facts with a real date.
  {id:'old', total:1, completed:1, assessable:0},
  {id:'late', total:1, completed:1, assessable:1, days:2},
  {id:'onTime', total:1, completed:1, assessable:1},
  {id:'workingLate', total:1, completed:0, assessable:1, days:2},
  {id:'doneNoDate', total:1, completed:1, assessable:0},
  {id:'workingNoDate', total:1, completed:0, assessable:0},
  {id:'mixed', total:35, completed:34, assessable:34},
  {id:'allMissing', total:35, completed:20, assessable:0}
]
function expectedPlan(test, n, cutoff) {
  if(n > test.assessable) return null
  if(test.id === 'workingLate') return new Date(Date.parse(cutoff)-2*86400000).toISOString().slice(0,10)
  return test.id==='late' ? '2026-12-15' : '2026-12-17'
}
function matrixServer(current, cutoff) {
  const {boundaries,select}=require('../../004-automate-oa-performance/e2e/oa-fixture.cjs')
  return require('node:http').createServer(async (req,res)=>{
    try {
      assert.equal(req.method,'POST')
      assert.equal(req.url,'/TuShu/getWorkflowInfo')
      let raw=''
      for await(const chunk of req){raw+=chunk;assert.ok(raw.length<=2000)}
      const {wftype,date}=JSON.parse(raw)
      const group=groups.find(g=>g.type===wftype)
      assert.ok(group)
      assert.equal(date,boundaries[wftype])
      const test=current()
      const [seed]=select(wftype,date)
      const data=Array.from({length:test.total},(_,i)=>({
        ...seed,DANH:'M006-'+(i+1),RENWCLR:group.owners,FUWRY:group.owners,
        NODENAME:i<test.completed?group.done:group.active,
        [group.field]:i<test.completed?'2026-12-17 10:00:00':null,
        YUJWCRQ:expectedPlan(test,i+1,cutoff)
      }))
      res.setHeader('Content-Type','application/json')
      res.end(JSON.stringify({code:'0',data}))
    }catch{res.writeHead(400).end()}
  }).listen(28999,'127.0.0.1')
}
async function verifyMatrixRow(api,list,group,test,lead) {
  const uid=lead?group.lead:group.member
  const entry=list.page.items.find(r=>r.userId===uid)
  const {revision,periodVersion,cutoffDate}=list
  const path=apiPath+'/users/'+uid
  const query='?revision='+revision+'&periodVersion='+periodVersion
  const [sheet,evidence,adjustment]=await Promise.all([
    api(path+query),api(path+'/lines/SUPPORT'+query+'&pageSize=50'),
    api(apiPath+'/adjustments?userId='+uid+'&indicator=SUPPORT&revision='+revision)
  ])
  for(const result of [sheet,evidence,adjustment]) {
    assert.deepEqual([result.revision,result.periodVersion,result.cutoffDate],[revision,periodVersion,cutoffDate])
  }
  assert.equal(entry.roleCode,group.role+(lead?'_LEAD':'_MEMBER'))
  assert.equal(sheet.roleCode,entry.roleCode)
  assert.equal(sheet.ruleVersion,'2E')
  assert.equal(adjustment.ruleVersion,'2E')
  const rows=evidence.page.items
  const days=test.days||0
  const deduction=days/2
  const quantity=test.total===35?1:0
  const punctual=test.assessable && !days?5:0
  const score=group.base+quantity+punctual-deduction
  assert.equal(Number(evidence.page.total),test.total)
  assert.equal(rows.length,test.total)
  assert.equal(rows.filter(r=>r.completedOn).length,test.completed)
  assert.equal(rows.filter(r=>r.plannedOn).length,test.assessable)
  for(let n=1;n<=test.total;n++) {
    const row=rows.find(r=>r.sourceKey==='M006-'+n)
    assert.ok(row)
    assert.equal(row.sourceType,group.type)
    assert.equal(row.state,'INCLUDED')
    assert.equal(row.nodeName,n<=test.completed?group.done:group.active)
    assert.equal(row.completionField,group.field)
    assert.equal(row.completedOn,n<=test.completed?'2026-12-17':null)
    assert.equal(row.plannedOn,expectedPlan(test,n,cutoffDate))
    assert.equal(row.overdueDays,days)
    assert.equal(row.originalDeduction,deduction)
    assert.equal(row.effectiveDeduction,deduction)
    if(!row.plannedOn) {
      assert.equal(row.overdueStart,null)
      assert.equal(row.overdueEnd,null)
      assert.match(row.reason,/不判延期/)
    }
  }
  const line=sheet.lines.find(l=>l.indicator==='SUPPORT')
  assert.ok(line.actual.includes('完成率 '+test.completed+'/'+test.total))
  assert.equal(evidence.bonus,quantity+punctual)
  assert.equal(evidence.deduction,deduction)
  for(const actual of [evidence.score,line.score,sheet.scores.SUPPORT,entry.scores.SUPPORT]) assert.equal(actual,score)
  assert.equal(Number(adjustment.page.total),days?1:0)
  if(days) {
    const [row]=adjustment.page.items
    assert.equal(row.sourceType,group.type)
    assert.equal(row.sourceKey,'M006-1')
    assert.equal(row.originalDeduction,deduction)
    assert.equal(row.effectiveDeduction,deduction)
  }
  return [test.id,group.type,entry.roleCode,revision,periodVersion,cutoffDate,test.completed+'/'+test.total,
    quantity,punctual,deduction,score,adjustment.page.total].join(' ')
}
async function matrix(){
  const api=await signIn()
  const first=await api(root+'?month='+month)
  assert.equal(first.serverMonth,month)
  assert.equal(first.ruleVersion,'2E')
  assert.ok(first.cutoffDate>='2026-12-17')
  let current,previous
  const server=matrixServer(()=>current,first.cutoffDate)
  try{
    for(const type of types) await configure(api,type)
    for(const test of cases) {
      current=test
      const runs=previous?await Promise.all(types.map(t=>sync(api,t))):[]
      const deadline=Date.now()+60000
      for(;;){
        assert.ok(Date.now()<deadline,'automatic publication missing for '+test.id)
        await wait(750)
        const list=await api(root+'?month='+month+'&pageSize=100')
        if(list.revision===previous || list.live?.state!=='CURRENT') continue
        const more=await api(root+'?month='+month+'&pageNum=2&pageSize=100')
        if(list.revision!==more.revision || list.periodVersion!==more.periodVersion) continue
        assert.equal(list.cutoffDate,first.cutoffDate)
        assert.equal(list.ruleVersion,'2E')
        list.page.items.push(...more.page.items)
        assert.equal(list.page.items.length,169)
        // Both batches must have reached a single publication, including when the two commits straddle a poll.
        const check=await Promise.all(groups.map(g=>api(apiPath+'/users/'+g.member+'/lines/SUPPORT?revision='+list.revision)))
        if(check.some(e=>Number(e.page.total)!==test.total || e.page.items[0]?.plannedOn!==expectedPlan(test,1,list.cutoffDate)
          || !!e.page.items[0]?.completedOn!==!!test.completed)) continue
        const results=[]
        for(const group of groups) for(const lead of [false,true]) results.push(await verifyMatrixRow(api,list,group,test,lead))
        console.log(test.id,'batches',runs.map(r=>r.runId).join('/'))
        for(const row of results) console.log('PASS',row)
        previous=list.revision
        break
      }
    }
  }finally{server.close();server.closeAllConnections()}
}
;(process.argv.includes('--matrix')?matrix:main)().catch(error=>{console.error(error.stack);process.exitCode=1})
