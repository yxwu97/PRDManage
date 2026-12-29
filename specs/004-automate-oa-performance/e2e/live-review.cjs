// Run from ReviewLiveClockTest only, once per independent fixture. IPC does not accept SQL or credentials.
const assert = require('node:assert/strict')
const { randomUUID } = require('node:crypto')
const { createInterface } = require('node:readline')
const { chromium } = require('playwright')
const { concurrentChange } = require('./concurrent-review.cjs')
const { readFileSync } = require('node:fs')
const path = require('node:path')
const base = 'http://127.0.0.1:25137'
const first = process.env.PRD_LIVE_FIRST
const monthly = '/api/performance/reviews/'
const dec = monthly + '2026-12'
const lines = createInterface({ input: process.stdin })
const errors = []
const scores = readFileSync(path.join(__dirname, 'expected-scores.csv'), 'utf8').trim().split(/\r?\n/).slice(1)
const keys = ['SUPPORT', 'RD', 'STANDARD', 'TRAINING', 'MANAGEMENT', 'CUSTOMER', 'PROPOSAL']

async function command(line) {
  const ready = new Promise((resolve, reject) => {
    const timer = setTimeout(() => reject(new Error('IPC timeout ' + line)), 50000)
    lines.once('line', reply => { clearTimeout(timer); resolve(reply) })
  })
  console.log(line)
  assert.equal(await ready, 'OK')
}

function api(context, token) {
  return async (url, data, status = 200, method = data ? 'POST' : 'GET') => {
    const result = await context.request.fetch(url, {
      method, headers: { Authorization: 'Bearer ' + token }, data, maxRedirects: 0,
    })
    const payload = await result.json()
    assert.ok([status].flat().includes(result.status()), url + ' ' + result.status() + ' ' + (payload.data?.errorCode || ''))
    return payload.data
  }
}

async function login(context, userNo) {
  const result = await context.request.post('/api/auth/login', {
    data: { userNo, password: process.env.PRD_DEMO_CRED }, maxRedirects: 0,
  })
  assert.equal(result.status(), 200, userNo)
  return api(context, (await result.json()).data.accessToken)
}

async function enter(context) {
  const p = await context.newPage()
  p.on('pageerror', error => errors.push(error.message))
  p.setDefaultTimeout(18000)
  await p.goto('/login')
  await p.locator('[name=username]').fill('e2eadmin')
  await p.locator('[name=password]').fill(process.env.PRD_DEMO_CRED)
  const [response] = await Promise.all([
    p.waitForResponse(r => new URL(r.url()).pathname === '/api/auth/login'),
    p.getByRole('button', { name: '登录', exact: true }).click(),
  ])
  assert.equal(response.status(), 200)
  const get = api(context, (await response.json()).data.accessToken)
  const target = first === 'reviews' ? '/performance/reviews' : '/performance-adjustments'
  const link = p.locator('.nav-link[href="' + target + '"]')
  await link.waitFor({ state: 'visible' })
  assert.equal((await get(dec + '/refresh-status')).revision, null)
  await command('FIRST')
  await link.click()
  await visible(p, 'FIRST', 1)
  const result = await get(monthly.slice(0, -1) + '?month=2026-12')
  assert.equal(result.page.total, 169)
  return { p, get }
}

async function visible(p, scenario, revision) {
  await p.getByText(new RegExp('月表版本\\s*' + revision + '(?!\\d)')).first()
    .waitFor({ state: 'visible', timeout: 60000 })
  await p.locator('.table-surface tbody tr').first().waitFor({ state: 'visible' })
  if (scenario) await command('VISIBLE ' + scenario + ' ' + revision)
}

const sheet = (get, revision, id = '991001', url = dec) => get(url + '/users/' + id + '?revision=' + revision)
async function compare(get, scenario, revision) {
  for (const row of scores.filter(line => line.startsWith(scenario + ','))) {
    const [, , id, role, ...values] = row.split(',')
    const actual = await sheet(get, revision, id)
    assert.equal(actual.state, values[8], scenario + ' ' + id + ' state')
    assert.equal(actual.roleCode ?? '', role)
    for (const [index, key] of keys.entries()) {
      if (values[index]) assert.equal(Number(actual.scores[key]), Number(values[index]), id + ' ' + key)
    }
    if (values[7]) assert.equal(Number(actual.total), Number(values[7]), id + ' total')
    else assert.equal(actual.total, null)
  }
  console.error('SC003', scenario, 'revision', revision, 'delta=0')
}

async function support(get, revision) {
  return get(dec + '/adjustments/detail?userId=991001&indicator=SUPPORT&sourceType=SER01&sourceKey=LIVE-001&revision=' + revision)
}

async function edit(get, revision, userId, indicator, change) {
  const { version, periodVersion } = await sheet(get, revision, userId)
  return get(dec + '/adjustments/changes', {
    version, periodVersion, revision: String(revision), userId, indicator,
    requestId: randomUUID(), description: '隔离复核', ...change,
  })
}

async function exercise(p, get) {
  await compare(get, 'baseline', 1)
  const task = await support(get, 1)
  assert.equal(task.originalDeduction, 1)
  await command('ADJUST')
  await edit(get, 1, '991001', 'SUPPORT', { operation: 'SET', inputId: task.inputId, fixedDeduction: 0.5 })
  await visible(p, 'ADJUST', 2)
  await compare(get, 'A', 2)
  const event = { kind: 'VIOLATION', quantity: 1, provider: '研发中心', evidenceRef: 'LIVE-STD' }
  const receipt = await edit(get, 2, '991002', 'STANDARD', { operation: 'ADD', event })
  await compare(get, 'B', 3)
  await edit(get, 3, '991002', 'STANDARD', { operation: 'REMOVE', eventKey: receipt.locator.eventKey })
  assert.equal(Number((await sheet(get, 4, '991002')).total), 99.5)
  await edit(get, 4, '991001', 'SUPPORT', {
    operation: 'SET', inputId: (await support(get, 4)).inputId, fixedDeduction: 0.75,
  })
  await visible(p, null, 5)
  await command('OA')
  await visible(p, 'OA', 6)
  const after = await support(get, 6)
  assert.deepEqual([after.originalDeduction, after.fixedDeduction, after.effectiveDeduction], [0.5, 0.75, 0.5])
  await compare(get, 'A', 6)
  await command('RD')
  await visible(p, 'RD', 7)
  await compare(get, 'C', 7)
  assert.equal((await sheet(get, 7, '994002')).scores.RD, 20)
  await command('DAY')
  await visible(p, 'DAY', 8)
  assert.equal((await sheet(get, 8)).cutoffDate, '2026-12-31')
  assert.equal((await sheet(get, 8, '994002')).scores.RD, 19.5)
  await compare(get, 'A', 8)
  await compare(get, 'C', 8)
}

async function feedback({ get, self, other }, url, revision, open) {
  for (const key of ['rating', 'feedback', 'selfConfirmation', 'approval']) {
    const endpoint = id => url + '/users/' + id + '/feedback'
    const send = async (request, id, code) => {
      const current = await sheet(get, revision, id, url)
      const next = await request(endpoint(id), {
        revision: String(revision), version: current.version, requestId: randomUUID(), [key]: '隔离确认',
      }, code, 'PATCH')
      const actual = await sheet(get, revision, id, url)
      if (code === 409) assert.equal(next.errorCode, 'REVIEW_MONTH_OPEN')
      if (code === 200) {
        assert.equal(actual[key], '隔离确认')
        assert.equal(actual.version, next.version)
      } else {
        assert.equal(actual.version, current.version)
        assert.equal(actual[key], current[key])
      }
    }
    await send(other, '991002', 403)
    await send(key === 'selfConfirmation' ? self : get, '991001', open ? 409 : 200)
  }
  console.error('SC003', url, 'four authorized', open ? '409 REVIEW_MONTH_OPEN' : '200', 'four denied 403')
}

async function repriceSupport(p, get) {
  await command('OA_BASE')
  await visible(p, null, 10)
  const receipt = await edit(get, 10, '991001', 'SUPPORT', {
    operation: 'SET', inputId: (await support(get, 10)).inputId, fixedDeduction: 0.5,
  })
  for (const [rev, step, original, actual, bonus, score] of [
    [11, null, 1, 0.5, 5, 54.5], [12, 'OA_GROW', 1.5, 0.5, 5, 54.5], [13, 'OA_ZERO', 0, 0, 10, 60],
  ]) {
    if (step) await command(step)
    await visible(p, null, rev)
    const line = await get(dec + '/users/991001/lines/SUPPORT?revision=' + rev)
    const task = line.page.items.find(t => t.sourceType === 'SER01' && t.sourceKey === 'LIVE-001')
    assert.ok(task, 'LIVE-001 in monthly evidence')
    assert.deepEqual([task.originalDeduction, task.fixedDeduction, task.effectiveDeduction], [original, 0.5, actual])
    assert.equal(task.changeId, receipt.changeId)
    assert.equal(task.description, '隔离复核')
    assert.deepEqual([line.bonus, line.score, Number((await sheet(get, rev)).total)], [bonus, score, score + 50])
    const list = await get(dec + '/adjustments?userId=991001&indicator=SUPPORT&revision=' + rev)
    assert.equal(list.revision, String(rev))
    assert.equal(line.revision, list.revision)
    assert.equal(list.page.total, original ? 1 : 0)
    if (original) assert.equal(list.page.items[0].effectiveDeduction, actual)
    console.error('T088', rev, original, task.fixedDeduction, actual, bonus, score, score + 50)
  }
  const history = await get(dec + '/adjustments/history?userId=991001&indicator=SUPPORT&sourceType=SER01&sourceKey=LIVE-001&revision=13')
  const entry = history.items.find(item => item.changeId === receipt.changeId)
  assert.equal(entry.toRevision, '11')
  assert.equal(entry.afterValue.fixedDeduction, 0.5)
  return 13
}

async function sameRevisionStatus(p) {
  const path = url => url.pathname === dec + '/refresh-status'
  await p.getByRole('button', { name: '技术支持计分依据', exact: true }).click()
  const drawer = p.locator('.evidence').last()
  await drawer.getByText(/月表版本/).first().waitFor()
  let state = 'RUNNING'
  await p.route(path, async r => {
    const res = await r.fetch()
    const json = await res.json()
    Object.assign(json.data.live, {state, reasonCode: state === 'FAILED' ? 'REVIEW_CONFLICT' : null})
    await r.fulfill({response: res, json})
  })
  try {
    for (const [next, message] of [['RUNNING','正在核算'],['FAILED','核算冲突'],['BLOCKED','受保护'],['CURRENT','已核对最新数据']]) {
      state = next
      await p.evaluate(() => document.dispatchEvent(new Event('visibilitychange')))
      await drawer.getByText(message, {exact:false}).first().waitFor()
      assert.ok((await p.locator('.review-drawer .published-revision').first().textContent()).includes(message))
      assert.match(await drawer.innerText(), /截至 2026-12-31.*最近核对成功/)
    }
  } finally {
    await p.unroute(path)
    await p.keyboard.press('Escape')
  }
  console.error('T085 same revision status changes passed')
}

async function run(browser) {
  const context = await browser.newContext({ baseURL: base, viewport: { width: 1280, height: 900 } })
  await context.route('**/*', route => new URL(route.request().url()).origin === base ? route.continue() : route.abort())
  const { p, get } = await enter(context)
  await exercise(p, get)
  await concurrentChange({ get, rdLeader: await login(context, 'adjust2'), dec, sheet })
  const revision = await repriceSupport(p, get)
  const users = { get, self: await login(context, 'e2eself'), other: await login(context, 'e2eother') }
  await feedback(users, dec, revision, true)
  if (first === 'reviews') {
    await visible(p, null, revision)
    await p.getByRole('button', { name: '验收甲', exact: true }).first().click()
    await p.locator('.feedback textarea[readonly]').nth(3).waitFor({ state: 'visible' })
    assert.equal(await p.locator('.feedback textarea:not([readonly])').count(), 0)
    await sameRevisionStatus(p)
  }
  await command('YEAR')
  if (first === 'reviews') {
    await p.locator('.feedback textarea:not([readonly])').nth(2).waitFor({ state: 'visible', timeout: 30000 })
    assert.equal(await p.locator('.feedback textarea[readonly]').count(), 1)
  }
  await feedback(users, dec, revision, false)
  const jan = monthly + '2027-01'
  const start = performance.now()
  while (!(await get(jan + '/refresh-status')).revision) {
    assert.ok(performance.now() - start < 60000, 'January publication timeout')
    await new Promise(resolve => setTimeout(resolve, 400))
  }
  await feedback(users, jan, 1, true)
  assert.equal((await get(dec + '/refresh-status')).revision, String(revision))
  assert.deepEqual(errors, [])
  console.log('PASSED')
}

async function main() {
  assert.equal(process.env.PRD_LIVE_CLOCK_IT, 'true')
  assert.ok(process.env.PRD_DEMO_CRED && ['reviews', 'adjustments'].includes(first))
  const browser = await chromium.launch({
    channel: 'msedge', headless: true, args: ['--disable-background-networking', '--no-first-run', '--no-default-browser-check'],
  })
  try { await run(browser) } finally { await browser.close() }
}
main().catch(error => { console.error(error); process.exitCode = 1 }).finally(() => lines.close())
