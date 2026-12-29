// Disposable review_e2e7 fixture only. Run before signing or freezing November.
const { chromium } = require('playwright')
const assert = require('node:assert/strict')
const origin = 'http://127.0.0.1:25137'
const credential = process.env.PRD_DEMO_CRED
assert(credential && process.env.PRD_DB_NAME === 'prdmanage_review_e2e7' &&
  process.env.PRD_DB_PORT === '23437' && process.env.PRD_REDIS_PORT === '26437')
async function run() {
  const browser = await chromium.launch({channel:'msedge',headless:true})
  try {
    const p = await browser.newPage({baseURL:origin})
    p.setDefaultTimeout(20000)
    let puts=0, writes=0, probe='drop'
    const rejected=[]
    await p.route('**/*', async route=>{
      const request=route.request()
      const u=new URL(request.url())
      if (request.method()==='PUT') { puts++; return route.abort() }
      if (u.origin!==origin) return route.abort()
      if (u.pathname==='/api/auth/password' && request.method()==='POST') {
        writes++
        if(probe==='drop') return route.abort('timedout')
        if(probe==='timeout') return route.fulfill({status:504,body:''})
        if(['408','502','503','504'].includes(probe)) return route.fulfill({status:Number(probe),json:{code:Number(probe),message:'网关超时'}})
        if(probe==='gateway') return route.fulfill({status:504,contentType:'text/html',body:'<h1>Gateway timeout</h1>'})
        if(probe==='invalid') return route.fulfill({status:200,json:{message:'ok'}})
        if(probe==='denied') return route.fulfill({status:403,json:{code:403,message:'无权修改测试记录'}})
      }
      if(request.method()==='POST' &&
          ['/api/auth/password','/api/oa-sync/settings','/api/performance/reviews/2026-11/users/991001/events'].includes(u.pathname)){
        // Negative transport probe outside the page. Keep credentials and full bodies out of logs.
        const result=await p.request.fetch(request,{method:'PUT',maxRedirects:0,maxRetries:0})
        rejected.push(result.status())
        if(result.status()!==405) return route.abort()
      }
      return route.continue()
    })
    const click = name=>{
      console.log('click',name)
      return p.getByRole('button',{name,exact:true}).first().click()
    }
    p.on('response',r=>{if(r.url().includes('/api/')) console.log(new URL(r.url()).pathname,r.status())})
    async function post(path,action) {
      const [r]=await Promise.all([p.waitForResponse(r=>r.request().method()==='POST' && new URL(r.url()).pathname.endsWith(path)),action()])
      assert.equal(r.status(),200,path)
      return (await r.json()).data
    }
    await p.goto('/login')
    await p.locator('[name=username]').fill('e2eadmin')
    await p.locator('[name=password]').fill(credential)
    let login = await post('/auth/login',()=>click('登录'))
    await p.waitForURL(u=>u.pathname!=='/login')
    await p.goto('/password')
    const fields=p.locator('.password-form input')
    for(const [i,value] of [credential,'Demo!'+Date.now()].entries()) {
      // Force a lost response without ever sending this change to the database.
      await fields.nth(i).fill(value)
      if(i===1) await fields.nth(2).fill(value)
    }
    await click('保存')
    const feedback=p.locator('.password-form [role=alert]')
    await feedback.filter({hasText:/先核对实际结果/}).waitFor()
    assert.equal(writes,1)
    for (const kind of ['timeout','408','502','503','504','gateway','invalid','denied']) {
      probe=kind
      await p.reload()
      const value='Demo!'+Date.now()
      for(const [i,field] of [credential,value,value].entries()) await fields.nth(i).fill(field)
      const before=writes
      await click('保存')
      await feedback.filter({hasText:kind==='denied'?'无权修改测试记录':/先核对实际结果/}).waitFor()
      assert.equal(writes,before+1,kind)
    }
    probe=null
    await p.reload()
    await fields.first().waitFor()
    await p.goto('/system/oa-sync')
    const form=p.getByRole('region',{name:/BSCM04/})
    await form.locator('input[type=url]').fill('http://127.0.0.1:28999/TuShu/getWorkflowInfo')
    await form.locator('input[type=date]').fill('2026-01-03')
    await post('/settings',()=>form.getByRole('button',{name:'保存配置',exact:true}).click())
    await p.goto('/performance/reviews')
    await p.locator('input[type=month]').fill('2026-11')
    await click('按月核算')
    await post('/calculate',()=>click('确认核算'))
    await click('验收甲')
    await click('研发规范达成计分依据')
    await click('编辑事件')
    await p.getByLabel('已核实为零次').check()
    await post('/events',()=>click('保存并重算'))
    const fresh = require('node:crypto').randomBytes(20).toString('hex')+'Az!'
    for(const [old,next] of [[credential,fresh],[fresh,credential]]) {
      await p.goto('/password')
      for(const [i,value] of [old,next,next].entries()) await fields.nth(i).fill(value)
      await post('/auth/password',()=>click('保存'))
      await p.waitForURL(u=>u.pathname==='/login')
      const retired=await p.request.get('/api/performance/reviews?month=2026-11',{
        headers:{Authorization:'Bearer '+login.accessToken},maxRedirects:0})
      assert.equal(retired.status(),401)
      await p.locator('[name=username]').fill('e2eadmin')
      await p.locator('[name=password]').fill(next)
      login = await post('/auth/login',()=>click('登录'))
      await p.waitForURL(u=>u.pathname!=='/login')
    }
    assert.equal(writes,11)
    assert.equal(puts,0)
    assert.deepEqual(rejected,[405,405,405,405])
    console.log('PASS password, session invalidation, no retry, OA settings, review events, PUT=0')
  } finally { await browser.close() }
}
run().catch(e=>{console.error(e.message.split('Call log:')[0].replaceAll(credential,'***'),e.stack.split('\n').filter(s=>s.includes('post-only.cjs')).join(' '));process.exitCode=1})
