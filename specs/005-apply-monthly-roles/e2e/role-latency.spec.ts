// Driven via the stdin/stdout pipe of ReviewRoleClockIntegrationTest. No production clock endpoint.
const { chromium } = require('playwright')
const { randomUUID } = require('node:crypto')
const assert = require('node:assert/strict')
const [scenario, mode] = process.argv.slice(2)
const reply = require('node:readline').createInterface({ input:process.stdin })
const roles = '/api/performance/review-roles/members'
const reviews = '/api/performance/reviews'
const first = ['activation','new-month'].includes(scenario)
const target = scenario==='first' ? '994161' : '991001'
const demotion = scenario==='leader' && mode==='closed'
const expected = { activation:'SUPPORT_MEMBER', 'new-month':'SUPPORT_MEMBER', first:'SUPPORT_MEMBER',
  transfer:'RD_MEMBER', leader:demotion?'SUPPORT_MEMBER':'SUPPORT_LEAD', remove:null,
  batch:'RD_MEMBER', overlap:'RD_MEMBER' }
const rolesZh = { SUPPORT_MEMBER:'支持组员', SUPPORT_LEAD:'支持组长', RD_MEMBER:'研发组员' }
// Dec 1 clock fixture: 甲 has 170 late orders, 85 points deducted after the +5 volume bonus.
// Support bottoms out at zero. 乙's RD task is not late yet and 样本161 owns no work.
function checkVisible(cells, role, ownsOrders) {
  assert.equal(cells[1],role ? rolesZh[role] : '未分配')
  if (!role) {
    assert.match(cells[3],/待核/)
    assert.match(cells[3],/未分配绩效角色/)
    assert.deepEqual(cells.slice(4),[...Array(7).fill('—'),'待核'])
    return
  }
  assert.equal(cells[3],'已核算')
  const lead=role==='SUPPORT_LEAD'
  const rd=role==='RD_MEMBER'?50:20
  const support=ownsOrders?0:70-rd
  assert.deepEqual(cells.slice(4),[support,rd,lead?10:15,5,lead?5:'—',10,0,support+rd+30].map(String))
}

async function signal(event) {
  const wait = new Promise((resolve,reject)=>{
    const timer = setTimeout(()=>reject(new Error('Timeout '+event)),65000)
    reply.once('line',x=>{ clearTimeout(timer); resolve(x) })
  })
  console.log(event)
  assert.equal(await wait,'OK')
}
async function run() {
  assert.ok(Object.hasOwn(expected,scenario) && ['open','closed'].includes(mode) && process.env.PRD_DEMO_CRED)
  const browser = await chromium.launch({channel:'msedge',headless:true})
  try {
    const ctx = await browser.newContext({baseURL:'http://127.0.0.1:25137'})
    const p = await ctx.newPage()
    const errors=[]
    p.setDefaultTimeout(60000)
    p.on('pageerror',e=>errors.push(e.name))
    p.on('request',r=>{if(/\/(calculate|freeze)$/.test(new URL(r.url()).pathname)) errors.push('unexpected action')})
    await p.goto('/login')
    await p.locator('[name=username]').fill('e2eadmin')
    await p.locator('[name=password]').fill(process.env.PRD_DEMO_CRED)
    const [login] = await Promise.all([p.waitForResponse(r=>r.url().endsWith('/api/auth/login')),
      p.getByRole('button',{name:'登录',exact:true}).click()])
    assert.equal(login.status(),200)
    const token = (await login.json()).data.accessToken
    const nav = p.locator('.nav-link[href="/performance/reviews"]')
    await nav.waitFor()
    async function api(url,data) {
      const result = await ctx.request.fetch(url,{method:data?'POST':'GET',data,
        headers:{Authorization:'Bearer '+token},maxRedirects:0})
      assert.equal(result.status(),200,url+' '+result.status())
      return (await result.json()).data
    }
    async function assign(pairs) {
      const changes=[]
      let editContext
      for(const [userId,roleCode] of pairs) {
        const {items:[row]} = await api(roles+'?userId='+userId)
        const {version,mode,effectiveMonth,cutoverVersion} = row
        assert.equal(mode,'CURRENT')
        assert.equal(effectiveMonth,'2026-12')
        assert.notEqual(row.roleCode,roleCode)
        if (scenario==='leader') assert.equal(row.roleCode,demotion?'SUPPORT_LEAD':'SUPPORT_MEMBER')
        editContext={mode,effectiveMonth,cutoverVersion}
        changes.push({userId,roleCode,version})
      }
      const receipt=await api(roles,{requestId:'it005-'+randomUUID(),editContext,changes})
      assert.equal(receipt.length,changes.length)
    }
    const person = target==='994161'?'核算样本161':'验收甲'
    const row=p.locator('.table-surface tbody tr').filter({hasText:person}).first()
    async function open() {
      await nav.click()
      const month=p.locator('input[type=month]').first()
      await p.waitForFunction(()=>document.querySelector('input[type=month]')?.value)
      if(await month.inputValue()!=='2026-12')await month.fill('2026-12')
      if(target==='994161') {
        const q=p.getByPlaceholder('输入姓名或编号')
        await q.fill('live161')
        await q.press('Enter')
      }
    }
    if(mode==='open') {
      await open()
      if(!first) await row.waitFor()
    }
    if(first) await signal('BEGIN')
    else if(scenario==='overlap'){
      await signal('ARM')
      await assign([[target,'SUPPORT_LEAD']])
      await signal('PAUSED')
      await assign([[target,'RD_MEMBER']])
      await signal('RESUME')
    } else if(scenario==='batch') await assign([[target,'RD_MEMBER'],['991002','SUPPORT_MEMBER']])
    else await assign([[target,expected[scenario]]])
    await signal('PUBLISHED')
    if(mode==='closed')await open()
    await p.locator('.published-revision').filter({hasText:new RegExp('月表版本\\s*'+(first?1:2)+'(?!\\d)')}).waitFor()
    // A change of authorized roster clears user search terms. Locate the same employee
    // again only after the new revision is already visible. Keep the original t0.
    if (scenario==='first' && !await row.isVisible()) {
      const q=p.getByPlaceholder('输入姓名或编号')
      await q.fill('live161')
      await q.press('Enter')
    }
    await p.locator('.table-surface p[role=status]').filter({hasText:/^已核对最新数据 · 截至 2026-12-01/}).waitFor()
    assert.equal(await p.locator('input[type=month]').first().inputValue(),'2026-12')
    await row.waitFor()
    checkVisible(await row.locator('td').allInnerTexts(),expected[scenario],target==='991001')
    if(scenario==='batch') {
      const other=p.locator('.table-surface tbody tr').filter({hasText:'验收乙'})
      await other.waitFor()
      checkVisible(await other.locator('td').allInnerTexts(),'SUPPORT_MEMBER',false)
    }
    await signal('VISIBLE')
    const current=await api(reviews+'?month=2026-12&pageSize=20')
    assert.equal(current.page.total,169)
    assert.equal(current.serverMonth,'2026-12')
    assert.equal(current.cutoffDate,'2026-12-01')
    assert.equal(current.revision,first?'1':'2')
    assert.equal(current.live?.state,'CURRENT')
    assert.equal(current.roleRefreshPending,false)
    assert.ok(!current.permissions.includes('CALCULATE'))
    if(scenario==='batch') {
      const other=current.page.items.find(u=>u.userId==='991002')
      assert.deepEqual([other.roleCode,other.state,other.total],['SUPPORT_MEMBER','READY',100])
    }
    assert.deepEqual(errors,[])
  } finally {reply.close();await browser.close()}
  console.log('DONE')
}
run().catch(e=>{console.error(e);process.exitCode=1;reply.close()})
