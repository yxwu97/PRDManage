// T075. Only navigation and sign-in are scripted. The operator performs every search, write and readback.
const { chromium } = require('playwright')
const assert = require('node:assert/strict')
const base = 'http://127.0.0.1:25137'
const adjustments = '/api/performance/reviews/2026-11/adjustments'
const rounds = ['01', '02', '02', '01', '02', '01', '01', '02', '01', '01']
const restore = new Set([2, 3, 6, 7, 9])
async function run() {
  assert.equal(process.env.PRD_DB_NAME, 'prdmanage_review_e2e7')
  assert.ok(process.env.PRD_DEMO_CRED)
  const browser = await chromium.launch({ channel: 'msedge', headless: false, args: ['--start-maximized'] })
  const context = await browser.newContext({ baseURL: base, viewport: null })
  await context.route('**/*', r => new URL(r.request().url()).origin === base ? r.continue() : r.abort())
  const page = await context.newPage()
  await page.goto('/login')
  await page.locator('[name=username]').fill('e2eadmin')
  await page.locator('[name=password]').fill(process.env.PRD_DEMO_CRED)
  const login = page.waitForResponse(r => r.url() === base + '/api/auth/login')
  await page.getByRole('button', { name: '登录', exact: true }).click()
  assert.equal((await (await login).json()).data.user.id, '991000')
  await page.locator('.nav-link[href="/performance-adjustments"]').click()
  const month = page.locator('.list-filters input[type=month]')
  await month.fill('2026-11')
  const ready = page.waitForResponse(r => r.url().startsWith(base + adjustments + '?') &&
    new URL(r.url()).searchParams.get('indicator') === 'SUPPORT')
  await page.locator('#adjustment-indicator').selectOption('SUPPORT')
  const rows = (await (await ready).json()).data.page.items.filter(r => r.userNo === 'e2eself')
  assert.deepEqual(rows.map(r => r.businessNo).sort(), ['DEMO-01', 'DEMO-02'])
  assert.ok(rows.every(r => r.originalDeduction > 0 && r.effectiveDeduction === r.originalDeduction))
  const guide = await context.newPage()
  const results = []
  let started, target, op, receipt, detail, searched, opened
  page.on('response', async response => {
    if (!started || !response.ok() || !response.url().startsWith(base + adjustments)) return
    const attempt = started
    const url = new URL(response.url())
    const data = (await response.json().catch(() => ({}))).data
    if (!data || attempt !== started) return
    if (url.pathname === adjustments && url.searchParams.get('userId') === '991001' &&
        url.searchParams.get('q')?.trim().toUpperCase() === target) searched = true
    if (url.pathname === adjustments + '/changes' && data.userId === '991001' &&
        response.request().postDataJSON().operation === op && opened) receipt = data
    if (url.pathname !== adjustments + '/detail' || data.businessNo !== target ||
        data.userId !== '991001' || data.userNo !== 'e2eself') return
    if (!receipt) opened = true
    if (receipt && data.changeId === receipt.changeId && data.inputId === receipt.locator.inputId) {
      detail = data
      // Bring back the instructions only after the operator closes the saved detail.
      await page.locator('dialog[open]').first().waitFor({ state: 'hidden', timeout: 0 }).catch(() => {})
      if (started === attempt && !guide.isClosed()) await guide.bringToFront().catch(() => {})
    }
  })
  await guide.exposeFunction('begin', async () => {
    if (started || results.length >= 10) return
    target = 'DEMO-' + rounds[results.length]
    op = restore.has(results.length) ? 'RESTORE' : 'SET'
    receipt = detail = null
    searched = opened = false
    started = performance.now()
    await page.bringToFront()
  })
  await guide.exposeFunction('record', (original, actual) => {
    if (!started || !receipt || !detail || detail.changeId !== receipt.changeId)
      return '尚未读到目标单据的保存结果，请回到清单核对后再提交。'
    const ms = Math.round(performance.now() - started)
    // SC-005 allows identifying a visible row by employee number and business number.
    // Record explicit filter use separately from correctness of the operator's readback.
    const correct = original === detail.originalDeduction && actual === detail.effectiveDeduction
    const changed = detail.effectiveDeduction === (op === 'RESTORE' ? detail.originalDeduction : 0)
    const round = { n: results.length + 1, target, op, revision: receipt.revision, ms, original, actual,
      searched, opened, changed, correct, passed: opened && changed && correct && ms <= 60000 }
    started = 0
    results.push(round)
    console.log(JSON.stringify(round))
    if (results.length === 10) console.log('FINISHED', results.filter(r => r.passed).length)
    return round
  })
  await guide.setContent(`<!doctype html><html lang="zh-CN"><meta charset="utf-8"><title>绩效调整计时 · 隔离样本</title>
  <style>body{font:17px/1.65 "Microsoft YaHei",sans-serif;background:#f2f5fa;color:#19304d}main{background:white;max-width:760px;margin:6vh auto;padding:30px 40px;border-radius:16px}h1{font-size:26px}h2{font-size:21px;color:#135ba4}button,input{font:inherit;padding:7px 14px;border-radius:6px;border:1px solid #a2b6d3}button{background:#165bb0;color:white;cursor:pointer}input{width:88px;margin:6px}#notice{color:#a74107}small{color:#5a6a83}#steps{padding-left:22px}</style>
  <main><small>隔离数据　·　2026 年 11 月　·　仅供真人验收</small><h1>绩效调整计时</h1><h2 id="task"></h2>
  <ol id="steps"><li>先看清本轮单号和操作，再点「开始本轮」。系统会切换到清单。</li>
  <li>按工号 e2eself（验收甲）和本轮单号找到目标行。可用员工、关键词筛选查询。</li>
  <li>按本轮要求修改扣分或恢复规则值。调整说明可填“验收”，保存后查看规则原扣和实际扣分。</li>
  <li>口头复述这两个数字，关闭详情后将自动返回本页。若未切换，按 Ctrl+Tab 返回。输入两个数字，点「已复述，提交」才完成一轮。共 10 轮。</li></ol>
  <button id="start">开始本轮</button><form id="entry" hidden>规则原扣<input required type="number" step="0.01" min="0" id="original"> 实际扣分<input required type="number" step="0.01" min="0" id="actual"><button>已复述，提交</button></form>
  <p id="notice"></p><p id="log"></p><small>以 10 轮中至少 9 轮在 60 秒内完成且正确为通过。仅记录提交结果，不录音。</small></main>
  <script>
  const rounds=${JSON.stringify(rounds)}, restore=${JSON.stringify([...restore])}
  let i=0, ok=0
  function show(){task.textContent=i===10?'已完成 10 轮，通过 '+ok+' 轮。请回到聊天告知完成。':'第 '+(i+1)+' / 10 轮　DEMO-'+rounds[i]+'　'+(restore.includes(i)?'恢复规则值':'修改扣分，最终扣分填 0')}
  show()
  start.onclick=async()=>{start.hidden=true;entry.hidden=false;notice.textContent='计时中，请在另一页操作后回到这里填分。';await window.begin()}
  entry.onsubmit=async e=>{e.preventDefault();const result=await window.record(original.valueAsNumber,actual.valueAsNumber)
    if(typeof result==='string'){notice.textContent=result;return}
    i=result.n;if(result.passed)ok++
    notice.textContent='已提交 '+i+' / 10 轮，上轮 '+(result.ms/1000)+' 秒，'+(result.passed?'通过':!result.changed?'调整结果与要求不一致':!result.correct?'复述不符':'超时')
    entry.reset();entry.hidden=true;start.hidden=i===10;show()
  }
  </script></html>`)
  await guide.bringToFront()
  console.log('READY')
  await guide.waitForEvent('close', { timeout: 0 })
  await browser.close()
}
run().catch(error => {console.error(error.message); process.exitCode=1})
