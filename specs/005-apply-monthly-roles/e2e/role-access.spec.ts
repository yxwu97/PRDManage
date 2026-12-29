// T057. Only after role-access.sql on an isolated copy with a published December and refresh worker paused.
const { chromium } = require('playwright')
const { randomUUID } = require('node:crypto')
const assert = require('node:assert/strict')
const origin = 'http://127.0.0.1:25137'
const period = '/performance/reviews/2026-12'
const list = period + '/adjustments'
const members = '/performance/review-roles/members'
const userId = '991001'
const indicator = 'SUPPORT'
const key = 'LIVE-001'
const row = p => p.locator('tr[data-adjustment-row]').filter({ hasText: 'e2eself' }).filter({ hasText: key })
const button = (p, name) => p.getByRole('button', { name, exact: true })
const query = data => '?' + new URLSearchParams(data)
const draft = 'T057 尚未提交'
const field = p => p.getByPlaceholder('填写本次调整原因')

async function client(userNo, expectedId) {
  const response = await fetch(origin + '/api/auth/login', {
    method: 'POST', redirect: 'error', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ userNo, password: process.env.PRD_DEMO_CRED }),
  })
  assert.equal(response.status, 200)
  const { user, accessToken } = (await response.json()).data
  assert.equal(user.id, expectedId)
  if (['adjust1','adjust2'].includes(userNo)) {
    assert.equal(user.monthlyAdjustmentEntry, true)
    assert.ok(!user.permissions.PERFORMANCE_ADJUSTMENT?.includes('VIEW'))
  }
  return async (url, body, expected = [200]) => {
    const result = await fetch(origin + '/api' + url, {
      method: body ? 'POST' : 'GET', redirect: 'error', body: JSON.stringify(body),
      headers: { Authorization: 'Bearer ' + accessToken, 'Content-Type': 'application/json' },
    })
    assert.ok(expected.includes(result.status), userNo + ' ' + url + ' returned ' + result.status)
    const data = (await result.json()).data
    if (result.status !== 200) assert.doesNotMatch(JSON.stringify(data ?? {}), /LIVE-001|验收甲/)
    return data
  }
}

async function assign(admin, id, roleCode) {
  const page = await admin(members + query({userId:id}))
  const {userId, version, mode, effectiveMonth, cutoverVersion} = page.items.find(item => item.userId === id)
  assert.equal(mode, 'CURRENT')
  assert.equal(effectiveMonth, '2026-12')
  const [updated] = await admin(members, { requestId: 'it005-' + randomUUID(), editContext: { mode, effectiveMonth, cutoverVersion },
    changes: [{userId, version, roleCode}] })
  assert.equal(updated.roleCode, roleCode)
}

async function findRow(p) {
  const input = p.getByPlaceholder('编号、名称、说明、依据编号')
  await input.fill(key)
  const result = p.waitForResponse(r => {
    const url = new URL(r.url())
    return url.pathname === '/api' + list && url.searchParams.get('q') === key
  })
  await input.press('Enter')
  assert.equal((await result).status(),200)
  await row(p).waitFor()
}
async function duplicate(p) {
  const [tab] = await Promise.all([p.waitForEvent('popup'),
    p.evaluate(() => { window.open('/performance-adjustments', '_blank') })])
  await findRow(tab)
  return tab
}
async function visibility(p, hidden) {
  await p.evaluate(value => {
    Object.defineProperty(document, 'hidden', { configurable:true, value })
    document.dispatchEvent(new Event('visibilitychange'))
  },hidden)
}
async function recheck(p) {
  const received = p.waitForResponse(r => new URL(r.url()).pathname === '/api' + period + '/refresh-status')
  await visibility(p,false)
  const response = await received
  assert.equal(response.status(), 200)
  return (await response.json()).data
}
async function clean(p) {
  await p.locator('dialog[open], [role="dialog"]').first().waitFor({state:'hidden'})
  await p.waitForFunction(() => !document.body.innerText.includes('验收甲') &&
    !document.querySelector('dialog[open], [role="dialog"]') &&
    ![...document.querySelectorAll('input,textarea')].some(e => /T057|LIVE-001/.test(e.value)))
}

// The controlled-clock integration test owns this month change. Never run against a wall-clock instance.
async function boundary(p,admin,support,rd,state,command) {
  const input = require('node:readline').createInterface({input:process.stdin})
  const lines = input[Symbol.asyncIterator]()
  async function step(name) {
    console.log(name)
    assert.equal((await lines.next()).value,'OK')
  }
  try {
    const old = list + '/detail' + query({userId,indicator,revision:state.revision,inputId:command.inputId})
    await support(old)
    await visibility(p,true)
    await step('ARM')
    await assign(admin,userId,'RD_MEMBER')
    await step('YEAR')
    const year = await recheck(p)
    assert.equal(year.month,'2026-12')
    assert.equal(year.serverMonth,'2027-01')
    assert.equal(year.roleRefreshPending,true)
    assert.equal(year.revision,state.revision)
    assert.notEqual(year.accessStamp,state.accessStamp)
    for (const actor of [support,rd]) {
      await actor(old,undefined,[403,404])
      const visible = await actor(list + query({indicator,q:key}))
      assert.ok(visible.page.items.every(item => item.userId !== userId))
      await actor(list + '/changes',command,[403,404])
    }
    await admin(list + '/changes',command,[409])
    await clean(p)
    await p.getByText('月末角色变化尚未核对',{exact:false}).first().waitFor()
    assert.equal(await p.locator('input[type=month]').inputValue(),'2026-12')
    console.log('DONE')
  } finally {
    input.close()
    process.stdin.unref?.()
  }
}

async function run() {
  const crossing = process.argv[2] === 'boundary'
  if (!crossing) {
    assert.equal(process.env.PRD_DB_NAME, 'prdmanage_review_e2e7')
    assert.equal(process.env.PRD_DB_PORT, '23437')
    assert.equal(process.env.PRD_REDIS_PORT, '26437')
  }
  assert.ok(process.env.PRD_DEMO_CRED)
  const admin = await client('e2eadmin','991000')
  const support = await client('adjust1','993001')
  const rd = await client('adjust2','993002')
  const state = await support(list + query({ userId, indicator, q:key }))
  assert.ok(state.revision && state.periodVersion && !state.roleRefreshPending)
  assert.equal(state.serverMonth,'2026-12')
  const target = state.page.items.find(item => item.businessNo === key)
  assert.deepEqual(target.actions, ['SET'])
  const command = { userId, indicator, inputId:target.inputId, version:target.version, revision:state.revision,
    periodVersion:state.periodVersion, fixedDeduction:0.5, operation:'SET', description:'T057 已保存', requestId: randomUUID() }
  const browser = await chromium.launch({channel:'msedge', headless:true})
  const errors = []
  try {
    const context = await browser.newContext({baseURL:origin})
    context.setDefaultTimeout(20000)
    context.on('page', p => p.on('pageerror', error => errors.push(error.name)))
    const p = await context.newPage()
    await p.goto('/login')
    await p.locator('[name=username]').fill('adjust1')
    await p.locator('[name=password]').fill(process.env.PRD_DEMO_CRED)
    await button(p,'登录').click()
    await p.locator('.nav-link[href="/performance-adjustments"]').click()
    await findRow(p)
    await button(row(p),'修改扣分').click()
    await field(p).fill(draft)
    if (crossing) return await boundary(p,admin,support,rd,state,command)
    const member = await client('e2eself',userId)
    await member(list + '/changes',{...command, requestId:randomUUID()},[403,404])
    const receipt = await support(list + '/changes',command)
    assert.notEqual(receipt.revision,state.revision)
    const current = await recheck(p)
    assert.equal(current.revision,receipt.revision)
    await p.waitForFunction(() => document.querySelector('textarea')?.matches(':disabled'))
    assert.equal(await field(p).inputValue(),draft)
    assert.equal(await button(p,'保存调整').isDisabled(),true)
    await support(list + '/changes',{...command,requestId:randomUUID()},[409])
    console.log('T057 data-only change preserves disabled draft PASS',state.revision,receipt.revision)

    const history = await duplicate(p)
    await button(row(history),'历史').click()
    await history.locator('.adjustment-history').getByText('T057 已保存',{exact:true}).first().waitFor()
    await visibility(history,true)
    const late = await duplicate(p)
    const ready = Promise.withResolvers()
    const release = Promise.withResolvers()
    const finished = Promise.withResolvers()
    await late.route('**/adjustments/detail?*',async route => {
      const response = await route.fetch()
      ready.resolve(response.status())
      await release.promise
      try { await route.fulfill({response}) } catch { /* Request already aborted on revocation. */ }
      finished.resolve()
    })
    await button(row(late),'详情').click()
    assert.equal(await ready.promise,200)
    const args = {userId,indicator,revision:receipt.revision}
    const detail = list + '/detail' + query({...args,inputId:receipt.locator.inputId})
    const changes = list + '/history' + query({...args,changeId:receipt.changeId})
    await support(detail)
    await support(changes)
    await assign(admin,userId,'RD_MEMBER')
    const after = await recheck(p)
    assert.equal(after.revision,current.revision)
    assert.equal(after.roleRefreshPending,true)
    assert.notEqual(after.accessStamp,current.accessStamp)
    for (const actor of [support,rd]) {
      await actor(detail,undefined,[403,404])
      await actor(changes,undefined,[403,404])
      const visible = await actor(list + query({indicator,q:key}))
      assert.ok(visible.page.items.every(item => item.userId !== userId))
    }
    await support(list + '/changes',command,[403,404])
    const retained = await admin(detail)
    assert.deepEqual(retained.actions,[])
    await admin(list + '/changes',{...command, version:retained.version, requestId:randomUUID(),
      revision:receipt.revision, periodVersion:receipt.periodVersion, inputId:receipt.locator.inputId},[409])
    await recheck(history)
    await recheck(late)
    await Promise.all([p,history,late].map(clean))
    release.resolve()
    await finished.promise
    await Promise.all([p,history,late].map(clean))
    console.log('T057 same revision, history resume, delayed detail, independent admin read, replay PASS',after.revision)

    await assign(admin,'993001',null)
    await support(list,undefined,[403])
    assert.equal((await support('/auth/me')).monthlyAdjustmentEntry,false)
    await visibility(p,false)
    await p.locator('.nav-link[href="/performance-adjustments"]').waitFor({state:'detached'})
    await p.goto('/performance-adjustments')
    await p.waitForURL(url => !url.pathname.startsWith('/performance-adjustments'))
    await clean(p)
    assert.deepEqual(errors,[])
    console.log('T057 revoked entry, session and old URL PASS')
  } finally { await browser.close() }
}
run().catch(error => { console.error(error); process.exitCode=1 })
