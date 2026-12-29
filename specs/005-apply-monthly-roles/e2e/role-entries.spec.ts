// Run with Node 22.12+ and Playwright against the isolated 005 browser fixture only.
const { chromium } = require('playwright')
const assert = require('node:assert/strict')
const userId = '994159'
const account = 'live159'
const name = '核算样本159'
const roles = { SUPPORT_MEMBER: '支持组员', SUPPORT_LEAD: '支持组长', RD_MEMBER: '研发组员', RD_LEAD: '研发组长' }
const endpoint = '/api/performance/review-roles/members'
const button = (p, label) => p.getByRole('button', { name: label, exact: true })
const row = p => p.locator('section.review-members tbody tr').filter({ has: p.getByLabel(name + ' 绩效角色', { exact: true }) })

async function openRole(p) {
  await p.locator('.nav-link[href="/system/roles"]').click()
  await button(p, '绩效角色').click()
  await button(p.locator('tr').filter({ hasText: '支持组员' }), '详情与成员').click()
  await p.getByLabel('姓名或编号').fill(account)
  await p.getByLabel('成员范围').selectOption({ label: '全部人员' })
  await row(p).waitFor()
}
async function openUser(p) {
  await p.locator('.nav-link[href="/system/users"]').click()
  await p.getByPlaceholder('输入姓名或账号').fill(account)
  await p.getByPlaceholder('输入姓名或账号').press('Enter')
  await p.locator('.users-table tbody tr').filter({ hasText: account }).getByRole('link', { name: '详情', exact: true }).click()
  await row(p).waitFor()
}

async function refreshed(p, click) {
  const [response] = await Promise.all([
    p.waitForResponse(r => new URL(r.url()).pathname === endpoint && r.request().method() === 'GET'),
    click(),
  ])
  assert.equal(response.status(), 200)
  const page = (await response.json()).data
  assert.equal(Number(page.total), 1)
  const result = page.items[0]
  assert.equal(result.userId, userId)
  assert.equal(result.mode, 'CURRENT')
  await row(p).waitFor()
  return result
}

async function run() {
  assert.equal(process.env.PRD_DB_NAME, 'prdmanage_review_e2e7')
  assert.equal(process.env.PRD_DB_PORT, '23437')
  assert.equal(process.env.PRD_REDIS_PORT, '26437')
  assert.ok(process.env.PRD_DEMO_CRED)
  const browser = await chromium.launch({channel:'msedge', headless:true})
  try {
    const ctx = await browser.newContext({baseURL:'http://127.0.0.1:25137'})
    const p = await ctx.newPage()
    p.setDefaultTimeout(15000)
    const errors = []
    p.on('pageerror', err => errors.push(err.name))
    p.on('request', req => {
      if (/\/(calculate|freeze)$/.test(new URL(req.url()).pathname)) errors.push('unexpected lifecycle action')
    })
    await p.goto('/login')
    await p.locator('[name=username]').fill('e2eadmin')
    await p.locator('[name=password]').fill(process.env.PRD_DEMO_CRED)
    await button(p,'登录').click()
    for (const [entry,other] of [[openRole,openUser],[openUser,openRole]]) {
      for (const code of [...Object.keys(roles),null]) {
        await entry(p)
        const label = roles[code] ?? '未分配'
        await row(p).locator('select').selectOption({ label })
        const posted = p.waitForResponse(r => new URL(r.url()).pathname === endpoint && r.request().method() === 'POST')
        const actual = await refreshed(p, () => button(p,'保存绩效角色').click())
        const response = await posted
        assert.equal(response.status(),200)
        const body = response.request().postDataJSON()
        assert.equal(body.changes.length,1)
        assert.equal(body.changes[0].roleCode,code)
        assert.equal(body.editContext.effectiveMonth,actual.effectiveMonth)
        assert.equal(actual.roleCode,code)
        assert.equal((await response.json()).data[0].version,actual.version)
        await other(p)
        const checked = await refreshed(p, () => button(p,'放弃修改并刷新').click())
        assert.deepEqual(checked,actual)
        assert.equal((await row(p).locator('td').nth(1).innerText()).trim(),label)
        await button(row(p), '变更记录').click()
        const newest = p.locator('.review-history tbody tr').first()
        await newest.waitFor()
        assert.ok((await newest.innerText()).includes(actual.effectiveMonth))
        console.log(entry.name,code || 'UNASSIGNED',actual.effectiveMonth,actual.version,'PASS')
        // Return to a neutral page to avoid reusing one entry on the next iteration.
        await p.locator('.nav-link[href="/system/departments"]').click()
      }
    }
    assert.deepEqual(errors,[])
  } finally { await browser.close() }
}
run().catch(err=>{console.error(err);process.exitCode=1})
