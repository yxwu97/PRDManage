// T012. Use only with the isolated e2e fixture and a loopback Vite proxy.
const { chromium } = require('playwright')
const assert = require('node:assert/strict')
const { createInterface } = require('node:readline')

const base = process.env.PRD_ADJUSTMENT_URL || 'http://127.0.0.1:25137'
assert.match(base, /^http:\/\/127\.0\.0\.1:\d+$/)
const clockTest = process.env.PRD_ADJUSTMENT_CLOCK_IT === 'true'
const adjustments = '/api/performance-adjustments'
const monthly = month => '/api/performance/reviews/' + month + '/adjustments'
const click = (p, name) => p.getByRole('button', { name, exact: true }).click()

async function read(p, path, action) {
  const [response] = await Promise.all([
    p.waitForResponse(r => r.request().method() === 'GET' && new URL(r.url()).pathname === path),
    action(),
  ])
  assert.equal(response.status(), 200, path)
  const { code, data } = await response.json()
  assert.equal(code, 200, path)
  return { data, params: new URL(response.url()).searchParams }
}

async function advanceClock() {
  const lines = createInterface({ input: process.stdin })
  try {
    const ack = new Promise((resolve, reject) => {
      const timer = setTimeout(() => reject(new Error('Clock advance timed out')), 45000)
      lines.once('line', line => { clearTimeout(timer); resolve(line) })
    })
    console.log('READY_FOR_2027')
    assert.equal(await ack, 'ADVANCE_DONE')
  } finally {
    lines.close()
    process.stdin.pause()
  }
}

async function run(browser) {
  const context = await browser.newContext({ baseURL: base, viewport: { width: 1280, height: 900 } })
  await context.route('**/*', route => new URL(route.request().url()).origin === base ? route.continue() : route.abort())
  const p = await context.newPage()
  const errors = []
  p.on('pageerror', error => errors.push(error.message))
  p.setDefaultTimeout(12000)
  await p.goto('/login')
  await p.locator('[name=username]').fill('e2eadmin')
  await p.locator('[name=password]').fill(process.env.PRD_DEMO_CRED)
  await click(p, '登录')
  const menu = p.locator('.nav-link[href="/performance-adjustments"]')
  const month = p.locator('.list-filters input[type=month]')
  const indicator = p.locator('#adjustment-indicator')
  const employee = p.locator('#adjustment-user-filter')
  const keyword = p.locator('.list-filters input[maxlength="120"]').last()
  const rows = p.locator('.table-surface tbody tr')
  const monthQueries = []
  p.on('request', r => {
    const url = new URL(r.url())
    if (/^\/api\/performance\/reviews\/\d{4}-\d\d\/adjustments$/.test(url.pathname)) monthQueries.push(url)
  })

  async function defaultMonth(action, expected) {
    const first = monthQueries.length
    const [listing, { data }] = await Promise.all([
      p.waitForResponse(r => r.request().method() === 'GET' &&
        /^\/api\/performance\/reviews\/\d{4}-\d\d\/adjustments$/.test(new URL(r.url()).pathname)),
      read(p, adjustments + '/context', action),
    ])
    assert.equal(data.cutoverState, 'ACTIVE')
    assert.equal(data.currentMonth, expected || data.currentMonth)
    assert.equal(listing.status(), 200)
    const { data: current } = await listing.json()
    assert.equal(current.availability, 'NOT_CALCULATED')
    const message = current.live ? '当月尚未生成月表' : '该月尚未核算，请先按月核算'
    await p.getByText(message, { exact: true }).first().waitFor()
    assert.equal(await month.inputValue(), data.currentMonth)
    assert.equal(await indicator.inputValue(), '')
    assert.equal(await keyword.inputValue(), '')
    assert.equal(await employee.inputValue(), '')
    assert.equal(monthQueries.length, first + 1)
    const request = monthQueries[first]
    assert.equal(request.pathname, monthly(data.currentMonth))
    assert.equal(request.searchParams.get('pageNum'), '1')
    for (const key of ['q', 'indicator', 'userId', 'revision']) assert.equal(request.searchParams.has(key), false)
  }

  await defaultMonth(() => menu.click(), clockTest ? '2026-12' : undefined)
  const november = '2026-11'
  const selectNovember = () => read(p, monthly(november), () => month.fill(november))
  const published = await selectNovember()
  assert.equal(published.data.availability, 'READY')
  assert.equal(typeof published.data.revision, 'string')
  const size = p.getByLabel('每页数量')
  for (const value of ['20', '50', '100', '10']) {
    const resized = await read(p, monthly(november), () => size.selectOption(value))
    assert.equal(resized.params.get('revision'), published.data.revision)
    assert.equal(resized.params.get('pageNum'), '1')
    assert.equal(resized.params.get('pageSize'), value)
    assert.equal(resized.data.page.total, published.data.page.total)
  }
  if (published.data.page.total > 10) {
    const next = await read(p, monthly(november), () => click(p, '2'))
    assert.equal(next.params.get('pageNum'), '2')
    assert.equal(next.params.get('revision'), published.data.revision)
  }
  await read(p, monthly(november), () => indicator.selectOption('SUPPORT'))
  await p.locator('.el-select__wrapper').filter({ has: employee }).click()
  await employee.fill('e2eself')
  await p.getByRole('option', { name: /验收甲.*e2eself/ }).click()
  await keyword.fill('DEMO-01')
  const found = await read(p, monthly(november), () => click(p, '查询'))
  assert.equal(found.params.get('userId'), '991001')
  assert.equal(found.params.get('indicator'), 'SUPPORT')
  assert.equal(found.params.get('q'), 'DEMO-01')
  assert.equal(found.params.get('pageNum'), '1')
  assert.equal(found.data.page.total, 1)
  const row = rows.filter({ hasText: 'DEMO-01' })
  const detailButton = row.getByRole('button', { name: '详情', exact: true })
  await read(p, monthly(november) + '/detail', () => detailButton.click())
  await p.getByRole('dialog').getByText('逾期天数', { exact: true }).waitFor()
  await p.keyboard.press('Escape')
  await p.getByRole('dialog').waitFor({ state: 'hidden' })
  await p.waitForFunction(() => document.activeElement?.textContent?.trim() === '详情')
  assert.equal(await month.inputValue(), november)
  assert.equal(await indicator.inputValue(), 'SUPPORT')
  assert.equal(await keyword.inputValue(), 'DEMO-01')
  assert.equal(await p.locator('.list-pager [aria-current=page]').innerText(), '1')
  assert.equal(await size.inputValue(), '10')
  if (clockTest) await advanceClock()
  await defaultMonth(() => click(p, '重置'), clockTest ? '2027-01' : undefined)

  // Delay only the delivery of a genuine server response to force out-of-order completion.
  let releaseOld
  const delayed = new Promise(resolve => { releaseOld = resolve })
  let oldArrived
  const arrived = new Promise(resolve => { oldArrived = resolve })
  let oldDone
  const done = new Promise(resolve => { oldDone = resolve })
  await p.route('**' + monthly(november) + '?*', async route => {
    const response = await route.fetch()
    oldArrived()
    await delayed
    try { await route.fulfill({ response }) } catch { /* the client can cancel this request */ }
    finally { oldDone() }
  }, { times: 1 })
  await month.fill(november)
  await arrived
  await read(p, monthly('2099-12'), () => month.fill('2099-12'))
  await p.getByText('考核月尚未开始', { exact: false }).first().waitFor()
  releaseOld()
  await done
  await p.waitForLoadState('networkidle')
  assert.equal(await month.inputValue(), '2099-12')
  assert.equal(await rows.filter({ hasText: 'DEMO-' }).count(), 0)
  assert.equal(await p.getByText('考核月尚未开始', { exact: false }).first().isVisible(), true)

  const old = await read(p, adjustments, () => month.fill('2026-10'))
  assert.equal(old.params.get('assessmentMonth'), '202610')
  await p.getByText(/历史只读/, { exact: false }).last().waitFor()
  await keyword.fill('历史调整')
  await read(p, adjustments, () => click(p, '查询'))
  await read(p, adjustments, () => p.getByLabel('每页数量').selectOption('20'))
  await read(p, adjustments + '/991006', () => rows.getByRole('link', { name: '详情' }).click())
  await p.getByText('历史调整', { exact: true }).waitFor()
  assert.equal(await p.getByRole('link', { name: '编辑', exact: true }).count(), 0)
  const back = await read(p, adjustments, () => p.locator('.back-link').click())
  assert.equal(back.params.get('q'), '历史调整')
  assert.equal(back.params.get('pageNum'), '1')
  assert.equal(back.params.get('pageSize'), '20')
  assert.equal(await p.locator('.list-pager [aria-current=page]').innerText(), '1')
  assert.equal(await month.inputValue(), '2026-10')
  assert.equal(await p.getByLabel('每页数量').inputValue(), '20')
  await keyword.fill('')
  const nextMonth = await selectNovember()
  assert.equal(nextMonth.params.get('pageNum'), '1')
  assert.equal(nextMonth.params.get('pageSize'), '20')
  await p.setViewportSize({ width: 640, height: 800 })
  await rows.filter({ hasText: 'DEMO-01' }).waitFor()
  assert.equal(await p.locator('.table-surface').count(), 1)
  await p.locator('.list-pager').evaluate(pager => { pager.style.maxWidth = '220px' })
  const alignment = await p.locator('.list-pager').evaluate(pager => ({
    wrapped: pager.children[0].getBoundingClientRect().bottom <= pager.children[1].getBoundingClientRect().top,
    rightGap: [...pager.children].map(item => Math.abs(pager.getBoundingClientRect().right -
      parseFloat(getComputedStyle(pager).paddingRight) - item.getBoundingClientRect().right)),
  }))
  assert.ok(alignment.wrapped && alignment.rightGap.every(gap => gap < 2), JSON.stringify(alignment))
  assert.deepEqual(errors, [])
}

async function main() {
  assert.ok(process.env.PRD_DEMO_CRED)
  const browser = await chromium.launch({
    channel: 'msedge', headless: true, args: ['--disable-background-networking', '--no-first-run', '--no-default-browser-check'],
  })
  try {
    await run(browser)
    console.log('PASSED')
  } finally { await browser.close() }
}
main().catch(error => { console.error(error); process.exitCode = 1 })
