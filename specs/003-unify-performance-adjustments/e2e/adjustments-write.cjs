// T064 / SC-005. This writes ten audit records in the isolated quickstart fixture.
// PRD_ADJUSTMENT_FILTER_IT=true runs T073 separately (four changes, original scores restored).
// PRD_ADJUSTMENT_FOCUS_IT=true keeps a receipt open through eleven newer changes in another tab.
// Run only after T012 on a disposable copy with the November 2026 baseline.
const { chromium } = require('playwright')
const assert = require('node:assert/strict')

const base = process.env.PRD_ADJUSTMENT_URL || 'http://127.0.0.1:25137'
assert.match(base, /^http:\/\/127\.0\.0\.1:\d+$/)
const month = '2026-11'
const review = '/api/performance/reviews'
const adjustments = review + '/' + month + '/adjustments'
const sheet = review + '/' + month + '/users/991001'
const evidence = sheet + '/lines/SUPPORT'
const button = (where, name) => where.getByRole('button', { name, exact: true })
const errors = []
async function result(p, path, method = 'GET') {
  const response = await p.waitForResponse(r => r.request().method() === method && new URL(r.url()).pathname === path)
  const body = await response.json()
  assert.equal(response.status(), 200, path + ' ' + response.status() + ' ' + body.message)
  assert.equal(body.code, 200, path)
  return body.data
}
async function read(p, path, action) {
  const [data] = await Promise.all([result(p, path), action()])
  return data
}
async function login(context, account = 'e2eadmin', id = '991000') {
  const p = await context.newPage()
  p.setDefaultTimeout(20000)
  p.on('pageerror', error => errors.push(error.message))
  await p.goto('/login')
  await p.locator('[name=username]').fill(account)
  await p.locator('[name=password]').fill(process.env.PRD_DEMO_CRED)
  const [auth] = await Promise.all([result(p, '/api/auth/login', 'POST'), button(p, '登录').click()])
  assert.equal(auth.user.id, id)
  assert.equal(auth.user.userNo, account)
  assert.equal(auth.user.legacyLastMonth, '2026-10')
  assert.equal(auth.user.systemAdmin, account === 'e2eadmin')
  return p
}

async function verifyEvidence(p, detail, expected) {
  const { score, total, bonus, deduction, no, effective, original, description } = expected
  assert.equal(detail.visibility, 'FULL')
  assert.equal(detail.page.total, 40)
  assert.equal(detail.bonus, bonus)
  assert.equal(detail.deduction, deduction)
  assert.equal(detail.score, score)
  const table = p.locator('dialog.evidence[open]')
  await table.getByText(/基础分 .*加分 .*扣分/).first().waitFor()
  if (!detail.page.items.some(row => row.businessNo === no)) {
    detail = await read(p, evidence, () => table.getByLabel('每页数量').selectOption('100'))
  }
  const task = detail.page.items.find(row => row.businessNo === no)
  assert.ok(task)
  assert.equal(task.overdueDays, original * 2)
  assert.equal(task.originalDeduction, original)
  assert.equal(task.effectiveDeduction, effective)
  assert.equal(task.deduction, effective)
  if (description) assert.equal(task.description, description)
  const cells = table.locator('tbody tr').filter({ hasText: no }).locator('td')
  await cells.first().waitFor()
  assert.equal(await cells.nth(6).innerText(), String(task.overdueDays))
  assert.equal(await cells.nth(7).innerText(), String(original))
  assert.equal(await cells.nth(9).innerText(), String(effective))
  const summary = (await table.locator('.dialog-body').innerText()).replace(/\s+/g, ' ')
  assert.ok(summary.includes('加分 ' + bonus) && summary.includes('扣分 ' + deduction))
  assert.ok(summary.includes('封顶保底后 ' + score))
  assert.equal(await p.locator('dialog.review-drawer[open] .dialog-body p strong').first().innerText(), String(total))
}

async function verifyGroup(q, reply, history, reasons, removedRef) {
  const drawer = q.locator('dialog.adjustment-history[open]')
  const items = drawer.locator('ol li')
  await items.first().waitFor()
  assert.match(await drawer.locator('h3').innerText(), /验收甲/)
  assert.ok((await drawer.innerText()).includes('本次保存 · 月表版本 ' + reply.revision))
  assert.equal(history.total, reasons.length)
  assert.equal(await items.count(), reasons.length)
  assert.deepEqual(history.items.map(row => row.description).sort(), reasons)
  for (const row of history.items) {
    assert.equal(row.userId, '991001')
    assert.equal(row.indicator, 'STANDARD')
    assert.equal(row.origin, 'SHEET')
    assert.equal(row.toRevision, reply.revision)
    assert.equal(row.operation, removedRef ? 'REMOVE' : 'ADD')
    const item = items.filter({ hasText: row.description })
    const ref = removedRef ? row.beforeValue.evidenceRef : row.afterValue.evidenceRef
    if (removedRef) assert.equal(ref, removedRef)
    assert.ok((await item.innerText()).includes(ref))
  }
  const impacts = history.items.filter(row => row.afterValue.total != null)
  assert.equal(impacts.length, 1)
  const before = removedRef ? 9 : 15
  const after = removedRef ? 12 : 9
  const change = removedRef ? '+3' : '-6'
  const { beforeValue, afterValue } = impacts[0]
  assert.deepEqual([beforeValue.score, afterValue.baselineScore, afterValue.score], [before, before, after])
  assert.deepEqual([beforeValue.total, afterValue.baselineTotal, afterValue.total],
    [before + 85.5, before + 85.5, after + 85.5])
  const impact = items.locator('.impact p')
  for (const [label, offset] of [['单项得分', 0], ['月度总分', 85.5]]) {
    const line = impact.filter({ hasText: label })
    assert.equal(await line.count(), 1)
    assert.ok((await line.innerText()).includes(`${before + offset} → ${after + offset}（${change} 分）`))
  }
  assert.equal(await impact.filter({ hasText: '规则或事实更新 0 分，整组事项 ' + change + ' 分' }).count(), 2)
  await button(drawer, '关闭').click()
  await drawer.waitFor({ state: 'hidden' })
}

async function prepareManual(p, evidenceCode) {
  p.on('response', response => {
    const path = new URL(response.url()).pathname
    if (path.startsWith(adjustments)) console.log('manual', response.request().method(), path, response.status())
  })
  p.on('pageerror', e => console.error('manual page error', e.message))
  const employee = p.locator('#adjustment-user-filter')
  await read(p, adjustments, () => p.locator('#adjustment-indicator').selectOption('STANDARD'))
  await p.locator('.el-select__wrapper').filter({ has: employee }).click()
  await employee.fill('e2eself')
  await p.getByRole('option', { name: /验收甲.*e2eself/ }).click()
  await p.getByRole('option', { name: /验收甲.*e2eself/ }).waitFor({ state: 'hidden' })
  const search = p.locator('.list-filters input[maxlength="120"]').last()
  await search.fill(evidenceCode)
  const initial = await read(p, adjustments, () => search.press('Enter'))
  assert.equal(initial.page.total, 0)
  assert.ok(initial.allowedCreates.includes('STANDARD'))
}

function manualActions(p, q) {
  const dialog = p.locator('dialog[open]')
  const row = p.locator('.monthly-table tbody tr')
  const enter = async (type, id) => {
    const editor = await read(p, adjustments + '/editor-context', () => type === 'ADD'
      ? button(p, '新增').click() : button(row.filter({ hasText: id }), type === 'EDIT' ? '编辑' : '删除').click())
    assert.equal(editor.scoringMode, 'SCORED')
    assert.ok(editor.actions.includes(type))
    assert.equal(editor.events, undefined)
  }
  const commit = async (type, expectedScore, id, reason) => {
    const remove = type === 'REMOVE'
    await dialog.getByLabel(remove ? '删除原因' : '事项说明', { exact: true }).fill(reason)
    const [receipt, list, detail, person] = await Promise.all([
      result(p, adjustments + '/changes', 'POST'), result(p, adjustments), result(p, adjustments + '/detail'),
      result(q, sheet), button(dialog, remove ? '确认删除' : '保存调整').click(),
    ])
    assert.equal(receipt.locator.deleted, remove)
    assert.equal(detail.changeId, receipt.changeId)
    assert.equal(detail.deleted, remove)
    assert.equal(detail.description, reason)
    assert.equal(detail.afterValue.score, expectedScore)
    assert.equal(detail.afterValue.total, expectedScore + 85.5)
    assert.equal((remove ? detail.beforeValue : detail).evidenceRef, id)
    assert.equal(list.revision, receipt.revision)
    assert.equal(list.page.total, remove ? 0 : 1)
    assert.equal(person.revision, receipt.revision)
    await revisions(p, q, receipt.revision)
    assert.equal(person.scores.STANDARD, expectedScore)
    assert.equal(person.total, expectedScore + 85.5)
    await dialog.getByText(reason, { exact: true }).waitFor()
    await button(dialog, '关闭').click()
    await dialog.waitFor({ state: 'hidden' })
    console.log(JSON.stringify({ type, revision: receipt.revision, score: expectedScore, total: person.total }))
    return receipt.locator.eventKey
  }
  return { enter, commit, dialog }
}

async function manual(p, q, baseline) {
  const evidenceCode = 'SC003-' + baseline.revision
  await prepareManual(p, evidenceCode)
  const { enter, commit, dialog } = manualActions(p, q)
  await enter('ADD')
  await dialog.getByLabel('提供部门', { exact: true }).fill('研发中心')
  await dialog.getByLabel('依据编号', { exact: true }).fill(evidenceCode)
  const eventKey = await commit('ADD', 12, evidenceCode, '规范复核一次')
  await enter('EDIT', evidenceCode)
  await dialog.getByLabel('次数', { exact: true }).fill('2')
  assert.equal(await commit('EDIT', 9, evidenceCode, '规范复核两次'), eventKey)
  await enter('REMOVE', evidenceCode)
  assert.equal(await commit('REMOVE', 15, evidenceCode, '规范复核撤销'), eventKey)
  const history = await read(p, adjustments + '/history', () => button(p, '调整历史').click())
  const own = history.items.filter(item => item.eventKey === eventKey)
  assert.deepEqual(own.map(row => row.operation), ['REMOVE', 'EDIT', 'ADD'])
  assert.deepEqual(own.map(row => row.afterValue.score), [15, 9, 12])
  await dialog.getByText('规范复核撤销', { exact: true }).first().waitFor()
  await button(dialog, '关闭').click()

  const { pair, remaining } = await sheetPair(p, q, evidenceCode)
  await enter('REMOVE', remaining.evidenceRef)
  await commit('REMOVE', 15, remaining.evidenceRef, '恢复未登记')
  const final = await read(p, adjustments + '/history', () => button(p, '调整历史').click())
  const group = final.items.filter(item => item.origin === 'SHEET' && pair.some(x => x.eventKey === item.eventKey))
  assert.equal(group.length, 3)
  assert.equal(group.find(item => item.operation === 'REMOVE').description, '整组移除一笔')
  assert.equal(group.filter(item => item.operation === 'ADD' && item.afterValue.total != null).length, 1)
  assert.deepEqual(errors, [])
  console.log('MANUAL PASSED', JSON.stringify({ listScores: [12, 9, 15], groupAudit: group.length, restoredTotal: 100.5 }))
}

// Switch to the original monthly sheet. A second save removes one item and preserves the other.
async function sheetPair(p, q, evidenceCode) {
  const standard = sheet + '/lines/STANDARD'
  const panel = q.locator('dialog.evidence[open]')
  await button(panel, '关闭').click()
  await panel.waitFor({ state: 'hidden' })
  const openEvents = async () => {
    await read(q, standard, () => button(q, '研发规范达成计分依据').click())
    await read(q, standard, () => button(panel, '编辑事件').click())
  }
  const saveEvents = async (expected, removedRef) => {
    const [reply, list, history] = await Promise.all([result(q, sheet + '/events', 'POST'), result(p, adjustments),
      result(q, adjustments + '/history'), button(panel, '保存并重算').click()])
    assert.equal(list.revision, reply.revision)
    assert.equal(list.page.total, expected)
    await verifyGroup(q, reply, history, removedRef ? ['整组移除一笔'] : ['整组复核A', '整组复核B'], removedRef)
    await button(q, '研发规范达成计分依据').waitFor()
    console.log(JSON.stringify({ type: 'GROUP', revision: reply.revision, items: expected }))
    return list.page.items
  }
  await openEvents()
  for (const suffix of ['A', 'B']) {
    await button(panel, '添加事件').click()
    await panel.getByLabel('依据编号', { exact: true }).last().fill(evidenceCode + suffix)
    await panel.getByLabel('事项说明', { exact: true }).last().fill('整组复核' + suffix)
  }
  const pair = await saveEvents(2)
  await openEvents()
  const fields = panel.locator('section.event')
  const removedRef = await fields.first().getByLabel('依据编号', { exact: true }).inputValue()
  const kept = pair.find(item => item.evidenceRef !== removedRef)
  await button(fields.first(), '移除').click()
  await panel.getByLabel('删除原因', { exact: true }).fill('整组移除一笔')
  const [remaining] = await saveEvents(1, removedRef)
  assert.equal(remaining.eventKey, kept.eventKey)
  assert.equal(remaining.description, kept.description)
  assert.equal(remaining.changeId, kept.changeId)
  return { pair, remaining }
}

async function revisions(p, q, revision) {
  const text = '月表版本 ' + revision
  await p.locator('.table-surface .muted').filter({ hasText: text }).first().waitFor({ state: 'attached' })
  for (const selector of ['.table-heading', '.review-drawer']) {
    const version = q.locator(selector + ' .published-revision')
    await version.filter({ hasText: text }).waitFor({ state: 'attached' })
    assert.ok((await version.innerText()).trim().endsWith(text))
  }
}

async function run(browser) {
  const context = await browser.newContext({ baseURL: base, viewport: { width: 1440, height: 960 } })
  await context.route('**/*', route => new URL(route.request().url()).origin === base ? route.continue() : route.abort())
  // Keep this sheet and its evidence open. Each save must invalidate them without a second calculation.
  const q = await login(context)
  const monthlyLink = q.locator('.nav-link[href="/performance/reviews"]')
  let initial = await read(q, review, () => monthlyLink.click())
  const monthInput = q.locator('input[type=month]')
  if (await monthInput.inputValue() !== month) initial = await read(q, review, () => monthInput.fill(month))
  assert.equal(initial.ruleVersion, '2')
  assert.equal(initial.page.total, 2)
  assert.equal(initial.periodState, 'READY')
  const comparison = initial.page.items.find(row => row.userId === '991002')
  assert.ok(comparison)
  const baseline = await read(q, sheet, () => button(q, '验收甲').click())
  assert.equal(baseline.scores.SUPPORT, 50.5)
  assert.equal(baseline.total, 100.5)
  const first = await read(q, evidence, () => button(q, '技术支持计分依据').click())
  await verifyEvidence(q, first, { no: 'DEMO-01', score: 50.5, total: 100.5, bonus: 2, deduction: 1.5, original: 0.5, effective: 0.5 })
  const p = await login(context)
  const entrance = await read(p, '/api/performance-adjustments/context',
    () => p.locator('.nav-link[href="/performance-adjustments"]').click())
  assert.equal(entrance.cutoverState, 'ACTIVE')
  assert.equal(entrance.activationMonth, month)
  assert.ok(entrance.canViewMonthly && entrance.canViewLegacy)
  const input = p.locator('.list-filters input[type=month]')
  if (entrance.currentMonth !== month) await read(p, adjustments, () => input.fill(month))
  const persons = await read(p, adjustments, () => p.locator('#adjustment-indicator').selectOption('SUPPORT'))
  assert.equal(persons.revision, baseline.revision)
  await revisions(p, q, baseline.revision)
  await q.locator('.review-drawer').getByText(/每单实扣均为零.*全部免扣.*恢复正扣分后撤销/).waitFor({ state: 'attached' })
  const tasks = persons.page.items.filter(row => row.userNo === 'e2eself')
  assert.deepEqual(tasks.map(row => row.businessNo).sort(), ['DEMO-01', 'DEMO-02'])
  assert.ok(tasks.every(row => row.fixedDeduction == null && row.actions.includes('SET')))
  if (process.env.PRD_ADJUSTMENT_FOCUS_IT === 'true') return locateReceipt(p, q, comparison)
  if (process.env.PRD_ADJUSTMENT_MANUAL_IT === 'true') return manual(p, q, baseline)
  return automatic(p, q, baseline, comparison)
}

async function openTask(p, no, restore, original, filter) {
  const employee = p.locator('#adjustment-user-filter')
  await p.locator('.el-select__wrapper').filter({ has: employee }).click()
  await employee.fill('e2eself')
  await p.getByRole('option', { name: /验收甲.*e2eself/ }).click()
  await p.locator('.list-filters input[maxlength="120"]').last().fill(filter || no)
  const before = await read(p, adjustments, () => button(p, '查询').click())
  assert.equal(before.page.total, filter && no === 'DEMO-02' ? 2 : 1)
  const old = before.page.items.find(row => row.businessNo === no)
  assert.ok(old)
  assert.equal(old.userId, '991001')
  assert.equal(old.originalDeduction, original)
  assert.equal(old.effectiveDeduction, restore ? 0 : original)
  if (filter) assert.ok(old.description.includes(filter))
  const row = p.locator('.monthly-table tbody tr').filter({ hasText: no })
  const open = await read(p, adjustments + '/detail', () => button(row, restore ? '恢复规则值' : '修改扣分').click())
  assert.equal(open.inputId, old.inputId)
  if (restore && no === 'DEMO-01' && filter) {
    assert.notEqual(open.toRevision, before.revision)
    const dialog = p.locator('dialog[open]')
    await dialog.locator('.change-heading').waitFor()
    assert.ok((await dialog.locator('.change-heading').innerText()).includes(
      '月表版本 ' + open.fromRevision + ' → ' + open.toRevision))
    assert.ok((await dialog.locator('.muted').first().innerText()).includes('月表版本 ' + before.revision))
  }
  return { row, old }
}

async function checkFilterExit(p, request, filter, row, list, detail, dialog) {
  const params = new URL(request.url()).searchParams
  assert.equal(params.get('q'), filter)
  assert.equal(params.get('indicator'), 'SUPPORT')
  assert.equal(params.get('userId'), '991001')
  assert.equal(params.get('pageNum'), '1')
  assert.equal(await p.locator('.list-filters input[maxlength="120"]').last().inputValue(), filter)
  assert.equal(await p.locator('.list-filters input[type=month]').inputValue(), month)
  assert.equal(await p.locator('#adjustment-indicator').inputValue(), 'SUPPORT')
  assert.equal(await p.locator('.table-surface .list-pager [aria-current=page]').innerText(), '1')
  const second = detail.businessNo === 'DEMO-02'
  assert.equal(list.page.pageNum, 1)
  assert.equal(list.page.total, second ? 1 : 0)
  assert.deepEqual(list.page.items.map(item => item.businessNo), second ? ['DEMO-01'] : [])
  await row.waitFor({ state: 'hidden' })
  if (second) await p.locator('.monthly-table tbody tr').filter({ hasText: 'DEMO-01' }).waitFor()
  else await p.getByText('没有符合条件的记录', { exact: true }).waitFor()
  const diff = second ? -6 : -0.5
  assert.equal(detail.afterValue.score - detail.beforeValue.score, diff)
  assert.equal(detail.afterValue.total - detail.beforeValue.total, diff)
  assert.equal(await dialog.locator('.impact p').filter({ hasText: '（' + diff + ' 分）' }).count(), 2)
  assert.equal(await dialog.locator('dt').filter({ hasText: '业务编号' }).locator('xpath=following-sibling::dd[1]').innerText(),
    detail.businessNo)
}

async function checkAutomaticHistory(q, detail) {
  const row = q.locator('dialog.evidence[open] tbody tr').filter({ hasText: detail.businessNo })
  const history = await read(q, adjustments + '/history', () => button(row, '调整历史').click())
  const drawer = q.locator('dialog.adjustment-history[open]')
  const latest = drawer.locator('ol li').first()
  await latest.waitFor()
  assert.equal(history.items[0].changeId, detail.changeId)
  assert.equal(history.items[0].toRevision, detail.toRevision)
  const text = (await latest.innerText()).replace(/\s+/g, ' ')
  for (const field of ['businessNo', 'plannedOn', 'completedOn', 'overdueStart', 'overdueEnd', 'overdueDays']) {
    assert.ok(detail[field])
    assert.equal(history.items[0][field], detail[field])
  }
  assert.ok(text.includes('业务编号 ' + detail.businessNo))
  assert.ok(text.includes('计划日 ' + detail.plannedOn + ' · 完成日 ' + detail.completedOn))
  assert.ok(text.includes('逾期区间 ' + detail.overdueStart + ' 至 ' + detail.overdueEnd))
  assert.ok(text.includes(detail.description))
  assert.ok(text.includes('月度总分 ' + detail.beforeValue.total + ' → ' + detail.afterValue.total))
  await button(drawer, '关闭').click()
  await drawer.waitFor({ state: 'hidden' })
}

async function adjustTask(p, q, comparison, step, description, filter) {
  const [no, operation, score, deduction] = step
  const original = no === 'DEMO-01' ? 0.5 : 1
  const restore = operation === 'RESTORE'
  const effective = restore ? original : 0
  const { row, old } = await openTask(p, no, restore, original, filter)
  const dialog = p.locator('dialog[open]')
  if (!restore) await dialog.getByLabel('最终扣分', { exact: true }).fill('0')
  await dialog.getByLabel('调整说明', { exact: true }).fill(description)
  const [receipt, list, detail, monthly, person, lines, request] = await Promise.all([
    result(p, adjustments + '/changes', 'POST'), result(p, adjustments), result(p, adjustments + '/detail'),
    result(q, review), result(q, sheet), result(q, evidence),
    p.waitForRequest(r => r.method() === 'GET' && new URL(r.url()).pathname === adjustments),
    button(dialog, restore ? '确认恢复' : '保存调整').click(),
  ])
  assert.equal(typeof receipt.revision, 'string')
  assert.equal(list.revision, receipt.revision)
  assert.equal(detail.businessNo, no)
  assert.equal(detail.userId, old.userId)
  assert.equal(detail.sourceType, old.sourceType)
  assert.equal(detail.sourceKey, old.sourceKey)
  assert.equal(detail.changeId, receipt.changeId)
  assert.equal(detail.inputId, receipt.locator.inputId)
  assert.equal(detail.originalDeduction, original)
  assert.equal(detail.effectiveDeduction, effective)
  assert.equal(detail.description, description)
  assert.equal(detail.score, score)
  assert.equal(detail.total, score + 50)
  assert.equal(detail.beforeValue.effectiveDeduction, old.effectiveDeduction)
  assert.equal(detail.afterValue.effectiveDeduction, effective)
  assert.equal(monthly.revision, receipt.revision)
  assert.equal(person.revision, receipt.revision)
  await revisions(p, q, receipt.revision)
  assert.equal(person.scores.SUPPORT, score)
  assert.equal(person.total, score + 50)
  assert.deepEqual(monthly.page.items.find(item => item.userId === comparison.userId).scores, comparison.scores)
  await dialog.getByText(description, { exact: true }).waitFor()
  assert.equal(detail.toRevision, receipt.revision)
  const heading = await dialog.locator('.change-heading').innerText()
  assert.ok(heading.includes('月表版本 ' + detail.fromRevision + ' → ' + receipt.revision))
  assert.ok(heading.includes('绩效调整清单'))
  assert.equal(await dialog.locator('dt').filter({ hasText: '规则原扣' }).locator('xpath=following-sibling::dd[1]').innerText(), '扣 ' + original + ' 分')
  assert.equal(await dialog.locator('dt').filter({ hasText: '实际扣分' }).locator('xpath=following-sibling::dd[1]').innerText(), '扣 ' + effective + ' 分')
  if (filter) await checkFilterExit(p, request, filter, row, list, detail, dialog)
  else {
    assert.equal(list.page.total, 1)
    assert.equal(list.page.items[0].effectiveDeduction, effective)
    assert.equal(await row.locator('.score').nth(1).innerText(), '扣 ' + effective + ' 分')
  }
  await verifyEvidence(q, lines, { score, total: score + 50, bonus: score === 57 ? 7 : 2,
    deduction, no, effective, original, description })
  if (filter) await checkAutomaticHistory(q, detail)
  return { no, operation, original, before: old.effectiveDeduction, effective, deduction, score,
    total: score + 50, revision: receipt.revision }
}

async function locateReceipt(p, q, comparison) {
  const no = 'DEMO-01'
  const set = [no, 'SET', 51, 1]
  const restore = [no, 'RESTORE', 50.5, 1.5]
  const description = '原回执定位-' + Date.now()
  const receipt = await adjustTask(p, q, comparison, set, description)
  const other = await login(p.context())
  await read(other, '/api/performance-adjustments/context',
    () => other.locator('.nav-link[href="/performance-adjustments"]').click())
  await read(other, adjustments, () => other.locator('.list-filters input[type=month]').fill(month))
  await read(other, adjustments, () => other.locator('#adjustment-indicator').selectOption('SUPPORT'))
  for (let i = 0; i < 11; i++) {
    await adjustTask(other, q, comparison, i % 2 ? set : restore, '后续调整-' + i)
    await button(other.locator('dialog[open]'), '关闭').click()
    await other.locator('dialog[open]').waitFor({ state: 'hidden' })
  }
  const [history, request] = await Promise.all([
    result(p, adjustments + '/history'),
    p.waitForRequest(r => new URL(r.url()).pathname === adjustments),
    button(p, '刷新并定位本次保存').click(),
  ])
  assert.equal(history.pageNum, 2)
  const target = history.items[1]
  assert.equal(target.description, description)
  assert.equal(target.toRevision, receipt.revision)
  assert.equal(target.beforeValue.effectiveDeduction, 0.5)
  assert.equal(target.afterValue.effectiveDeduction, 0)
  const params = new URL(request.url()).searchParams
  assert.equal(params.get('userId'), '991001')
  assert.equal(params.get('indicator'), 'SUPPORT')
  assert.equal(params.get('q'), no)
  const drawer = p.locator('.adjustment-history')
  const item = drawer.locator('li').filter({ hasText: '本次保存' })
  await item.getByText(description, { exact: true }).waitFor()
  assert.equal(await item.locator('.impact p').filter({ hasText: '0.5 分）' }).count(), 2)
  const first = await read(p, adjustments + '/history', () => drawer.locator('.list-pager').getByText('1', { exact: true }).click())
  assert.equal(first.pageNum, 1)
  assert.equal(first.items.length, 10)
  assert.deepEqual(errors, [])
  console.log('FOCUS PASSED', JSON.stringify({ revision: receipt.revision, newer: 11, page: history.pageNum }))
}

async function automatic(p, q, baseline, comparison) {
  const steps = [
    ['DEMO-01', 'SET', 51, 1],
    ['DEMO-02', 'SET', 57, 0],
    ['DEMO-02', 'RESTORE', 51, 1],
    ['DEMO-01', 'RESTORE', 50.5, 1.5],
  ]
  const filterTest = process.env.PRD_ADJUSTMENT_FILTER_IT === 'true'
  const anchor = 'T073-' + baseline.revision + '-复核中'
  const tests = filterTest ? steps : [...steps, ...steps, steps[0], steps[3]]
  const times = []
  const revisionIds = new Set([baseline.revision])
  for (const [index, step] of tests.entries()) {
    const start = performance.now()
    const [no, operation] = step
    const label = filterTest ? (operation === 'SET' ? anchor : 'T073-已复核') : 'SC-005 编号 ' + (index + 1)
    const description = label + ' ' + no + (operation === 'RESTORE' ? ' 恢复原扣' : ' 核定免扣')
    const output = await adjustTask(p, q, comparison, step, description, filterTest && operation === 'RESTORE' && anchor)
    const milliseconds = Math.ceil(performance.now() - start)
    assert.equal(revisionIds.has(output.revision), false)
    revisionIds.add(output.revision)
    times.push(milliseconds)
    console.log(JSON.stringify({ attempt: index + 1, ...output, milliseconds }))
    const dialog = p.locator('dialog[open]')
    await button(dialog, '关闭').click()
    await dialog.waitFor({ state: 'hidden' })
  }
  assert.deepEqual(errors, [])
  if (filterTest) return console.log('FILTER PASSED', JSON.stringify({ remainingRows: [1, 0], restoredTotal: 100.5 }))
  assert.ok(times.filter(ms => ms <= 60000).length >= 9)
  console.log('PASSED', JSON.stringify({ attempts: times.length, within60s: times.filter(ms => ms <= 60000).length,
    maxMilliseconds: Math.max(...times), restored: { support: 50.5, total: 100.5 } }))
}

// Expanded fixture only, after adjustments-roles.cjs. Both leaders have the same name.
async function teamSizes(browser) {
  for (const [account, id] of [['adjust1', '993001'], ['adjust2', '993002'], ['e2eadmin', '991000']]) {
    const context = await browser.newContext({ baseURL: base })
    const p = await login(context, account, id)
    await read(p, review, () => p.locator('.nav-link[href="/performance/reviews"]').click())
    const input = p.locator('.list-filters input[type=month]')
    if (await input.inputValue() !== month) await read(p, review, () => input.fill(month))
    const idx = account === 'adjust2' ? 1 : 0
    const data = await read(p, review + '/' + month + '/users/99300' + (idx + 1),
      () => button(p, '同名组长').nth(idx).click())
    assert.equal(data.visibility, 'FULL')
    assert.equal(data.memberCount, account === 'e2eadmin' ? 3 : undefined)
    await p.locator('.review-drawer').getByText('有效人数 ' + (data.memberCount ?? '—')).waitFor()
    await context.close()
  }
  console.log('PASS T086 full sources, restricted roster and administrator')
}

async function openSupport(context) {
  const p = await login(context)
  await read(p, '/api/performance-adjustments/context', () => p.locator('.nav-link[href="/performance-adjustments"]').click())
  const input = p.locator('.list-filters input[type=month]')
  if (await input.inputValue() !== month) await read(p, adjustments, () => input.fill(month))
  await read(p, adjustments, () => p.locator('#adjustment-indicator').selectOption('SUPPORT'))
  return p
}

async function searchText(p, text) {
  await p.locator('.list-filters input[maxlength="120"]').last().fill(text)
  return read(p, adjustments, () => button(p, '查询').click())
}

const sharedRow = p => p.locator('tr[data-adjustment-row*="COM04"]').filter({ hasText: 'adjust1' })
async function setShared(p, value, reason, keepOpen = false) {
  const detail = await read(p, adjustments + '/detail', () => button(sharedRow(p), '修改扣分').click())
  assert.equal(detail.userId, '993001')
  assert.equal(detail.sourceKey, 'ADJ-SHARED')
  const dialog = p.locator('dialog[open]')
  await dialog.getByLabel('最终扣分', { exact: true }).fill(String(value))
  await dialog.getByLabel('调整说明', { exact: true }).fill(reason)
  const [receipt, list] = await Promise.all([
    result(p, adjustments + '/changes', 'POST'), result(p, adjustments), result(p, adjustments + '/detail'),
    button(dialog, '保存调整').click(),
  ])
  await dialog.getByText(reason, { exact: true }).waitFor()
  if (!keepOpen) await button(dialog, '关闭').click()
  return { receipt, list }
}

async function lastPageHistory(p, other) {
  const code = 'T091-' + Date.now()
  const dialog = p.locator('dialog[open]')
  await searchText(p, code)
  for (let i = 1; i <= 11; i++) {
    await button(p, '新增').click()
    await dialog.getByLabel('依据编号', { exact: true }).fill(code + '-' + String(i).padStart(2, '0'))
    await dialog.getByLabel('事项说明', { exact: true }).fill('末页样本' + i)
    const [list] = await Promise.all([result(p, adjustments), result(p, adjustments + '/detail'),
      button(dialog, '保存调整').click()])
    assert.equal(list.page.total, i)
    await button(dialog, '关闭').click()
  }
  const last = await read(p, adjustments, () => button(p, '末页').click())
  assert.equal(last.page.items.length, 1)
  const row = last.page.items[0]
  const historyPath = adjustments + '/history'
  await read(p, historyPath, () => button(p.locator('.monthly-table'), '历史').click())
  await read(other, adjustments, () => other.locator('#adjustment-indicator').selectOption('STANDARD'))
  await searchText(other, row.evidenceRef)
  const match = other.locator('.monthly-table tr').filter({ has: other.getByText(row.evidenceRef, { exact: true }) })
  await button(match, '删除').click()
  const remove = other.locator('dialog[open]')
  await remove.getByLabel('删除原因', { exact: true }).fill('撤销最后一页')
  const receipt = await read(other, adjustments + '/detail', () => button(remove, '确认删除').click())
  assert.equal(receipt.eventKey, row.eventKey)
  const drawer = p.locator('.adjustment-history')
  const pages = []
  p.on('request', req => {
    const url = new URL(req.url())
    if (url.pathname === adjustments) pages.push(url.searchParams.get('pageNum'))
  })
  const history = await read(p, historyPath, () => button(drawer, '刷新并核对').click())
  assert.deepEqual(pages, ['2', '1'])
  assert.equal(history.items[0].changeId, receipt.changeId)
  assert.equal(history.items[0].beforeValue.evidenceRef, row.evidenceRef)
  assert.match(await drawer.locator('h3').innerText(), /验收甲.*e2eself/)
  const removed = drawer.locator('li').filter({ hasText: '撤销最后一页' })
  assert.ok((await removed.innerText()).includes(row.evidenceRef))
  assert.equal(await removed.locator('.impact p').filter({ hasText: '（0 分）' }).count(), 2)
  await button(drawer, '关闭').click()
  assert.equal(await p.locator('.monthly-table tbody tr').count(), 10)
  console.log('PASS T091 last-page deletion returns to page 1 and locates original event')
}

async function expandedHistory(browser) {
  assert.equal(process.env.PRD_DB_NAME, 'prdmanage_review_e2e7')
  await teamSizes(browser)
  const context = await browser.newContext({ baseURL: base, viewport: { width: 1440, height: 960 } })
  await context.route('**/*', route => new URL(route.request().url()).origin === base ? route.continue() : route.abort())
  const p = await openSupport(context)
  const shared = await searchText(p, 'ADJ-SHARED')
  for (const no of ['adjust1', 'adjust2']) assert.ok(shared.page.items.some(r =>
    r.displayName === '同名组长' && r.userNo === no && r.sourceType === 'COM04'))
  const anchor = 'T087-filter-' + Date.now()
  await setShared(p, 1, anchor)
  assert.equal((await searchText(p, anchor)).page.total, 1)
  const { receipt, list } = await setShared(p, 0, 'T087免扣', true)
  assert.equal(list.page.total, 0)
  const other = await openSupport(context)
  await searchText(other, 'ADJ-SHARED')
  for (let i = 0; i < 11; i++) await setShared(other, i % 2 ? 0 : 1, 'T087后续-' + i)
  const [history, req] = await Promise.all([
    result(p, adjustments + '/history'), p.waitForRequest(r => new URL(r.url()).pathname === adjustments),
    button(p, '刷新并定位本次保存').click(),
  ])
  const params = new URL(req.url()).searchParams
  assert.equal(params.get('userId'), null)
  assert.equal(params.get('q'), anchor)
  assert.equal(history.pageNum, 2)
  const drawer = p.locator('.adjustment-history')
  const heading = await drawer.locator('h3').innerText()
  assert.match(heading, /同名组长.*adjust1/)
  assert.ok(heading.includes(receipt.changeId))
  const item = drawer.locator('li').filter({ hasText: '本次保存' })
  assert.match(await item.innerText(), /COM04.*ADJ-SHARED/)
  assert.match(await item.innerText(), /扣 1 分.*扣 0 分/)
  assert.equal(await item.locator('.impact p').filter({ hasText: '（+1 分）' }).count(), 2)
  console.log('PASS T087 unfiltered shared task, same names, receipt page 2')
  const historyPath = adjustments + '/history'
  const refreshHistory = async () => {
    await drawer.getByRole('alert').filter({ hasText: '月表已更新' }).waitFor()
    assert.equal(await drawer.locator('li').count(), 0)
    return read(p, historyPath, () => button(drawer, '刷新并核对').click())
  }
  await setShared(other, 0, '回执再次刷新')
  // A second publication overtakes the list reload, before history can be reauthorized.
  let unblockList
  const listGate = new Promise(resolve => { unblockList = resolve })
  let listReady
  const listHeld = new Promise(resolve => { listReady = resolve })
  await p.route('**/adjustments?*', async route => {
    const response = await route.fetch()
    listReady()
    await listGate
    await route.fulfill({ response }).catch(() => {}) // superseded
  }, { times: 1 })
  const writes = []
  p.on('request', r => { if (r.method() === 'POST' && r.url().endsWith('/changes')) writes.push(r.url()) })
  await button(drawer, '刷新并核对').click()
  await listHeld
  const latest = result(p, adjustments)
  const historyRequest = p.waitForRequest(r => new URL(r.url()).pathname === historyPath)
  const updated = result(p, historyPath)
  const { receipt: newer } = await setShared(other, 1, 'T091连续通知')
  assert.equal((await latest).revision, newer.revision)
  unblockList()
  const [focusRequest, focused] = await Promise.all([historyRequest, updated])
  const focusParams = new URL(focusRequest.url()).searchParams
  assert.equal(focusParams.get('revision'), newer.revision)
  assert.equal(focusParams.get('changeId'), receipt.changeId)
  assert.equal(focused.pageNum, 2)
  assert.ok(focused.items.some(row => row.changeId === receipt.changeId))
  assert.match(await drawer.locator('h3').innerText(), /同名组长.*adjust1/)
  assert.match(await item.innerText(), /扣 1 分.*扣 0 分/)
  assert.equal(await item.locator('.impact p').filter({ hasText: '（+1 分）' }).count(), 2)
  assert.equal(await p.locator('.list-filters input[maxlength="120"]').last().inputValue(), anchor)
  console.log('PASS T091 overlapping list refresh preserves filtered receipt')
  await button(drawer, '关闭').click()
  await searchText(p, 'ADJ-SHARED')
  // Hold an actual old response until a second tab has committed a new revision.
  let release
  const gate = new Promise(resolve => { release = resolve })
  let ready
  const captured = new Promise(resolve => { ready = resolve })
  await p.route('**/adjustments/history?*', async route => {
    const response = await route.fetch()
    ready()
    await gate
    await route.fulfill({ response }).catch(() => {}) // aborted when invalidated
  }, { times: 1 })
  await button(sharedRow(p), '历史').click()
  await captured
  await setShared(other, 0, '新版行历史')
  await drawer.getByRole('alert').waitFor()
  release()
  await p.route('**/adjustments?*', route => route.fulfill({ status: 503,
    json: { code: 'UNAVAILABLE', message: '清单暂不可用' } }), { times: 1 })
  await button(drawer, '刷新并核对').click()
  const current = await read(p, historyPath, () => button(p, '重试').click())
  assert.equal(current.items[0].description, '新版行历史')
  assert.ok(current.items.every(row => row.sourceType === 'COM04' && row.userId === '993001'))
  await drawer.getByText('新版行历史', { exact: true }).waitFor()
  assert.equal(writes.length, 0)
  console.log('PASS T091 list retry restores row history without replaying writes')
  await setShared(other, 1, '权限复核')
  await p.route('**/adjustments?*', route => route.fulfill({ status: 403,
    json: { code: 'FORBIDDEN', message: '权限已收回' } }), { times: 1 })
  await button(drawer, '刷新并核对').click()
  await button(p, '重试').waitFor()
  await read(p, adjustments, () => button(p, '重试').click())
  await sharedRow(p).waitFor()
  assert.equal(await drawer.count(), 0)
  assert.equal(writes.length, 0)
  console.log('PASS T091 denied list cancels pending history')

  const code = 'T088-' + Date.now()
  await prepareManual(p, code)
  await button(p, '新增').click()
  const dialog = p.locator('dialog[open]')
  await dialog.getByLabel('依据编号', { exact: true }).fill(code)
  await dialog.getByLabel('事项说明', { exact: true }).fill('临时登记')
  await read(p, adjustments + '/detail', () => button(dialog, '保存调整').click())
  await button(dialog, '关闭').click()
  await button(p.locator('.monthly-table tbody tr').filter({ hasText: code }), '删除').click()
  await dialog.getByLabel('删除原因', { exact: true }).fill('T088已撤销')
  const removed = await read(p, adjustments + '/detail', () => button(dialog, '确认删除').click())
  await read(p, historyPath, () => button(dialog, '调整历史').click())
  await setShared(other, 0, '删除后刷新')
  const deleted = await refreshHistory()
  assert.equal(deleted.items[0].eventKey, removed.eventKey)
  assert.equal(deleted.items[0].description, 'T088已撤销')
  // A denied re-read must leave no prior evidence or employee heading.
  await setShared(other, 1, '撤权后刷新')
  await drawer.getByRole('alert').waitFor()
  await p.route('**/adjustments/history?*', route => route.fulfill({ status: 404,
    json: { code: 'REVIEW_NOT_FOUND', message: '记录不存在或不可查看。' } }), { times: 1 })
  await button(drawer, '刷新并核对').click()
  await drawer.getByText('记录不存在或不可查看。').waitFor()
  assert.equal(await drawer.locator('h3, li').count(), 0)
  await button(drawer, '关闭').click()
  await lastPageHistory(p, other)
  assert.deepEqual(errors, [])
  console.log('PASS T088 receipt, delayed row, removed event and denied re-read')
  await context.close()
}

async function main() {
  assert.ok(process.env.PRD_DEMO_CRED)
  const browser = await chromium.launch({
    channel: 'msedge', headless: true, args: ['--disable-background-networking', '--no-first-run', '--no-default-browser-check'],
  })
  try {
    if (process.env.PRD_ADJUSTMENT_HISTORY_IT === 'true') await expandedHistory(browser)
    else await run(browser)
  } finally { await browser.close() }
}
main().catch(error => { console.error(error); process.exitCode = 1 })
