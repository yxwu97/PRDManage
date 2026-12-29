// T033/T039. Only for the isolated December 2026 matrix + leader-access.sql.
// Each synthetic leader signs into a new context and reads their own two lines.
// Capture the page's API responses to avoid a second identity or admin token.
const assert = require('node:assert/strict')
const { login, withBrowser } = require('../../006-update-support-reopen-projects/e2e/client.cjs')
const month = '2026-12'
const root = '/performance/reviews'
const button = (page, name) => page.getByRole('button', { name, exact: true })
const indicators = { SUPPORT: '技术支持', RD: '产品研发' }

// These IDs follow the assignment sequence in the 006 matrix, not the response.
function participants(id, support) {
  const people = new Set([id, support ? '991001' : '991002'])
  for (let n = 1; n <= 165; n++) {
    if ((n <= 3 || n % 2 === 0) === support) people.add(String(994000 + n))
  }
  return people
}

async function read(page, path, action) {
  const [response] = await Promise.all([
    page.waitForResponse(r => r.request().method() === 'GET' && new URL(r.url()).pathname === '/api' + path),
    action()
  ])
  assert.equal(response.status(), 200, 'Unexpected read status for ' + path.split('/').at(-1))
  return (await response.json()).data
}

async function checkLine(page, sheet, key, scope, expected) {
  const limited = scope === 'sources' || scope === key
  const evidence = await read(page, root + '/' + month + '/users/' + sheet.userId + '/lines/' + key,
    () => button(page, indicators[key] + '计分依据').click())
  assert.equal(evidence.revision, sheet.revision)
  assert.equal(evidence.periodVersion, sheet.periodVersion)
  assert.equal(evidence.visibility, limited ? 'LIMITED' : 'FULL')
  const drawer = page.locator('dialog.evidence')
  await drawer.locator('.published-revision').waitFor()
  assert.ok((await drawer.locator('.published-revision').innerText()).includes(month + ' · 月表版本 ' + sheet.revision))
  const line = sheet.lines.find(item => item.indicator === key)
  assert.ok(line)
  assert.equal(line.score, evidence.score)
  assert.equal(sheet.scores[key], evidence.score)
  const summary = ['base', 'bonus', 'deduction', 'score']
  if (limited) {
    for (const field of summary) assert.equal(evidence[field], null)
    assert.equal(sheet.total, null)
    assert.equal(line.actual, null)
    await drawer.getByText('部分依据受限', { exact: false }).waitFor()
  } else {
    for (const field of summary) assert.ok(Number.isFinite(evidence[field]), field)
  }
  let result
  if (limited || scope === 'performance') {
    assert.equal(evidence.average, null)
    assert.equal(await drawer.locator('.participants').count(), 0)
    if (!limited) {
      assert.equal(sheet.memberCount ?? null, null)
      await drawer.getByText('参与人员明细受限', { exact: false }).waitFor()
    }
    result = limited ? 'LIMITED:summary-hidden' : 'FULL:average-hidden'
  } else {
    const avg = evidence.average
    assert.ok(avg)
    assert.equal(avg.count, expected.size)
    assert.equal(avg.participants.length, expected.size)
    assert.deepEqual(new Set(avg.participants.map(p => p.userId)), expected)
    assert.equal(avg.personalScore, avg.participants.find(p => p.userId === sheet.userId).personalScore)
    assert.ok(avg.participants.every(p => Number.isInteger(p.personalScore)))
    const sum = avg.participants.reduce((s, p) => s + p.personalScore, 0)
    assert.equal(evidence.score, Math.floor(sum / avg.count))
    await drawer.locator('.participants summary').click()
    const entries = drawer.locator('.participants li')
    assert.equal(await entries.count(), expected.size)
    assert.equal(await entries.filter({ hasText: sheet.displayName + '（本人）' }).count(), 1)
    assert.deepEqual(await entries.locator('strong').allTextContents(), avg.participants.map(p => String(p.personalScore)))
    await drawer.getByText('个人分合计 ' + sum + ' ÷ ' + avg.count + ' 人，向下取整后组长得分 ' + evidence.score).waitFor()
    result = 'FULL:' + sum + '/' + avg.count + '=' + evidence.score
  }
  await button(drawer, '关闭').click()
  await drawer.waitFor({state:'detached'})
  return key + '=' + result
}

async function main() {
  assert.equal(process.env.PRD_DB_NAME, 'prdmanage_review_e2e7')
  assert.equal(process.env.PRD_DB_PORT, '23437')
  assert.equal(process.env.PRD_OA_SCHEDULER_ENABLED, 'false')
  assert.ok(process.env.PRD_DEMO_CRED)
  const scopes = ['all', 'all', 'performance', 'performance', 'sources', 'sources', 'SUPPORT', 'RD']
  let revision
  await withBrowser(async browser => {
    for (const [index, scope] of scopes.entries()) {
      const n = index + 1
      const id = String(995700 + n)
      const role = n % 2 ? 'SUPPORT_LEAD' : 'RD_LEAD'
      const page = await login(browser, 'lead007-' + n)
      try {
        page.setDefaultTimeout(20000)
        await page.route('**/api/**', route => route.request().method() === 'GET' ? route.fallback() : route.abort())
        const me = await read(page, '/auth/me', () => page.goto(root))
        assert.equal(String(me.id), id)
        assert.equal(me.systemAdmin, false)
        await page.locator('.published-revision').first().waitFor()
        await page.locator('input[type=search][placeholder="输入姓名或编号"]').fill(me.displayName)
        await button(page, '查询').click()
        const sheet = await read(page, root + '/' + month + '/users/' + id, () => button(page, me.displayName).click())
        assert.equal(sheet.userId, id)
        assert.equal(sheet.roleCode, role)
        assert.equal(sheet.ruleVersion, '3')
        assert.ok(sheet.revision)
        revision ??= sheet.revision
        assert.equal(sheet.revision, revision)
        const results = []
        for (const key of Object.keys(indicators)) {
          results.push(await checkLine(page, sheet, key, scope, participants(id, role === 'SUPPORT_LEAD')))
        }
        console.log('PASS self', role, month, 'revision', revision, 'scope', scope, ...results)
      } finally {
        await page.context().close()
      }
    }
  })
  console.log('PASS T033/T039 8 isolated leader sessions, 16 same-revision API and UI checks')
}

main().catch(error => { console.error(error.stack); process.exitCode = 1 })
