// Run after adjustment-scope.cjs on a disposable copy. The revocation case needs an external fixture switch.
const assert=require('node:assert/strict')
const {chromium}=require('playwright')
const baseURL='http://127.0.0.1:25137'
const prefix='/api/performance/reviews/2026-11/adjustments'
const button=(scope,name)=>scope.getByRole('button',{name,exact:true})
const field=(scope,name)=>scope.getByLabel(name,{exact:true})
const matrix=[['adjust1','993003','SUPPORT'],['adjust2','993004','RD']]
async function read(page,path,click,method='GET'){
  const [response]=await Promise.all([page.waitForResponse(res=>new URL(res.url()).pathname===path &&
    res.request().method()===method && !res.request().failure()),click()])
  assert.equal(response.status(),200,path)
  return (await response.json()).data
}
async function enter(page,account,target) {
  page.setDefaultTimeout(10000)
  await page.goto('/login')
  await page.locator('[name=username]').fill(account)
  await page.locator('[name=password]').fill(process.env.PRD_DEMO_CRED)
  const auth=await read(page,'/api/auth/login',()=>button(page,'登录').click(),'POST')
  assert.equal(auth.user.monthlyAdjustmentEntry,true)
  assert.equal(auth.user.userNo,account)
  const context=await read(page,'/api/performance-adjustments/context',
    ()=>page.locator('.nav-link[href="/performance-adjustments"]').click())
  assert.equal(context.canViewLegacy,false)
  const month=page.locator('.list-filters input[type=month]')
  await month.waitFor()
  if(await month.inputValue()!=='2026-11') await read(page,prefix,()=>month.fill('2026-11'))
  await page.locator('.monthly-table tbody tr').filter({hasText:target==='993003'?'adjust3':'adjust4'}).first().waitFor()
  return auth.accessToken
}
async function steps(browser,[account,target,indicator]){
  const context=await browser.newContext({baseURL})
  const page=await context.newPage()
  const errors=[]
  page.on('pageerror',e=>errors.push(e.message))
  const token=await enter(page,account,target)
  const choose=key=>read(page,prefix,()=>page.locator('#adjustment-indicator').selectOption(key))
  const dialog=page.locator('dialog[open]')
  const member=target==='993003'?'adjust3':'adjust4'
  const row=page.locator('.monthly-table tbody tr').filter({hasText:member}).first()
  const commit=async (op,manual=false)=>{
    const reason='UI-'+account+'-'+op
    await field(dialog,manual?op==='REMOVE'?'删除原因':'事项说明':'调整说明').fill(reason)
    const save=button(dialog,op==='REMOVE'?'确认删除':op==='RESTORE'?'确认恢复':'保存调整')
    const [receipt,detail]=await Promise.all([read(page,prefix+'/changes',()=>save.click(),'POST'),
      read(page,prefix+'/detail',()=>{})])
    assert.equal(detail.changeId,receipt.changeId)
    assert.equal(detail.userId,target)
    assert.equal(detail.total,undefined)
    if(manual){
      assert.equal(detail.scoringMode,'RECORD_ONLY')
      assert.equal(detail.totalDelta,0)
      await dialog.getByText(/仅登记，不计分/).first().waitFor()
    } else assert.equal(detail.effectiveDeduction,op==='SET'?0:detail.originalDeduction)
    await button(dialog,'关闭').click()
    await dialog.waitFor({state:'hidden'})
    console.log('PASS UI',account,op,receipt.revision)
  }
  const data=await choose(indicator)
  assert.ok(data.page.items.every(r=>r.title===undefined))
  if(process.env.PRD_SCOPE_REVOKE==='true'){
    let release,ready
    const gate=new Promise(r=>release=r)
    const waiting=new Promise(r=>ready=r)
    await page.route('**/adjustments/detail?*',async route=>{
      const previous=await route.fetch()
      ready()
      await gate
      await route.fulfill({response:previous}).catch(()=>{})
    })
    await button(row,'详情').click()
    await waiting
    console.log('READY revoke adjust1. Waiting for isolated role switch without a new revision')
    await dialog.waitFor({state:'hidden',timeout:90000})
    release()
    await page.waitForURL('**/forbidden',{timeout:15000})
    const task=data.page.items.find(r=>r.userId===target)
    const response=await fetch(baseURL+prefix+'/changes',{method:'POST',headers:{Authorization:'Bearer '+token,
      'Content-Type':'application/json'},body:JSON.stringify({operation:'SET',indicator,userId:target,
      inputId:task.inputId,revision:data.revision,version:task.version,periodVersion:data.periodVersion,
      description:'撤权拒绝',requestId:'revoke-'+Date.now(),fixedDeduction:0})})
    assert.equal(response.status,403)
    assert.equal(await dialog.count(),0)
    assert.ok(!(await page.locator('body').innerText()).includes(member))
    console.log('PASS revoked, delayed response ignored, direct save denied at revision',data.revision)
    await context.close()
    return
  }
  await button(row,'修改扣分').click()
  await field(dialog,'最终扣分').fill('0')
  await commit('SET')
  await button(row,'恢复规则值').click()
  await commit('RESTORE')
  await choose('MANAGEMENT')
  const employee=page.locator('#adjustment-user-filter')
  await page.locator('.el-select__wrapper').filter({has:employee}).click()
  await employee.fill(member)
  await page.getByRole('option',{name:new RegExp(member)}).click()
  await read(page,prefix,()=>button(page,'查询').click())
  for(const [op,label] of [['ADD','新增'],['EDIT','编辑'],['REMOVE','删除']]){
    const editor=await read(page,prefix+'/editor-context',()=>button(op==='ADD'?page:row,label).click())
    assert.equal(editor.scoringMode,'RECORD_ONLY')
    assert.equal(editor.userId,target)
    if(op==='ADD') await field(dialog,'依据编号').fill('UI-'+account)
    if(op==='EDIT') await field(dialog,'次数').fill('2')
    await commit(op,true)
  }
  assert.deepEqual(errors,[])
  await context.close()
}
async function run(){
  assert.equal(process.env.PRD_DB_NAME,'prdmanage_review_e2e7')
  assert.equal(process.env.PRD_DB_PORT,'23437')
  assert.equal(process.env.PRD_REDIS_PORT,'26437')
  assert.ok(process.env.PRD_DEMO_CRED)
  const browser=await chromium.launch({channel:'msedge',headless:true,args:['--disable-background-networking','--no-first-run']})
  try{
    for(const actor of matrix) {
      await steps(browser,actor)
      if(process.env.PRD_SCOPE_REVOKE==='true')break
    }
  }finally{await browser.close()}
}
run().catch(e=>{console.error(e);process.exitCode=1})
