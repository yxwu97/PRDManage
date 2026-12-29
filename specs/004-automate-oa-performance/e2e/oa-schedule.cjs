// Regular smoke test on e2e7. Controlled mode uses the disposable OA integration database.
const assert = require('node:assert/strict')
const path = require('node:path')
const { pathToFileURL } = require('node:url')
const { chromium } = require('playwright')
const { boundaries, startFixture } = require('./oa-fixture.cjs')
const { createInterface } = require('node:readline')
const testClock = process.env.PRD_OA_CLOCK_IT === 'true'
const base = 'http://127.0.0.1:' + (testClock ? 25157 : 25137)
const endpoint = 'http://127.0.0.1:' + (testClock ? 28997 : 28999) + '/TuShu/getWorkflowInfo'
async function run(browser, requests) {
  const context = await browser.newContext({ baseURL: base, viewport: { width: 1440, height: 1000 } })
  let puts = 0
  await context.route('**/*',route=>{
    const request = route.request()
    if (request.method() === 'PUT') puts++
    return new URL(request.url()).origin === base && request.method() !== 'PUT' ? route.continue() : route.abort()
  })
  const page = await context.newPage()
  page.setDefaultTimeout(15000)
  const errors = []
  page.on('pageerror',err=>errors.push(err.name))
  const button = (root,name) => root.getByRole('button',{name,exact:true})
  const api = (path,method) => page.waitForResponse(res=>new URL(res.url()).pathname === '/api/oa-sync'+path &&
    res.request().method() === method)
  async function save(panel,label,path) {
    const [response] = await Promise.all([api(path,'POST'),button(panel,label).click()])
    assert.equal(response.status(),200)
    return (await response.json()).data
  }
  async function login() {
    await page.locator('[name=username]').fill(testClock ? process.env.PRD_TEST_USER : 'e2eadmin')
    await page.locator('[name=password]').fill(process.env.PRD_DEMO_CRED)
    await button(page,'登录').click()
    const [response] = await Promise.all([api('/schedule','GET'),page.locator('.nav-link[href="/system/oa-sync"]').click()])
    return response
  }
  async function logout() {
    const [response] = await Promise.all([page.waitForResponse(r=>r.url().endsWith('/api/auth/logout')),button(page,'退出').click()])
    assert.ok(response.ok())
    await page.waitForURL(u=>u.pathname==='/login')
    await page.locator('[name=username]').waitFor()
  }
  await page.goto('/login')
  const initial = await login()
  const plan = (await initial.json()).data
  assert.equal(plan.enabled,false,'要求全局计划初始关闭')
  const panel = page.getByRole('region',{name:'每日定时同步'})
  assert.deepEqual(plan.lastSuccesses.map(row=>row.workflowType), ['COM04','SER01','BSAL05','BSCM04','SER02'])
  const times = panel.locator('.last-success dd')
  await times.nth(4).waitFor()
  for(const [i, row] of plan.lastSuccesses.entries()){
    const rendered = await times.nth(i).innerText()
    if (row.lastSuccessAt) assert.match(rendered,/\d{2}:\d{2}/)
    else assert.equal(rendered,'暂无成功记录')
  }
  const enabled = panel.getByLabel('启用每日同步')
  const time = panel.getByLabel('执行时间')
  const draft = page.locator('.oa-settings input[type=date]').first()
  const customDate = '2026-01-03'
  if (testClock) {
    for (const [type,date] of Object.entries(boundaries)) {
      const issue = type === 'BSCM04'
      if (!issue) await page.locator('.oa-settings > .filter-field select').selectOption(type)
      const form = page.getByRole('region',{name:new RegExp(type)})
      await form.getByRole('checkbox').check()
      await form.locator('input[type=url]').fill(endpoint)
      await form.locator('input[type=date]').fill(date)
      assert.equal((await save(form,'保存配置',issue?'/settings':'/presales/settings')).startDate,date)
    }
  }
  await draft.fill(customDate)
  await enabled.check()
  await time.fill('07:30')
  const saved = await save(panel,'保存计划','/schedule')
  assert.equal(saved.dailyTime,'07:30')
  assert.equal(saved.timeZone,'Asia/Shanghai')
  assert.match(saved.nextDueAt,/Z$/)
  assert.equal(await draft.inputValue(),customDate)
  await page.reload()
  await enabled.waitFor()
  assert.ok(await enabled.isChecked())
  assert.equal(await time.inputValue(),'07:30')
  const input = testClock ? createInterface({input:process.stdin}) : null
  try {
    if (testClock) {
      for (const command of ['FIRST_DAY','SECOND_DAY']) {
        await logout()
        const before = requests.length
        const ack = new Promise(resolve=>input.once('line',resolve))
        if (command === 'SECOND_DAY') process.env.FIXTURE_COM04 = 'changed'
        console.log(command)
        const [status, taskId, day] = (await ack).split(' ')
        assert.equal(status,'DONE')
        assert.equal(requests.length-before,5)
        const res = await login()
        const round = (await res.json()).data.latestRound
        assert.equal(round.businessDate,day)
        assert.equal(round.state,'SUCCEEDED')
        const [details] = await Promise.all([api('/schedule/rounds/'+round.roundId,'GET'),button(panel,'执行记录').click()])
        const data = (await details.json()).data
        assert.equal(data.items.length,5)
        for (const item of data.items) {
          assert.equal(item.startDate,boundaries[item.workflowType])
          assert.equal(item.dateKind,item.workflowType==='BSAL05'?'APPLY':'ARCHIVE')
          assert.equal(item.state,'SUCCEEDED')
          assert.equal(item.createdCount,command==='FIRST_DAY'?1:0)
          assert.match(item.lastSuccessAt,/Z$/)
        }
        if (command === 'FIRST_DAY') {
          const headers = {authorization:await res.request().headerValue('authorization')}
          assert.match(taskId,/^\d+$/)
          const path = '/api/presales-supports/' + taskId + '?workflowType=COM04'
          const task = (await (await page.request.get(path,{headers})).json()).data
          const update = await page.request.post(path,{headers,data:{version:task.version,title:'人工修订'}})
          assert.equal(update.status(),200)
          assert.equal((await update.json()).data.title,'人工修订')
          const manual = await page.request.post('/api/oa-sync/runs',{headers,data:{startDate:boundaries.BSCM04}})
          assert.equal(manual.status(),202)
          const batchId = (await manual.json()).data.runId
          let run
          for (let i=0; i<100; i++) {
            run = (await (await page.request.get('/api/oa-sync/runs/'+batchId,{headers})).json()).data
            if (run.stage==='DONE') break
            await new Promise(resolve=>setTimeout(resolve,100))
          }
          assert.equal(run.trigger,'MANUAL')
          assert.equal(run.status,'SUCCEEDED')
          assert.equal(run.createdCount,0)
        }
      }
    } else {
      await button(panel,'执行记录').click()
      await panel.locator('table').first().waitFor()
    }
    await enabled.uncheck()
    if (plan.dailyTime !== '07:30') await time.fill(plan.dailyTime || '')
    const disabled = await save(panel,'保存计划','/schedule')
    assert.equal(disabled.nextDueAt,null)
    if (testClock) {
      await logout()
      const ack = new Promise(resolve=>input.once('line',resolve))
      console.log('DISABLED_DAY')
      assert.equal(await ack,'NO_ROUND')
      assert.equal(requests.length,11) // Two five-type rounds plus one manual BSCM04.
      const finalPlan = (await (await login()).json()).data
      assert.equal(finalPlan.enabled,false)
      assert.equal(finalPlan.latestRound.roundId,disabled.latestRound.roundId)
      console.log('PASS two logged-out days, five types each day, no requests after disabling')
    }
  } finally {
    input?.close()
    if (input) process.stdin.pause()
  }
  assert.equal(puts,0)
  assert.deepEqual(errors,[])
}
async function main() {
  assert.equal(process.env.PRD_DB_NAME,testClock ? 'prdmanage_oa_it' : 'prdmanage_review_e2e7')
  assert.equal(process.env.PRD_DB_PORT,testClock ? '23857' : '23437')
  assert.equal(process.env.PRD_REDIS_PORT,testClock ? '26857' : '26437')
  assert.ok(process.env.PRD_DEMO_CRED)
  let browser, fixture, vite
  const requests = []
  try {
    if (testClock) {
      assert.equal(process.env.PRD_API_URL,'http://127.0.0.1:28057')
      const root = path.resolve(__dirname,'../../../prdmanage-frontend')
      process.chdir(root)
      const {createServer} = await import(pathToFileURL(path.join(root,'node_modules/vite/dist/node/index.js')))
      fixture = startFixture(28997,process.env.PRD_TEST_USER)
      fixture.on('request',()=>requests.push(Date.now()))
      vite = await createServer({root,logLevel:'error',cacheDir:process.env.PRD_OA_CACHE_DIR || '../.local/plan004/oa-only/vite',
        server:{host:'127.0.0.1',port:25157,strictPort:true}})
      await vite.listen()
    }
    browser=await chromium.launch({channel:'msedge',headless:true,args:['--disable-background-networking','--no-first-run']})
    await run(browser, requests)
    console.log('PASSED')
  } finally {
    await browser?.close()
    await vite?.close()
    fixture?.close()
  }
}
main().catch(error=>{console.error(error.message);process.exitCode=1})
