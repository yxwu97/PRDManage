// Node + Playwright. Use the isolated, unedited 005 December 29 fixture with the real scheduler.
const { chromium } = require('playwright')
const { randomUUID } = require('node:crypto')
const assert = require('node:assert/strict')
const base = '/api/performance/reviews'
const month = base + '/2026-12'
const members = '/api/performance/review-roles/members'
const transfer = '991001'
const missing = '994161'
const jobs = Array.from({length:170}, (_, i) => 'LIVE-' + String(i+1).padStart(3,'0'))

// Independent fixture model. A lead owns their own work and the work of members, never another lead's work.
function expected(role, assigned, management, standard) {
  const roster = {
    [transfer]:role, '991002':'RD_MEMBER', '993001':'SUPPORT_LEAD', '993005':'SUPPORT_LEAD',
    '993002':'RD_LEAD', '993006':'RD_LEAD', [missing]:assigned ? 'SUPPORT_MEMBER' : null,
    '993003':'SUPPORT_MEMBER', '994002':'SUPPORT_MEMBER',
  }
  return Object.keys(roster).filter(id => !['993003','994002'].includes(id)).map(id => {
    const code = roster[id]
    if (!code) return { id, code, scores:{}, total:null }
    const lead = code.endsWith('_LEAD')
    const support = code.startsWith('SUPPORT')
    const owns = owner => id === owner || lead && roster[owner] === code.replace('_LEAD','_MEMBER')
    const tasks = new Set(owns(transfer) ? jobs : [])
    if (owns('993003')) tasks.add('LIVE-002')
    const rd = [owns('991002') && 'LIVE-RD', owns('994002') && 'LIVE-DAY'].filter(Boolean)
    const bases = { SUPPORT:support ? 50 : 20, RD:support ? 20 : 50 }
    const deductions = { SUPPORT:tasks.has('LIVE-001') ? 1 : 0, RD:rd.includes('LIVE-RD') ? 0.5 : 0 }
    const scores = {
      SUPPORT:bases.SUPPORT + (tasks.size ? 5 : 0) - deductions.SUPPORT,
      RD:bases.RD - deductions.RD, STANDARD:lead ? 10 : 15, TRAINING:5, CUSTOMER:10, PROPOSAL:0,
    }
    const event = id === transfer && management
    const violation = id === transfer && standard
    if (violation) scores.STANDARD -= 3
    if (lead) scores.MANAGEMENT = event ? 3 : 5
    return { id, code, scores, total:Object.values(scores).reduce((sum,n)=>sum+n,0),
      tasks:{SUPPORT:[...tasks],RD:rd.sort()}, bases, deductions, event, violation, lead }
  })
}

async function latest(api, previous = 0) {
  const end = Date.now()+60000
  let status
  do {
    status = await api(month+'/refresh-status')
    assert.equal(status.serverMonth,'2026-12')
    if (!status.roleRefreshPending && status.live?.state === 'CURRENT' && Number(status.revision)>previous) return status
    await new Promise(resolve=>setTimeout(resolve,500))
  } while (Date.now()<end)
  throw new Error('Scheduler timeout: '+JSON.stringify([status.live,status.revision,status.roleRefreshPending]))
}
async function assign(api, before, id, from, roleCode) {
  const { items } = await api(members+'?userId='+id)
  assert.equal(items.length,1)
  const { mode, effectiveMonth, cutoverVersion, version } = items[0]
  assert.deepEqual([mode,effectiveMonth,items[0].roleCode],['CURRENT','2026-12',from])
  const result = await api(members,{ requestId:randomUUID(),editContext:{mode,effectiveMonth,cutoverVersion},
    changes:[{userId:id,roleCode,version}] })
  assert.equal(result[0].roleCode,roleCode)
  return latest(api,Number(before.revision))
}
function consistent(data, status) {
  assert.deepEqual([data.revision,data.periodVersion,data.roleRefreshPending],[status.revision,status.periodVersion,false])
  assert.equal(data.cutoffDate,'2026-12-29')
}
async function pages(api, url, status) {
  const read = n => api(url+'&pageSize=100&pageNum='+n)
  const first = await read(1)
  consistent(first,status)
  const items = [...first.page.items]
  for (let n=2;items.length<first.page.total;n++) {
    const next = await read(n)
    consistent(next,status)
    assert.ok(next.page.items.length)
    items.push(...next.page.items)
  }
  assert.equal(items.length,first.page.total)
  return { ...first, items }
}
function checkRow(row, model, where) {
  assert.ok(row,where)
  assert.equal(row.roleCode,model.code,where)
  assert.equal(row.state,model.code ? 'READY' : 'PENDING',where)
  if (!model.code) assert.match(row.reason,/未分配绩效角色/)
  assert.deepEqual(row.scores,model.scores,where)
  assert.equal(row.total,model.total,where)
}
async function compare(api,status,label,models) {
  const { revision, periodVersion } = status
  const list = await pages(api,base+'?month=2026-12',status)
  assert.equal(list.items.length,169)
  for (const model of models) {
    const {id,code,scores} = model
    const key = label+' '+id
    checkRow(list.items.find(row=>row.userId===id),model,key+' list')
    const user = month+'/users/'+id
    const sheet = await api(user+'?revision='+revision)
    consistent(sheet,status)
    checkRow(sheet,model,key+' sheet')
    const adj = await pages(api,month+'/adjustments?userId='+id+'&revision='+revision,status)
    if (!code) {
      assert.equal(sheet.lines.length,0)
      assert.equal(adj.emptyReason,'MISSING_ROLE')
      assert.equal(adj.items.length,0)
      continue
    }
    const deductions = []
    for (const indicator of Object.keys(scores)) {
      const data = await pages(api,user+'/lines/'+indicator+'?revision='+revision+'&periodVersion='+periodVersion,status)
      assert.equal(data.score,scores[indicator],key+' evidence '+indicator)
      const tasks = model.tasks[indicator]
      if (tasks) {
        assert.equal(data.base,model.bases[indicator],key)
        assert.equal(data.deduction,model.deductions[indicator],key)
        const rows = data.items.filter(item=>item.state==='INCLUDED')
        assert.deepEqual(rows.map(item=>item.businessNo).sort(),tasks,key+' group '+indicator)
        for (const item of rows) {
          const amount = item.businessNo==='LIVE-001' ? 1 : item.businessNo==='LIVE-RD' ? 0.5 : 0
          assert.equal(item.effectiveDeduction,amount,key+' '+item.businessNo)
          if (amount) deductions.push([indicator,item.businessNo,amount,amount])
        }
      } else if (indicator==='MANAGEMENT' && model.event) {
        assert.equal(data.base,5)
        assert.equal(data.deduction,2)
        assert.deepEqual(data.items.map(item=>item.eventKey),[model.event])
      } else if (indicator==='STANDARD' && model.violation) {
        assert.equal(data.deduction,3)
        assert.deepEqual(data.items.map(item=>item.eventKey),[model.violation])
      }
    }
    assert.ok(adj.items.every(item=>item.userId===id && item.roleCode===code),key)
    const automatic = adj.items.filter(item=>item.indicator==='SUPPORT'||item.indicator==='RD')
    assert.deepEqual(automatic.map(item=>[item.indicator,item.businessNo,item.originalDeduction,item.effectiveDeduction]).sort(),
      deductions.sort(),key+' adjustments')
    const manual = adj.items.filter(item=>item.indicator==='MANAGEMENT')
    const standards = adj.items.filter(item=>item.indicator==='STANDARD')
    assert.equal(adj.items.length,automatic.length+manual.length+standards.length)
    assert.deepEqual(standards.map(item=>[item.eventKey,item.signedPoints]),
      model.violation ? [[model.violation,-3]] : [],key+' standard')
    assert.deepEqual(manual.map(item=>[item.eventKey,item.scoringMode,item.signedPoints]),
      model.event ? [[model.event,model.lead?'SCORED':'RECORD_ONLY',model.lead?-2:null]] : [],key+' management')
  }
  console.log('SC-003',label,'rev='+revision,'delta=0 duplicates=0',models.map(m=>m.id+'='+m.total).join(','))
}

async function violation(api,status,indicator,eventKey) {
  const {revision,periodVersion} = status
  const {version} = await api(month+'/users/'+transfer+'?revision='+revision)
  const receipt = await api(month+'/adjustments/changes',{
    revision,periodVersion,version,userId:transfer,indicator,
    requestId:randomUUID(),description:'隔离样本核对岗位变化',
    ...(eventKey ? {operation:'REMOVE',eventKey} : {operation:'ADD',
      event:{kind:'VIOLATION',quantity:1,provider:'研发中心',evidenceRef:'ROLE005-'+indicator}}),
  })
  return { status:await latest(api,Number(revision)), key:receipt.locator.eventKey }
}

async function checkDefaultMonth(p,revision) {
  const input = p.locator('input[type=month]')
  const nav = path => p.locator('.nav-link[href="'+path+'"]').click()
  const onList = r => new URL(r.url()).pathname===base
  async function query(action,expectedMonth) {
    const [result] = await Promise.all([p.waitForResponse(onList),action()])
    assert.equal(new URL(result.url()).searchParams.get('month'),expectedMonth)
    assert.equal(result.status(),200)
    assert.equal((await result.json()).data.serverMonth,'2026-12')
    assert.equal(await input.inputValue(),expectedMonth)
  }
  for (const date of ['2027-01-01T00:01:00+08:00','2026-11-30T23:59:00+08:00']) {
    await p.clock.setFixedTime(new Date(date))
    await nav('/performance-adjustments')
    await p.locator('#adjustment-indicator').waitFor()
    await p.locator('tr[data-adjustment-row]').first().waitFor()
    assert.equal(await input.inputValue(),'2026-12')
    await query(()=>nav('/performance/reviews'),'2026-12')
    await p.locator('.published-revision').filter({hasText:'月表版本 '+revision}).waitFor()
    await query(()=>input.fill('2026-11'),'2026-11')
    await query(()=>p.getByRole('button',{name:'查询',exact:true}).click(),'2026-11')
    await query(()=>p.getByRole('button',{name:'重置',exact:true}).click(),'2026-12')
    await p.locator('.published-revision').filter({hasText:'月表版本 '+revision}).waitFor()
    console.log('T080 browser='+date+' default=2026-12 history=2026-11 reset=2026-12 PASS')
  }
}

async function run() {
  assert.equal(process.env.PRD_DB_NAME,'prdmanage_review_e2e7')
  assert.equal(process.env.PRD_DB_PORT,'23437')
  assert.equal(process.env.PRD_REDIS_PORT,'26437')
  assert.ok(process.env.PRD_DEMO_CRED)
  const browser = await chromium.launch({channel:'msedge',headless:true})
  try {
    const ctx = await browser.newContext({baseURL:'http://127.0.0.1:25137',viewport:{width:1280,height:900}})
    const p = await ctx.newPage()
    p.setDefaultTimeout(18000)
    const errors = []
    p.on('pageerror',error=>errors.push(error.name))
    p.on('request',r=>{if (/\/(calculate|freeze)$/.test(new URL(r.url()).pathname)) errors.push('lifecycle action')})
    await p.goto('/login')
    await p.locator('[name=username]').fill('e2eadmin')
    await p.locator('[name=password]').fill(process.env.PRD_DEMO_CRED)
    const [login] = await Promise.all([
      p.waitForResponse(r=>new URL(r.url()).pathname==='/api/auth/login'),
      p.getByRole('button',{name:'登录',exact:true}).click(),
    ])
    assert.equal(login.status(),200)
    const token = (await login.json()).data.accessToken
    const api = async (url,data) => {
      const result = await ctx.request.fetch(url,{method:data?'POST':'GET',data,
        headers:{Authorization:'Bearer '+token},maxRedirects:0})
      const body = await result.json()
      assert.equal(result.status(),200,url+' '+(body.data?.errorCode || ''))
      return body.data
    }
    // Wait for the scheduler without opening the monthly list.
    let status = await latest(api)
    await compare(api,status,'baseline',expected('SUPPORT_MEMBER',false))
    status = await assign(api,status,missing,null,'SUPPORT_MEMBER')
    await compare(api,status,'assigned',expected('SUPPORT_MEMBER',true))
    status = await assign(api,status,missing,'SUPPORT_MEMBER',null)
    status = await assign(api,status,transfer,'SUPPORT_MEMBER','RD_MEMBER')
    await compare(api,status,'transfer',expected('RD_MEMBER',false))
    const registration = await violation(api,status,'MANAGEMENT')
    assert.ok(registration.key)
    await compare(api,registration.status,'registration',expected('RD_MEMBER',false,registration.key))
    const standard = await violation(api,registration.status,'STANDARD')
    assert.ok(standard.key)
    status = await assign(api,standard.status,transfer,'RD_MEMBER',null)
    await compare(api,status,'cancelled-with-events',expected(null,false))
    await p.locator('.nav-link[href="/performance-adjustments"]').click()
    await p.locator('#adjustment-user-filter').fill('e2eself')
    await p.getByRole('option',{name:/验收甲.*e2eself/}).click()
    await p.getByRole('button',{name:'查询',exact:true}).click()
    await p.getByText('尚未分配绩效角色，禁止新增',{exact:true}).waitFor()
    assert.equal(await p.locator('tr[data-adjustment-row]').count(),0)
    await p.locator('.nav-link[href="/system/departments"]').click()
    status = await assign(api,status,transfer,null,'RD_MEMBER')
    await compare(api,status,'reassigned',expected('RD_MEMBER',false,registration.key,standard.key))
    status = await assign(api,status,transfer,'RD_MEMBER','RD_LEAD')
    await compare(api,status,'promoted',expected('RD_LEAD',false,registration.key,standard.key))
    status = await assign(api,status,transfer,'RD_LEAD','RD_MEMBER')
    await compare(api,status,'demoted',expected('RD_MEMBER',false,registration.key,standard.key))
    status = (await violation(api,status,'STANDARD',standard.key)).status
    status = (await violation(api,status,'MANAGEMENT',registration.key)).status
    status = await assign(api,status,transfer,'RD_MEMBER','SUPPORT_MEMBER')
    await compare(api,status,'restored',expected('SUPPORT_MEMBER',false))

    await checkDefaultMonth(p,status.revision)
    await p.getByRole('button',{name:'验收甲',exact:true}).first().click()
    await p.getByRole('button',{name:'技术支持计分依据',exact:true}).click()
    await p.locator('.evidence').last().getByText(/月表版本/).first().waitFor()
    assert.deepEqual(errors,[])
    console.log('SC-003 restored role and event, visible monthly, adjustments, sheet and evidence PASS')
  } finally { await browser.close() }
}
run().catch(err=>{console.error(err);process.exitCode=1})
