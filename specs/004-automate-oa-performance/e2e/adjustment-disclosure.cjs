// Real Vue bundle, entirely mocked transport. No listener, application credentials or database.
const assert = require('node:assert/strict')
const path = require('node:path')
const {chromium} = require('playwright')
const root = path.resolve(__dirname, '../../..')
const dist = path.join(root,process.env.PRD_SCOPE_ISOLATED_BUILD==='true' ? '.local/plan004/scope-ui-dist' : 'prdmanage-frontend/dist')
// Pass --contract after ReviewAdjustmentScopeContractTest to replay the application's real stamps.
const stamps=process.argv.includes('--contract')
  ? require(path.join(root,'prdmanage-backend/target/review-access-fixture.json')) : null
if(stamps){
  for(const key of ['initial','added','addedPrior','removed','removedPrior','removedInitial','newOnlyRemoved'])
    assert.match(stamps[key],/^[0-9a-f]{64}$/)
  console.log('Replaying server authorization stamps from the isolated contract test')
}
const origin='http://review-fixture.invalid'
const month='2026-12'
const list='/api/performance/reviews/'+month+'/adjustments'
const button=(scope,name)=>scope.getByRole('button',{name,exact:true})
const dialog=page=>page.locator('dialog[open]')
const visible=async (page,show=true)=>page.evaluate(show=>{
  Object.defineProperty(document,'hidden',{configurable:true,value:!show})
  document.dispatchEvent(new Event('visibilitychange'))
},show)
const row=id=>({
  month,userId:id,userNo:'fixture-'+id,displayName:'人员-'+id,roleCode:'RD_MEMBER',version:'0',
  indicator:'RD',sourceType:'RD_TASK',sourceKey:id,inputId:id,originalDeduction:1,effectiveDeduction:1,
  overdueDays:2,businessNo:'TASK-'+id,status:'ORIGINAL',actions:['SET'],
})
async function run(){
  const browser=await chromium.launch({channel:'msedge',headless:true,args:['--disable-background-networking','--no-first-run']})
  const context=await browser.newContext({baseURL:origin})
  const errors=[]
  let mode='original',revision='75',writes=0,sessionReads=0
  let reader=true,archive=false,releaseList,startedList,releaseEvidence
  let holdScore, releaseScore
  let genericLookups=0, releasePeople, peopleStarted
  const peoplePending=new Promise(resolve=>{peopleStarted=resolve})
  let delayEvidence=false, delayDetail=false, releaseDetail, detailStarted
  const heldDetail=new Promise(resolve=>{detailStarted=resolve})
  const started=new Promise(resolve=>{startedList=resolve})
  const person={userId:'42',displayName:'月表读者',roleCode:'RD_MEMBER',version:'1',scores:{RD:49}}
  const records=()=>mode==='narrow'?[row('43')]:[row('42'),row('43')]
  let pollLive,rowLive,sheetLive,evidenceLive
  let serverMonth=month, ahead=false, periodOnly=false
  const raceStamp=()=>mode==='original'?(stamps?.added??'added'):(stamps?.newOnlyRemoved??'removed-new')
  const shown=(live=rowLive)=>live ? {...status(),...(ahead?{revision:'76',periodVersion:'76'}:{}),live,accessStamp:raceStamp()} : ahead ? {...status(),revision:'76',periodVersion:'76',accessStamp:raceStamp(),
    live:{state:'FAILED',cutoffDate:'2026-12-23',reasonCode:'INTERRUPTED',lastSuccessAt:'2026-12-23T03:23:45Z'}} : status()
  const status=()=>({month,serverMonth,live:serverMonth===month?{state:'CURRENT',cutoffDate:revision==='75'?'2026-12-23':'2026-12-24'}:null,
    revision,periodVersion:revision,accessStamp:stamps && !reader ?
      (revision==='75'?stamps.initial:revision==='76'?stamps.added:stamps.removed) : mode+'-'+revision})
  const result=items=>({items,pageNum:1,pageSize:10,total:items.length})
  await context.addInitScript(()=>{
    sessionStorage.setItem('prdmanage.session',JSON.stringify({accessToken:'synthetic',expiresAt:'2100-01-01T00:00:00Z'}))
  })
  await context.route('**/*',async route=>{
    const request=route.request()
    const url=new URL(request.url())
    if(url.origin!==origin) return route.abort()
    const p=url.pathname
    if(!p.startsWith('/api/')){
      const file=/^\/assets\/[\w.-]+$/.test(p)||p==='/version.json'?p.slice(1):'index.html'
      return route.fulfill({path:path.join(dist,file)})
    }
    const reply=(data,code=200)=>route.fulfill({status:code,json:{code,message:code===200?'ok':'范围已变化',data}})
    if(request.method()!=='GET'){ writes++;return reply({},403) }
    if(p==='/api/auth/me'){
      sessionReads++
      return reply({id:'1',displayName:'组长',userNo:'leader',monthlyAdjustmentEntry:!reader && mode!=='lost',systemAdmin:false,
        legacyLastMonth:archive?'2026-11':null,monthlyReviewEnabled:true,roleCodes:[],permissions:{PERFORMANCE:['VIEW'],...(archive && mode!=='lost'?{PERFORMANCE_ADJUSTMENT:['VIEW']}:{})},menus:archive && mode!=='lost'?['PERFORMANCE_ADJUSTMENT']:[]})
    }
    if(archive && ['/api/performance','/api/performance/tasks'].includes(p)){
      const task=p.endsWith('tasks')
      return reply(result(mode==='denied'?[]:[{userId:'42',displayName:task?'研发档案':'工单档案',adjustmentScore:task?1:2,score:90,finalScore:91}]))
    }
    if(archive && /^\/api\/performance\/users\/42\/(task-)?score-detail$/.test(p)){
      if(mode==='denied'||mode==='offline')return reply({},mode==='denied'?404:503)
      const readable=mode==='original'
      const allowed=mode!=='lost'
      const detail={month:'2026-11',statEndDate:'2026-11-30',userId:'42',displayName:'档案得分人',
        score:90,baseScore:90,overdueDays:0,overdueDeduction:0,adjustmentScore:1,finalScore:91,maxFinalScore:120,
        noOverdueBonus:0,applicationBonus:0,penalties:[],tasksVisible:true,adjustmentCount:1,
        adjustmentsVisible:allowed,adjustments:allowed?[{id:'42',moduleType:p.includes('task-')?'RD_PROJECT':'ISSUE',
          businessReadable:readable,businessName:readable?'得分关联业务':null,description:'得分调整说明',
          adjustedByName:'得分调整人',adjustmentScore:1}]:[]}
      if(holdScore){
        holdScore=false
        await new Promise(resolve=>{releaseScore=resolve})
      }
      return reply(detail)
    }
    if(archive && p==='/api/performance/users/42/adjustments'){
      if(mode==='denied')return reply({},404)
      const dimension=url.searchParams.get('dimension')
      const items=(dimension==='TASK'?['42']:['44','45']).map(id=>({id,moduleType:dimension==='TASK'?'RD_PROJECT':'OTHER',
        businessReadable:mode==='original',businessName:'历史业务'+id,adjustmentScore:1}))
      return reply({month:'2026-11',dimension,userId:'42',displayName:'受限员工汇总',adjustmentScore:items.length,
        adjustmentsVisible:mode!=='lost',adjustmentCount:items.length,items:mode==='lost'?[]:items})
    }
    if(archive && p==='/api/performance-adjustments/context'){
      if(mode==='lost')return reply({},403)
      return reply({currentMonth:month,activationMonth:month,cutoverState:'ACTIVE',canViewMonthly:false,
        canViewLegacy:true,legacyAccessStamp:url.searchParams.get('legacyMonth')==='202611'?mode:undefined})
    }
    if(archive && p.endsWith('/preview'))return route.fulfill({contentType:'image/png',body:Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=','base64')})
    if(archive && p==='/api/performance-adjustments/42'){
      if(mode==='narrow') return reply({},404)
      const readable=mode==='original'
      const detail={id:'42',userId:'42',assessmentMonth:'202611',userName:'档案-42',moduleType:'RD_PROJECT',
        businessReadable:readable,businessName:readable?'旧项目名称':null,businessId:readable?'67':null,
        performanceDeduction:0,adjustmentScore:1,scoreAfterAdjustment:1,attachments:readable?[{fileId:'1',originalName:'历史凭证.png',mediaType:'image/png'}]:[],description:'历史调整说明'}
      if(delayDetail){
        delayDetail=false
        await new Promise(resolve=>{releaseDetail=resolve;detailStarted()})
      }
      return reply(detail)
    }
    if(archive && p==='/api/users/options')genericLookups++
    if(archive && p==='/api/performance-adjustments/people'){
      assert.equal(url.searchParams.get('assessmentMonth'),'202611')
      const items=records().map(r=>({...r,displayName:'档案候选-'+r.userId}))
      if(url.searchParams.get('q')==='hold'){
        peopleStarted()
        await new Promise(resolve=>{releasePeople=resolve})
      }
      return reply(result(items))
    }
    if(archive && p==='/api/performance-adjustments'){
      const items=records().map(r=>({...r,id:r.userId,userName:'档案-'+r.userId,assessmentMonth:'202611',
        moduleType:'OTHER',performanceDeduction:0,adjustmentScore:1,scoreAfterAdjustment:1}))
      if(url.searchParams.get('q')==='slow'){
        startedList()
        await new Promise(resolve=>{releaseList=resolve})
      }
      return reply(result(items))
    }
    if(p==='/api/performance-adjustments/context')return reply({currentMonth:month,activationMonth:month,
      cutoverState:'ACTIVE',canViewMonthly:true,canViewLegacy:false})
    if(p.endsWith('/refresh-status')) {
      if(mode==='lost')return reply({},403)
      if(mode==='offline')return reply({},503)
      const prior=url.searchParams.get('previousRevision')
      if(ahead){
        const initial=stamps?.initial??'initial'
        return reply({...status(),live:pollLive??status().live,periodVersion:periodOnly?'77':revision,accessStamp:revision==='75'?initial:raceStamp(),
          previousAccessStamp:prior==='75'?initial:null})
      }
      if(stamps && !reader){
        const accessStamp=revision==='75'?stamps.initial:revision==='76'?stamps.added:stamps.removed
        const previousAccessStamp=!prior||prior===revision?null:revision==='76'?stamps.addedPrior
          :prior==='75'?stamps.removedInitial:stamps.removedPrior
        return reply({...status(),accessStamp,previousAccessStamp})
      }
      return reply({...status(), accessStamp:mode+'-'+revision,
        previousAccessStamp:prior ? mode+'-'+prior : null})
    }
    if(p==='/api/performance/reviews')return reply({...shown(),permissions:['CALCULATE'],page:result([person]),cutoffDate:'2026-12-23'})
    if(p.endsWith('/users/42'))return reply({...person,...shown(sheetLive),permissions:[],adjustmentActions:{TRAINING:['ADD']},
      lines:[{indicator:'RD',name:'研发',score:49},{indicator:'TRAINING',name:'培训',score:5}]})
    if(p.endsWith('/lines/TRAINING'))return reply({...shown(),visibility:'FULL',confirmedZero:false,page:result([])})
    if(p.endsWith('/lines/RD')){
      const evidence=mode==='original'?[{sourceType:'RD_TASK',sourceKey:'42',label:'授权原单标题'}]:[]
      if(delayEvidence){
        delayEvidence=false
        await new Promise(resolve=>{releaseEvidence=resolve})
      }
      return reply({...shown(evidenceLive),visibility:'LIMITED',page:result(evidence)})
    }
    if(p===list)return reply({...shown(),availability:'READY',allowedCreates:['TRAINING'],cutoffDate:'2026-12-23',
      periodState:'PENDING',page:result(records())})
    if(p===list+'/detail')return reply({...row(url.searchParams.get('userId')),cutoffDate:'2026-12-23',deleted:false})
    return reply({})
  })
  async function open(){
    const page=await context.newPage()
    page.on('pageerror',e=>errors.push(e.message))
    page.setDefaultTimeout(6000)
    await page.goto('/performance-adjustments')
    await page.getByText('人员-42').first().waitFor()
    await button(page,'修改扣分').first().click()
    await dialog(page).getByLabel('调整说明',{exact:true}).fill('draft-42')
    return page
  }
  try{
    const menu=page=>page.locator('.nav-link[href="/performance-adjustments"]')
    const workspace=await context.newPage()
    workspace.setDefaultTimeout(6000)
    await workspace.clock.install({time:new Date('2026-12-23T04:00:00Z')})
    reader=false
    await workspace.goto('/password')
    await menu(workspace).waitFor()
    reader=true
    await workspace.clock.fastForward(31000)
    await menu(workspace).waitFor({state:'detached'})
    await visible(workspace,false)
    reader=false
    await visible(workspace)
    await menu(workspace).waitFor()
    archive=true
    reader=true
    await Promise.all([workspace.waitForResponse(r=>r.url().endsWith('/auth/me')),visible(workspace)])
    await menu(workspace).waitFor()
    archive=false
    await workspace.goto('/performance/reviews')
    await button(workspace,'月表读者').waitFor()
    assert.equal(await menu(workspace).count(),0)
    reader=false
    mode='narrow'
    await workspace.clock.fastForward(11000)
    await menu(workspace).waitFor()
    mode='original'
    reader=true
    await workspace.clock.fastForward(11000)
    await menu(workspace).waitFor({state:'detached'})
    await workspace.close()
    console.log('PASS same-month menu loss and restoration on workspace, review stamp and independent archive')
    const sheet=await context.newPage()
    sheet.on('pageerror',e=>errors.push(e.message))
    sheet.setDefaultTimeout(6000)
    await sheet.clock.setFixedTime(new Date('2026-12-23T04:00:00Z'))
    await sheet.goto('/performance/reviews')
    const published=require(path.join(dist,'version.json'))
    await sheet.locator('button.release-link').click()
    await sheet.locator('.release-date time').waitFor()
    assert.equal(await sheet.locator('.release-date time').getAttribute('datetime'),published.releasedAt)
    assert.deepEqual(await sheet.locator('.release-notes li').allTextContents(),published.changes)
    assert.equal(await sheet.locator('button.release-link').innerText(),'v'+published.version)
    await sheet.keyboard.press('Escape')
    console.log('PASS workspace release dialog',published.version,published.releasedAt)
    await button(sheet,'月表读者').click()
    await button(sheet,'研发计分依据').click()
    await sheet.getByText('授权原单标题').waitFor()
    mode='narrow'
    await visible(sheet)
    await dialog(sheet).first().waitFor({state:'hidden'})
    await button(sheet,'月表读者').click()
    await Promise.all([sheet.waitForResponse(r=>r.url().includes('/lines/RD')),button(sheet,'研发计分依据').click()])
    await sheet.getByText('无可见记录').waitFor()
    assert.equal(await sheet.getByText('授权原单标题').count(),0)
    mode='original'
    await sheet.reload()
    await button(sheet,'月表读者').click()
    delayEvidence=true
    await Promise.all([sheet.waitForRequest(r=>r.url().includes('/lines/RD')),button(sheet,'研发计分依据').click()])
    mode='narrow'
    await visible(sheet)
    await dialog(sheet).first().waitFor({state:'hidden'})
    await button(sheet,'月表读者').click()
    await button(sheet,'研发计分依据').click()
    await sheet.getByText('无可见记录').waitFor()
    const oldResponse=sheet.waitForResponse(r=>r.url().includes('/lines/RD'))
    releaseEvidence()
    await (await oldResponse).finished()
    await sheet.evaluate(()=>new Promise(resolve=>requestAnimationFrame(()=>requestAnimationFrame(resolve))))
    assert.equal(await sheet.getByText('授权原单标题').count(),0)
    mode='original'
    await sheet.reload()
    await button(sheet,'按月核算').click()
    revision='76'
    await visible(sheet)
    await sheet.getByText(/正在显示第 75 版.*待刷新/).waitFor()
    assert.ok(await button(sheet,'确认核算').isDisabled())
    assert.equal(await sheet.getByText(/已核对最新数据/).count(),0)
    revision='75'
    ahead=true
    await sheet.reload()
    await sheet.getByText(/更新失败，将自动重试/).waitFor()
    assert.equal(await sheet.getByText(/已核对最新数据/).count(),0)
    await button(sheet,'月表读者').click()
    await button(sheet,'研发计分依据').click()
    await sheet.getByText('授权原单标题').waitFor()
    reader=false
    const early=await open()
    revision='76'
    mode='narrow'
    for(const page of [sheet,early]){
      await visible(page)
      await dialog(page).first().waitFor({state:'hidden'})
      assert.doesNotMatch(await page.locator('body').innerText(),/授权原单标题|人员-42/)
    }
    await early.getByText('人员-43').first().waitFor()
    await early.close()
    console.log('PASS displayed 76 loses only the new project while 75 stays authorized in both views')
    reader=true
    mode='original'
    revision='75'
    await sheet.reload()
    await button(sheet,'月表读者').click()
    delayEvidence=true
    await Promise.all([sheet.waitForRequest(r=>r.url().includes('/lines/RD')),button(sheet,'研发计分依据').click()])
    mode='narrow'
    revision='76'
    const [checked]=await Promise.all([sheet.waitForRequest(r=>r.url().includes('/refresh-status')),visible(sheet)])
    assert.equal(new URL(checked.url()).searchParams.get('previousRevision'),'76')
    await dialog(sheet).first().waitFor({state:'hidden'})
    const late=sheet.waitForResponse(r=>r.url().includes('/lines/RD'))
    releaseEvidence()
    await (await late).finished()
    await button(sheet,'月表读者').click()
    await button(sheet,'研发计分依据').click()
    await sheet.getByText('无可见记录').waitFor()
    assert.equal(await sheet.getByText('授权原单标题').count(),0)
    mode='original'
    revision='75'
    await sheet.reload()
    await button(sheet,'月表读者').click()
    await button(sheet,'研发计分依据').click()
    await sheet.getByText('授权原单标题').waitFor()
    const badges=sheet.locator("dialog .published-revision").filter({hasText:/月表版本 76.*上次核算中断.*截至 2026-12-23.*11:23:45/})
    assert.equal(await badges.count(),2)
    assert.deepEqual(await sheet.locator('.published-revision,[role=status]').filter({hasText:/旧版成绩|待刷新/}).allTextContents(),[])
    revision='76'
    await visible(sheet)
    await sheet.getByText(/月表版本 76.*已核对最新数据/).first().waitFor()
  const success={state:'CURRENT',attemptSeq:'20',checkedAt:'2026-12-23T04:00:00Z',lastSuccessAt:'2026-12-23T04:00:00Z'}
  const failed={...success,state:'FAILED',reasonCode:'INTERRUPTED',attemptSeq:'21',checkedAt:'2026-12-23T04:00:08Z'}
  const recovered={state:'CURRENT',attemptSeq:'23',checkedAt:'2026-12-23T04:01:00Z',lastSuccessAt:'2026-12-23T04:01:00Z'}
  const recheck=async page=>{
    await Promise.all([page.waitForResponse(r=>r.url().includes('/refresh-status')),visible(page)])
    await page.evaluate(()=>new Promise(resolve=>requestAnimationFrame(()=>requestAnimationFrame(resolve))))
  }
  revision='75'
  pollLive=rowLive=success
  sheetLive=failed
  evidenceLive={...failed,attemptSeq:'22',state:'BLOCKED'}
  await sheet.reload()
  await button(sheet,'月表读者').click()
  await button(sheet,'研发计分依据').click()
  await sheet.getByText('授权原单标题').waitFor()
  const shared=pattern=>sheet.locator('.published-revision,[role=status]').filter({hasText:pattern})
  const blocked=/受保护.*12:00:00/
  assert.equal(await shared(blocked).count(),3)
  for(const [attempt,expected] of [[failed,blocked],[recovered,/已核对最新数据.*12:01:00/]]){
    await sheet.keyboard.press('Escape')
    await sheet.getByText('授权原单标题').waitFor({state:'detached'})
    evidenceLive=attempt
    await button(sheet,'研发计分依据').click()
    await sheet.getByText('授权原单标题').waitFor()
    assert.equal(await shared(expected).count(),3)
  }
  console.log('PASS poll at 75, revision 76 attempts 20/21/22, late 21 and recovery 23 across three views')
  revision='76'
  evidenceLive=undefined
  pollLive=success
  rowLive=failed
  sheetLive=success
  await sheet.reload()
  await sheet.getByText(/上次核算中断.*12:00:00/).waitFor()
  await button(sheet,'月表读者').click()
  await sheet.locator('.published-revision').filter({hasText:/月表版本 76.*上次核算中断.*12:00:00/}).waitFor()
  pollLive={...failed,attemptSeq:'22',state:'RUNNING'}
  await recheck(sheet)
  await sheet.locator('.published-revision').filter({hasText:/月表版本 76.*正在核算/}).waitFor()
  evidenceLive={...failed,attemptSeq:'22',state:'BLOCKED'}
  await button(sheet,'研发计分依据').click()
  await sheet.getByText('授权原单标题').waitFor()
  await recheck(sheet)
  const protectedState=sheet.locator('.published-revision,[role=status]').filter({hasText:/受保护.*12:00:00/})
  assert.equal(await protectedState.count(),3)
  pollLive=recovered
  await recheck(sheet)
  pollLive=failed
  await recheck(sheet)
  assert.equal(await sheet.locator('.published-revision,[role=status]').filter({hasText:/已核对最新数据.*12:01:00/}).count(),3)
  reader=false
  const secondEntry=await context.newPage()
  secondEntry.setDefaultTimeout(6000)
  pollLive=success
  await secondEntry.goto('/performance-adjustments')
  await secondEntry.getByText(/上次核算中断.*12:00:00/).first().waitFor()
  pollLive=recovered
  await recheck(secondEntry)
  await secondEntry.getByText(/已核对最新数据.*12:01:00/).first().waitFor()
  await secondEntry.close()
  reader=true
  pollLive=rowLive=sheetLive=evidenceLive=undefined
  console.log('PASS same revision 76, delayed success/failure, running, protected and recovered across both entries')
    await sheet.reload()
    await button(sheet,'月表读者').click()
    await button(sheet,'培训计分依据').click()
    await button(sheet,'编辑事件').click()
    await button(sheet,'添加事件').click()
    const stale=sheet.locator('dialog .published-revision')
    periodOnly=true
    await visible(sheet)
    await stale.filter({hasText:/正在显示第 76 版.*待刷新/}).first().waitFor()
    assert.equal(await stale.filter({hasText:/正在显示第 76 版.*待刷新/}).count(),2)
    assert.ok(await button(sheet,'保存并重算').isDisabled())
    serverMonth='2027-01'
    await visible(sheet)
    await stale.filter({hasText:/已跨月.*待刷新/}).first().waitFor()
    assert.equal(await stale.filter({hasText:/已跨月.*待刷新/}).count(),2)
    serverMonth=month
    periodOnly=false
    ahead=false
    revision='75'
    await sheet.close()
    console.log('PASS status ahead of confirmed list and list ahead of status')
    console.log('PASS review-only evidence removed after project revocation at unchanged revision')
    mode='original'
    archive=true
    const legacy=await context.newPage()
    legacy.on('pageerror',e=>errors.push(e.message))
    legacy.setDefaultTimeout(6000)
    await legacy.goto('/performance-adjustments')
    await legacy.locator('input[type=month]').fill('2026-11')
    await legacy.locator('input[type=month]').dispatchEvent('change')
    await legacy.getByText('档案-42').waitFor()
    assert.equal(await legacy.getByText('编辑',{exact:true}).count(),0)
    await legacy.getByRole('link',{name:'详情'}).first().click()
    await legacy.getByText('历史只读，暂不开放修改').waitFor()
    await button(legacy,'旧项目名称').waitFor()
    await button(legacy,'档案-42').click()
    await dialog(legacy).first().waitFor()
    mode='masked'
    // Stay on the same page for one real polling interval, without a foreground event.
    await legacy.getByText('关联业务不可查看').waitFor({timeout:15000})
    assert.equal(await dialog(legacy).count(),0)
    assert.equal(await button(legacy,'旧项目名称').count(),0)
    assert.equal(await legacy.getByText('编辑',{exact:true}).count(),0)
    mode='original'
    delayDetail=true
    await visible(legacy)
    await Promise.race([heldDetail, new Promise((_,reject)=>setTimeout(()=>reject(new Error('detail not requested')),6000))])
    mode='narrow'
    await visible(legacy)
    await legacy.getByText(/范围已变化/).first().waitFor()
    releaseDetail()
    await legacy.evaluate(()=>new Promise(resolve=>requestAnimationFrame(()=>requestAnimationFrame(resolve))))
    assert.doesNotMatch(await legacy.locator('body').innerText(),/旧项目名称|档案-42|历史调整说明/)
    mode='original'
    await legacy.goto('/performance-adjustments/42')
    await legacy.getByText('历史调整说明').waitFor()
    await visible(legacy,false)
    mode='lost'
    await visible(legacy)
    await legacy.waitForURL('**/forbidden')
    assert.doesNotMatch(await legacy.locator('body').innerText(),/旧项目名称|档案-42|历史调整说明/)
    console.log('PASS archive link and direct detail, masked business, drawer close, late detail and foreground revocation')
    mode='original'
    await legacy.goto('/performance-adjustments')
    await legacy.locator('input[type=month]').fill('2026-11')
    await legacy.locator('input[type=month]').dispatchEvent('change')
    await legacy.getByText('档案-42').waitFor()
    const selector=legacy.locator('#adjustment-user-filter')
    await legacy.locator('.el-select__wrapper').filter({has:selector}).click()
    await legacy.getByRole('option',{name:/档案候选-42/}).click()
    await legacy.locator('.el-select__wrapper').filter({has:selector}).click()
    await selector.fill('hold')
    await Promise.race([peoplePending,legacy.waitForTimeout(4000).then(()=>{if(!releasePeople)throw Error('no scoped search')})])
    await selector.press('Escape')
    const search=legacy.getByPlaceholder('业务名称、编号或调整说明')
    await search.fill('slow')
    await search.press('Enter')
    await Promise.race([started, new Promise((_,reject)=>{
      const timeout=setTimeout(()=>reject(new Error('legacy request did not start')),6000)
      started.then(()=>clearTimeout(timeout))
    })])
    mode='narrow'
    await visible(legacy)
    await legacy.getByText('档案-43').waitFor()
    releaseList()
    releasePeople()
    assert.equal(genericLookups,0)
    await legacy.locator('.el-select__wrapper').filter({has:selector}).click()
    await legacy.getByRole('option',{name:/档案候选-43/}).waitFor()
    assert.doesNotMatch(await legacy.locator('body').innerText(),/档案候选-42/)
    await selector.press('Escape')
    await legacy.evaluate(()=>new Promise(resolve=>requestAnimationFrame(()=>requestAnimationFrame(resolve))))
    assert.equal(await search.inputValue(),'')
    assert.equal(await legacy.getByText('档案-42').count(),0)
    mode='lost'
    await visible(legacy)
    await legacy.waitForURL('**/forbidden')
    await legacy.close()
    console.log('PASS legacy same-month scope reduction, delayed response discarded, full revocation')
    mode='original'
  const history=await context.newPage()
  history.setDefaultTimeout(6000)
  history.on('pageerror',e=>errors.push(e.message))
  await history.goto('/performance?month=2026-11')
  const adjustment=name=>history.getByRole('button',{name:new RegExp(name+' 绩效调整')})
  await adjustment('研发档案').click()
  await history.getByText('历史调整说明').waitFor()
  await history.getByText('旧项目名称').waitFor()
  await button(history,'预览').click()
  await history.locator('.attachment-preview').waitFor()
  mode='masked'
  await history.getByText('关联业务不可查看').waitFor({timeout:15000})
  assert.equal(await history.locator('.attachment-preview').count(),0)
  assert.doesNotMatch(await history.locator('body').innerText(),/旧项目名称|历史凭证/)
  mode='original'
  await history.goto('/performance?month=2026-11')
  await adjustment('工单档案').click()
  await history.getByText('受限员工汇总',{exact:false}).waitFor()
  assert.equal(await history.locator('[data-adjustment-id]').count(),2)
  await visible(history,false)
  mode='denied'
  await visible(history)
  await history.getByText(/受限员工汇总/).waitFor({state:'detached'})
  await adjustment('工单档案').waitFor({state:'detached'})
  assert.equal(await history.locator('[data-adjustment-id]').count(),0)
  mode='original'
  await history.reload()
  delayDetail=true
  await Promise.all([history.waitForRequest(r=>r.url().endsWith('/performance-adjustments/42')),adjustment('研发档案').click()])
  mode='denied'
  await visible(history)
  await adjustment('研发档案').waitFor({state:'detached'})
  releaseDetail()
  await history.evaluate(()=>new Promise(resolve=>requestAnimationFrame(()=>requestAnimationFrame(resolve))))
  assert.doesNotMatch(await history.locator('body').innerText(),/受限员工汇总|历史调整说明|旧项目名称/)
  for(const name of ['工单档案','研发档案']){
    mode='original'
    await history.reload()
    await history.getByRole('button',{name:new RegExp(name+' 考核得分')}).click()
    const panel=dialog(history).first()
    await panel.getByText('得分关联业务').waitFor()
    mode='masked'
    if(name==='研发档案')await visible(history)
    await panel.getByText('得分关联业务').waitFor({state:'detached',timeout:15000})
    await panel.getByText('得分调整说明').waitFor()
    await visible(history,false)
    mode='lost'
    await visible(history)
    await panel.getByText(/无该人员绩效调整明细查看权限/).waitFor()
    assert.match(await panel.innerText(),/91.0/)
    assert.doesNotMatch(await panel.innerText(),/得分调整说明|得分调整人|得分关联业务/)
    assert.equal(await panel.getByRole('link').count(),0)
    mode='original'
    await visible(history)
    await panel.getByText('得分调整说明').waitFor()
    mode='offline'
    await visible(history)
    await panel.getByText('得分调整说明').waitFor({state:'detached'})
    assert.doesNotMatch(await panel.innerText(),/得分调整人|得分关联业务/)
    mode='original'
    await history.reload()
    holdScore=true
    releaseScore=undefined
    const held=history.waitForRequest(r=>r.url().includes('score-detail'))
    await history.getByRole('button',{name:new RegExp(name+' 最终得分')}).click()
    await held
    mode='denied'
    await visible(history)
    await history.getByRole('button',{name:new RegExp(name+' 最终得分')}).waitFor({state:'detached'})
    releaseScore()
    await history.evaluate(()=>new Promise(resolve=>requestAnimationFrame(()=>requestAnimationFrame(resolve))))
    assert.doesNotMatch(await history.locator('body').innerText(),/档案得分人|得分调整说明|得分调整人|得分关联业务/)
  }
  console.log('PASS archive score and final score for issues and tasks, narrowing, revocation, failed refresh and late replies')
  await history.close()
  console.log('PASS historical assessment single task + multiple issues, continuous and foreground checks')
  archive=false
    mode='original'
    reader=false
    const first=await open(),second=await open(),background=await open()
    await visible(background,false)
    revision='76'
    await visible(first)
    await dialog(first).getByText(/月表已更新/).first().waitFor()
    assert.ok(await button(dialog(first),'保存调整').isDisabled())
    assert.equal(await dialog(first).getByLabel('调整说明',{exact:true}).inputValue(),'draft-42')
    await first.getByText(/正在显示第 75 版.*待刷新/).waitFor()
    assert.equal(await first.getByText(/已核对最新数据/).count(),0)
    serverMonth='2027-01'
    await visible(first)
    await first.getByText(/已跨月.*待刷新/).waitFor()
    serverMonth=month
    console.log('PASS new revision preserves draft and blocks save, stale and rollover banners')
    mode='narrow'
    revision='77'
    await visible(first)
    for(const page of [first,second]){
      await dialog(page).waitFor({state:'hidden'})
      await page.getByText('人员-43').first().waitFor()
      assert.ok(!(await page.locator('body').innerText()).includes('人员-42'))
      assert.equal(await page.locator('textarea').count(),0)
    }
    assert.ok(await dialog(background).isVisible())
    await visible(background)
    await dialog(background).waitFor({state:'hidden'})
    await background.getByText('人员-43').first().waitFor()
    assert.ok(!(await background.locator('body').innerText()).includes('人员-42'))
    console.log('PASS simultaneous revision 77, restricted scope, second tab notified, background tab verified on return')
    mode='offline'
    await visible(first)
    await first.getByText('人员-43').first().waitFor({state:'hidden'})
    mode='narrow'
    await visible(first)
    await first.getByText('人员-43').first().waitFor()
    console.log('PASS failed access check hides data, next successful check reauthorizes')
    mode='lost'
    await visible(first)
    await first.waitForURL('**/forbidden')
    assert.equal(await first.locator('.monthly-table').count(),0)
    assert.equal(await first.locator('.nav-link[href="/performance-adjustments"]').count(),0)
    assert.equal(writes,0)
    assert.ok(sessionReads>=8)
    assert.deepEqual(errors,[])
    console.log('PASS total loss at revision 77, no menu, no list or dialog, no writes')
  }finally{await browser.close()}
}
run().catch(error=>{console.error(error);process.exitCode=1})
