// Run after the 006 @variant='matrix' browser seed, with rule 3 and no prior events.
// Only uses the isolated 25137 demonstration application and its synthetic accounts.
const {assert, signIn, login, withBrowser, wait} = require('../../006-update-support-reopen-projects/e2e/client.cjs')
const root = '/performance/reviews'
const month = '2026-12'
const path = root+'/'+month
const member='991001', lead='994166'
const button=(page,name)=>page.getByRole('button',{name,exact:true})
const target = { [member]:'验收甲', [lead]:'日期样本166' }
const base = path+'/users/'
const ref = '007-提案-'
let api

async function sheet(id) {
  const list=await api(root+'?month='+month)
  assert.equal(list.ruleVersion,'3')
  assert.ok(list.revision)
  const data=await api(base+id+'?revision='+list.revision)
  assert.equal(data.displayName,target[id])
  return data
}

async function basis(id,indicator) {
  const {revision}=await sheet(id)
  return api(base+id+'/lines/'+indicator+'?revision='+revision)
}

async function openSheet(page,id) {
  await page.goto(root)
  await page.locator('.published-revision').first().waitFor()
  await page.locator('input[type=search][placeholder="输入姓名或编号"]').fill(target[id])
  await button(page,'查询').click()
  await button(page,target[id]).click()
  await button(page,'技术支持计分依据').waitFor()
}

async function save(page,btn,suffix) {
  const response = page.waitForResponse(r=>r.request().method()==='POST' && new URL(r.url()).pathname==='/api'+path+suffix,{timeout:45000})
  await btn.click()
  const result=await response
  assert.equal(result.status(),200,'write '+suffix+' '+result.status())
  const json=await result.json()
  assert.ok(json.data?.revision)
  await wait(300)
}

async function fill(fields,value,key) {
  await fields.getByLabel('认定分值').fill(String(value))
  await fields.getByLabel('提供部门').fill('演示部门')
  await fields.getByLabel('依据编号').fill(key)
  await fields.getByLabel('事项说明').fill('隔离验收 '+key)
}

async function proposals(page) {
  await openSheet(page,member)
  assert.equal(await button(page,'人员管理计分依据').count(),0)
  await button(page,'合理化建议及提案计分依据').click()
  await button(page,'编辑事件').click()
  const add = button(page,'添加事件')
  for(const key of ['A','B']){
    await add.click()
    await fill(page.locator('.event-fields').last(),2,ref+key)
  }
  await button(page,'保存并重算').waitFor()
  await save(page,button(page,'保存并重算'),'/users/'+member+'/events')
  assert.equal((await basis(member,'PROPOSAL')).score,4)
  // Confirm that undoing a removal with another proposal still present works.
  await openSheet(page,member)
  await button(page,'合理化建议及提案计分依据').click()
  await button(page,'编辑事件').click()
  await button(page,'移除').first().click()
  await button(page,'撤销移除').click()
  assert.equal(await page.locator('.event-fields').count(),2)
  await page.goto('/performance-adjustments')
  await button(page,'新增').click()
  const form=page.locator('form').filter({hasText:'新增人工事项'})
  await form.locator('select').first().selectOption('PROPOSAL')
  const employee=page.locator('#manual-adjustment-person')
  await page.locator('.el-select__wrapper').filter({has:employee}).click()
  await employee.fill('e2eself')
  await page.getByRole('option',{name:/验收甲.*e2eself/}).click()
  await form.getByText(/已登记 2 笔/).waitFor()
  assert.equal(await form.locator('option[value="MANAGEMENT"]').count(),0)
  await fill(form.locator('.event-fields'),3,ref+'C')
  await save(page,button(page,'保存调整'),'/adjustments/changes')
  let data=await basis(member,'PROPOSAL')
  assert.equal(data.score,5)
  assert.equal(data.bonus,7)
  assert.equal(data.page.total,3)
  await openSheet(page,member)
  await button(page,'合理化建议及提案计分依据').click()
  await page.getByText(/提案认定合计 7 分，本月提案实得 5 分/).waitFor()
  for(const operation of ['编辑','删除']) {
    await page.goto('/performance-adjustments')
    await page.locator('#adjustment-indicator').selectOption('PROPOSAL')
    const row=page.locator('[data-adjustment-row]').filter({hasText:ref+'C'})
    await button(row,operation).click()
    if(operation==='编辑') {
      await page.getByLabel('认定分值').fill('2.5')
      await page.getByLabel('事项说明').fill('调整认定分')
      await save(page,button(page,'保存调整'),'/adjustments/changes')
      data=await basis(member,'PROPOSAL')
      assert.equal(data.bonus,6.5)
      assert.equal(data.score,5)
    } else {
      await page.getByLabel('删除原因').fill('复核提案移除后重新封顶')
      await save(page,button(page,'确认删除'),'/adjustments/changes')
      data=await basis(member,'PROPOSAL')
      assert.equal(data.page.total,2)
      assert.equal(data.score,4)
    }
  }
  console.log('PASS T22 both editors, undo, original sum and recapping')
}

async function praise(page) {
  await openSheet(page,member)
  await button(page,'客户满意度计分依据').click()
  await button(page,'编辑事件').click()
  await button(page,'添加事件').click()
  const fields=page.locator('.event-fields')
  await fields.locator('select').selectOption('PRAISE')
  await fill(fields,2.5,'007-表扬')
  const reason=fields.getByLabel('事项说明')
  await reason.fill('')
  assert.equal(await reason.evaluate(e=>e.validity.valueMissing),true)
  await reason.fill('客户来函表扬服务质量')
  const score=fields.getByLabel('认定分值')
  await score.fill('5.1')
  assert.equal(await score.evaluate(e=>e.validity.rangeOverflow),true)
  await score.fill('1.9')
  assert.equal(await score.evaluate(e=>e.validity.rangeUnderflow),true)
  await score.fill('2.5')
  await save(page,button(page,'保存并重算'),'/users/'+member+'/events')
  assert.equal((await basis(member,'CUSTOMER')).score,12.5)
  console.log('PASS T31 praise checks, fractional score, no attachment')
}

async function leadership(page) {
  for(const [key,title] of [['SUPPORT','技术支持'],['RD','产品研发']]) {
    await openSheet(page,lead)
    await button(page,title+'计分依据').click()
    const data=await basis(lead,key)
    const group=data.average
    assert.ok(group.count>1)
    assert.equal(group.count,group.participants.length)
    assert.equal(group.participants.filter(x=>x.userId===lead).length,1)
    assert.equal(data.score,Math.floor(group.participants.reduce((sum,p)=>sum+p.personalScore,0)/group.count))
    await page.locator('.participants summary').click()
    const entries=page.locator('.participants li')
    assert.equal(await entries.count(),group.count)
    assert.equal(await entries.filter({hasText:target[lead]+'（本人）'}).count(),1)
    assert.equal(await entries.filter({hasText:target[member]}).count(),1)
  }
  await openSheet(page,lead)
  await button(page,'人员管理计分依据').click()
  await button(page,'编辑事件').click()
  await button(page,'添加事件').click()
  const fields=page.locator('.event-fields')
  await fields.getByLabel('提供部门').fill('演示部门')
  await fields.getByLabel('依据编号').fill('007-管理')
  await fields.getByLabel('事项说明').fill('隔离验收一次违规')
  await save(page,button(page,'保存并重算'),'/users/'+lead+'/events')
  assert.equal((await basis(lead,'MANAGEMENT')).score,3)
  console.log('PASS T30 leadership controls, two average breakdowns')
}

async function main() {
  assert.equal(process.env.PRD_OA_SCHEDULER_ENABLED,'false')
  api=await signIn()
  assert.equal((await sheet(member)).roleCode,'SUPPORT_MEMBER')
  assert.equal((await sheet(lead)).roleCode,'SUPPORT_LEAD')
  for(const [id,key] of [[member,'PROPOSAL'],[member,'CUSTOMER'],[lead,'MANAGEMENT']]) {
    const data=await basis(id,key)
    assert.equal(data.page.total,0)
    assert.equal(data.confirmedZero,false)
  }
  await withBrowser(async browser=>{
    const page=await login(browser)
    page.setDefaultTimeout(20000)
    await proposals(page)
    await praise(page)
    await leadership(page)
    console.log('PASS scoring UI, revision',(await sheet(member)).revision)
  })
}
main().catch(error=>{console.error(error.stack);process.exitCode=1})
