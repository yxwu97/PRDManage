// T059, local throwaway fixture only. No network access other than the local Vite proxy.
const { chromium } = require('playwright')
const assert = require('node:assert/strict')
const BASE = 'http://127.0.0.1:25137'
const review = '/performance/reviews'
const month = '2026-11'
const root = review + '/' + month
const person = root + '/users/991001'
const errors = []
const log = (label,info='ok') => console.log(label, info)
const click = (p,name) => p.getByRole('button',{ name, exact:true }).click()
async function response(p,path,act,method='GET') {
  const [r] = await Promise.all([p.waitForResponse(r=>r.url().startsWith(BASE+'/api/'+path) && r.request().method()===method), act()])
  if(r.status()!==200) throw Error(path+' response='+r.status()+': '+(await r.json()).message)
  return r
}
async function enter(browser,account) {
  const c = await browser.newContext({viewport:{width:1280,height:900},baseURL:BASE})
  await c.route('**/*',r => new URL(r.request().url()).origin===BASE?r.continue():r.abort())
  const p=await c.newPage()
  p.setDefaultTimeout(12000)
  p.on('pageerror',e=>errors.push(e.message))
  await p.goto('/login')
  await p.locator('[name=username]').fill(account)
  await p.locator('[name=password]').fill(process.env.PRD_DEMO_CRED)
  const r=await response(p,'auth/login',()=>click(p,'登录'),'POST')
  const user=(await r.json()).data
  assert.equal(user.user.userNo,account)
  assert.equal(user.user.monthlyReviewEnabled,true)
  assert.equal(user.user.legacyLastMonth,'2026-10')
  const api=async(path,method='GET',data=undefined,expected=200)=>{
    const out=await c.request.fetch(BASE+'/api'+path,{method,headers:{Authorization:'Bearer '+user.accessToken},data})
    if(out.status()!==expected) throw Error(method+' '+path+' expected '+expected+' received '+out.status()+' '+(await out.json()).message)
    return (await out.json()).data
  }
  const open=async()=>{
    await response(p,'performance/reviews?',()=>p.goto(review))
    const input=p.locator('input[type=month]')
    if(await input.inputValue()!==month) await response(p,'performance/reviews?month='+month,()=>input.fill(month))
    await p.getByRole('button',{name:'验收甲',exact:true}).waitFor()
  }
  await open()
  return {p,api,open}
}
async function submit(p,personName,label,proposal=false){
  await click(p,personName)
  await click(p,label+'计分依据')
  await click(p,'编辑事件')
  if(proposal){
    await click(p,'添加事件')
    await p.getByLabel('认定分值').fill('3')
    await p.getByLabel('依据编号').fill('PROPOSAL-03')
  }else{
    await p.getByLabel('已核实为零次').check()
  }
  const r=await response(p,'performance/reviews/'+month+'/users/',()=>click(p,'保存并重算'),'POST')
  await p.getByRole('button',{name:personName,exact:true}).waitFor()
  return (await r.json()).data
}
async function feedback(p,label,value){
  await click(p,'验收甲')
  await p.getByLabel(label,{exact:true}).fill(value)
  if(label==='本人签字确认') assert.equal(await p.getByText('核对完成后方可签字或批准。',{exact:true}).count(),0)
  const result=await response(p,'performance/reviews/'+month+'/users/',()=>click(p,'保存修改项'),'PATCH')
  await p.getByRole('button',{name:'验收甲',exact:true}).waitFor()
  return (await result.json()).data
}
async function main(){
  assert.ok(process.env.PRD_DEMO_CRED)
  const browser=await chromium.launch({channel:'msedge',headless:true,args:['--disable-background-networking','--no-first-run','--no-default-browser-check']})
  try {
    const admin=await enter(browser,'e2eadmin')
    const p=admin.p
    const api=admin.api
    const list=()=>api(review+'?month='+month)
    let state=await list()
    log('admin login, month, phase',state.periodState)
    assert.equal(state.periodState,'PREVIEW')
    assert.equal(state.page.total,2)
    assert.deepEqual(state.page.items.map(x=>x.userId).sort(),['991001','991002'])
    assert.equal(state.revision,null)
    {
      await click(p,'按月核算')
      const calc=await response(p,'performance/reviews/'+month+'/calculate',()=>click(p,'确认核算'),'POST')
      const body=calc.request().postDataJSON(), result=(await calc.json()).data
      assert.equal(result.pendingCount,2)
      assert.deepEqual(await api(root+'/calculate','POST',body),result)
      await api(root+'/calculate','POST',{...body,revision:'99'},409)
      await api(root+'/calculate','POST',{...body,requestId:'stale-start'},409)
      state=await list()
      assert.equal(state.page.total,2)
      assert.equal(state.revision,'1')
      log('calculate, identical retry, conflicting payload, stale request',state.revision)
    }
    const revision=()=>state.revision
    const sheet=()=>api(person+'?revision='+revision())
    const lines=await sheet()
    assert.equal(lines.scores.SUPPORT,50.5)
    assert.equal(lines.scores.RD,20)
    assert.equal(lines.lines.length,6)
    for(const [label,code] of [['研发规范达成','STANDARD'],['培训','TRAINING'],['客户满意度','CUSTOMER'],['合理化建议及提案','PROPOSAL']]){
      if(lines.scores[code] == null) await submit(p,'验收甲',label,code==='PROPOSAL')
    }
    state=await list()
    const ready=await sheet()
    assert.equal(ready.total,103.5)
    assert.equal(ready.state,'READY')
    assert.equal(ready.lines.reduce((s,l)=>s+l.score,0),ready.total)
    log('40 orders + 3 days overdue; 4 event updates; support/total',[ready.scores.SUPPORT,ready.total])
    assert.ok(!ready.selfConfirmation && !ready.approval && !ready.feedback)
    {
      assert.equal(state.periodState,'PENDING')
      await feedback(p,'考核反馈','已核实任务')
      assert.equal((await sheet()).approval,null)
      await api(person+'/feedback','PATCH',{requestId:'stale-feedback',revision:revision(),version:'0',feedback:'过期'},409)
    }
    const limited=await enter(browser,'e2eself')
    const a=limited.api
    const restricted=await a(review+'?month='+month)
    assert.equal(restricted.page.total,1)
    assert.equal(restricted.page.items[0].visibility,'LIMITED')
    assert.equal(restricted.page.items[0].total,null)
    assert.equal(restricted.page.items[0].scores.SUPPORT,null)
    assert.equal(await limited.p.getByRole('button',{name:'按月核算'}).count(),0)
    await a(root+'/users/991002?revision='+revision(),'GET',undefined,404)
    await a(root+'/calculate','POST',{revision:revision(),requestId:'no-calc'},403)
    await a('/oa-sync/review-backfill','POST',{requestId:'denied-backfill',workflowType:'SER01',runId:'991007'},403)
    await a(root+'/freeze','POST',{revision:revision(),version:'0',requestId:'no-freeze'},403)
    await a(person+'/events','POST',{requestId:'no-event'},403)
    await a(person+'/feedback','PATCH',{requestId:'no-approval',approval:'不得批准'},403)
    let all=[]
    for(const n of [1,2,3]){
      const page=await a(person+'/lines/SUPPORT?revision='+revision()+'&pageNum='+n+'&pageSize=10')
      assert.equal(page.visibility,'LIMITED')
      assert.equal(page.score,null)
      assert.equal(page.page.total,23)
      assert.equal(page.page.items.length,n===3?3:10)
      for(const item of page.page.items){
        assert.equal(item.businessNo,item.sourceKey)
        assert.match(item.label,/^验收单-/)
      }
      all.push(...page.page.items.map(x=>x.sourceKey))
    }
    assert.equal(new Set(all).size,23)
    assert.ok(all.every(x=>/^DEMO-/.test(x)&&Number(x.slice(5))<=23))
    log('permission guards, denied calc, freeze, update, approval, cross-user detail; LIMITED pages','403/404 + 10/10/3')
    const lp=limited.p
    await click(lp,'验收甲')
    await click(lp,'技术支持计分依据')
    const details=lp.locator('[aria-label=依据明细] tbody tr')
    await details.first().waitFor()
    assert.equal(await details.count(),20)
    await click(lp.locator('.evidence'),'末页')
    await lp.getByText('验收单-23',{exact:true}).waitFor()
    assert.equal(await details.count(),3)
    await limited.open()
    log('UI evidence pagination, historical titles','20/3')
    {
      await feedback(limited.p,'本人签字确认','已核对')
      const signed=await sheet()
      assert.equal(signed.selfConfirmation,'已核对')
      assert.equal(signed.approval,null)
    }
    {
      await admin.open()
      await feedback(p,'批准','同意')
      const signed=await sheet()
      assert.equal(signed.approval,'同意')
      const update={revision:revision(),version:signed.version,requestId:'protected-claim',indicator:'STANDARD',confirmedZero:true,events:[]}
      await api(person+'/events','POST',update,409)
      assert.equal((await list()).revision,revision())
      assert.deepEqual(await sheet(),signed)
    }
    log('personal signature while peer pending, approval, rollback confirmed')
    const peer=await api(root+'/users/991002?revision='+revision())
    for(const [label,code] of [['研发规范达成','STANDARD'],['培训','TRAINING'],['客户满意度','CUSTOMER'],['合理化建议及提案','PROPOSAL']]){
      if(peer.scores[code]==null) await submit(p,'验收乙',label)
    }
    state=await list()
    assert.equal((await sheet()).approval,'同意')
    assert.equal((await sheet()).total,103.5)
    {
      assert.equal(state.periodState,'READY')
      await click(p,'冻结成绩')
      const freeze=await response(p,'performance/reviews/'+month+'/freeze',()=>click(p,'确认冻结'),'POST')
      assert.deepEqual(await api(root+'/freeze','POST',freeze.request().postDataJSON()),(await freeze.json()).data)
    }
    state=await list()
    assert.equal(state.periodState,'FROZEN')
    assert.equal((await api(root+'/users/991002?revision='+revision())).approval,null)
    await api(root+'/calculate','POST',{requestId:'deny-frozen',revision:revision()},409)
    await api(person+'/feedback','PATCH',{requestId:'deny-frozen-write',feedback:'改写',revision:revision(),version:(await sheet()).version},409)
    log('peer events, freeze and retry, frozen calc and feedback denied',state.periodState)
    for(const [endpoint,title] of [['score-detail','归档工单'],['task-score-detail','归档任务']]){
      const data=await api('/performance/users/991001/'+endpoint+'?month=2026-10')
      assert.ok(JSON.stringify(data).includes(title),'archived title missing '+title)
    }
    await p.goto('/performance')
    await p.getByText('验收甲',{exact:true}).first().waitFor()
    assert.ok((await p.locator('body').innerText()).includes('历史只读'))
    for(const path of ['/performance','/performance/tasks']){
      const old=await api(path+'?month=2026-10')
      assert.ok(JSON.stringify(old).includes('验收甲'))
      await api(path+'?month=2026-11','GET',undefined,409)
    }
    await p.goto('/performance-adjustments')
    await p.getByText('归档工单',{exact:true}).first().waitFor()
    assert.equal(await p.getByRole('button',{name:'新增调整'}).count(),0)
    await api('/performance-adjustments/991006?version=0','DELETE',undefined,409)
    log('legacy history sheets and adjustment read-only routes')
    const backfill={requestId:'old-batch',workflowType:'SER01',runId:'991007'}
    const result=await api('/oa-sync/review-backfill','POST',backfill)
    assert.equal(result.observed,40)
    assert.equal(result.inserted,0)
    assert.deepEqual(await api('/oa-sync/review-backfill','POST',backfill),result)
    log('backfill retry does not duplicate historical records',result.observed)
    assert.deepEqual(errors,[])
    log('T059 real UI + API completed')
  }catch(e){
    console.error('Stopped during the isolated UI verification')
    throw e
  }finally{await browser.close()}
}
main().catch(e=>{console.error(e.stack);process.exitCode=1})
