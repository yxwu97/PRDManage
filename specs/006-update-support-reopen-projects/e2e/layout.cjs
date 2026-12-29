// T085. Run after readonly.cjs in the disposable 006 environment. No OA calls.
const {assert, login, signIn, withBrowser} = require('./client.cjs')
const tabs = {COM04:'工作任务', SER01:'售前支持', BSAL05:'施工申请', BSCM04:'运维支持', SER02:'售后支持'}
const isolate = /^http:\/\/127\.0\.0\.1:25137\/api\//

// Measure the rendered controls, including the right edge of each wrapped pager line.
function measure(row) {
  const cell = selector => {
    const td = row.querySelector(selector)
    const link = td.querySelector('.text-button')
    const range = document.createRange()
    range.selectNodeContents(link)
    return {
      width:td.offsetWidth, cap:parseFloat(getComputedStyle(td).maxWidth),
      lines:new Set([...range.getClientRects()].map(rect=>Math.round(rect.top))).size,
      overflow:Math.max(0, link.scrollWidth-link.clientWidth, td.scrollWidth-td.clientWidth),
    }
  }
  const section = row.closest('.table-surface')
  const footer = section.querySelector('.list-pager')
  const right = footer.getBoundingClientRect().right-parseFloat(getComputedStyle(footer).paddingRight)
  const lines = new Map()
  for (const child of footer.children) {
    const box = child.getBoundingClientRect()
    const center = Math.round((box.top + box.bottom) / 2)
    lines.set(center, Math.max(lines.get(center) || 0, box.right))
  }
  return {
    title:cell('.table-title'), project:cell('.table-name'),
    pagerGaps:[...lines.values()].map(edge=>Math.round(right-edge)),
    last:section.lastElementChild === footer,
  }
}

async function main() {
  const viewer = await signIn('e2eview')
  const limited = await viewer('/auth/me')
  assert.equal(limited.systemAdmin, false)
  await viewer('/oa-sync/runs/latest', undefined, [403,404])
  await withBrowser(async browser=>{
    const page = await login(browser)
    const sourceIds = new Map()
    let viewOnly = false, latest = 0, writes = 0
    // Constrain only the available width. Do not override wrapping or alignment rules.
    await page.setViewportSize({width:960,height:900})
    await page.route(isolate, async route=>{
      const request = route.request()
      const {pathname,searchParams} = new URL(request.url())
      if (request.method() !== 'GET') {
        if (pathname.startsWith('/api/oa-sync')) writes++
        return route.abort()
      }
      if (pathname === '/api/oa-sync/runs/latest') latest++
      const list = ['/api/presales-supports','/api/technical-support/operations'].includes(pathname)
      const source = /^\/api\/presales-supports\/\d+\/oa-source$/.test(pathname)
      if (!list && !source && !(viewOnly && pathname === '/api/auth/me')) return route.continue()
      const response = await route.fetch({maxRedirects:0})
      const json = await response.json()
      if (!response.ok()) return route.fulfill({response})
      const type = pathname.endsWith('/operations') ? 'BSCM04' : searchParams.get('workflowType') || 'SER01'
      // Browser-only display fixtures. Keep the original object identities and real API envelope.
      if (list) {
        const row = json.data.items.find(item=>item.hasOaSource)
        if (row) {
          sourceIds.set(type,row.id)
          row.title = type+'长标题'+('OA006'.repeat(25))
          row.integrationProjectName = '关联名称'+('验收'.repeat(42))
          row.integrationProjectId ||= '996001'
          if (type === 'SER01' || type === 'SER02') row.expectedCompletionDate = null
        }
      } else if (source) {
        json.data.expectedState = type === 'SER01' ? 'CLEARED' : 'INVALID'
        json.data.expectedDate = null
      } else json.data = limited
      return route.fulfill({response,json})
    })
    const button = name=>page.getByRole('button',{name,exact:true})
    await page.goto('/presales-supports?tab=SER02')
    const nav = page.locator('.support-tabs a')
    await nav.first().waitFor()
    assert.deepEqual(await nav.allTextContents(),Object.values(tabs))
    await page.addStyleTag({content:'.table-surface {width:240px;max-width:100%;}'})
    for (const [type,label] of Object.entries(tabs)) {
      await page.locator('.support-tabs').getByRole('link',{name:label,exact:true}).click()
      await page.getByRole('heading',{name:label+'清单',exact:true}).waitFor()
      const row = page.locator('tbody tr').filter({hasText:type+'长标题'})
      await row.waitFor()
      assert.equal(await page.locator('.support-tabs .chosen').innerText(),label)
      const report = await row.evaluate(measure)
      console.log(type,JSON.stringify(report))
      for (const item of [report.project,report.title]) {
        assert.ok(item.width<=item.cap+1 && item.cap<=360 && item.lines>1 && item.overflow<=1)
      }
      assert.ok(report.last && report.pagerGaps.length===2 && report.pagerGaps.every(n=>Math.abs(n)<=1))
      if (type === 'SER01' || type === 'SER02') assert.equal(await row.locator('.table-date').nth(1).innerText(),'—')
    }
    for (const [type,text] of [['SER01','OA 已清空预计完成日期'],['SER02','OA 日期无效或存在冲突，暂无可信日期']]) {
      await page.goto('/presales-supports/'+sourceIds.get(type)+'?workflowType='+type)
      await button('OA 来源').click()
      await page.getByText(text,{exact:true}).waitFor()
      console.log(type,text)
    }
    await page.goto('/presales-supports?tab=BSCM04')
    const read = button('查看最新结果')
    await read.waitFor()
    const [result] = await Promise.all([
      page.waitForResponse(r=>new URL(r.url()).pathname==='/api/oa-sync/runs/latest'),
      read.evaluate(el=>{ el.click(); el.click() }),
    ])
    assert.ok(result.ok())
    await button('关闭弹窗').click()
    assert.equal(latest,1)
    // Replay the limited account's real /me projection only in this page, then refresh.
    viewOnly = true
    await page.reload()
    await page.getByRole('heading',{name:'运维支持清单',exact:true}).waitFor()
    assert.equal(await read.count(),0)
    assert.equal(await button('同步').count(),0)
    assert.equal(writes,0)
    console.log('BSCM04 latest GET',latest,'OA writes',writes,'limited refresh OK')
  })
}
main().catch(error=>{console.error(error.message);process.exitCode=1})
