const assert = require('node:assert/strict')
const {chromium} = require('playwright')
const {boundaries, startFixture} = require('./oa-fixture.cjs')
const base = 'http://127.0.0.1:25137'
const wait = ms => new Promise(resolve => setTimeout(resolve,ms))
async function signIn(userNo='e2eadmin') {
  assert.equal(process.env.PRD_DB_NAME,'prdmanage_review_e2e7')
  assert.equal(process.env.PRD_DB_PORT,'23437')
  assert.ok(process.env.PRD_DEMO_CRED)
  let token
  async function api(path,body,expected,method=body===undefined?'GET':'POST'){
    const res=await fetch(base+'/api'+path,{method,redirect:'error',headers:{'Content-Type':'application/json',
      ...(token?{Authorization:'Bearer '+token}:{})},body:JSON.stringify(body)})
    const result=await res.json().catch(()=>({}))
    if(expected ? ![expected].flat().includes(res.status) : !res.ok) {
      throw Error([method,path,res.status,result.errorCode,result.message].join(' '))
    }
    return res.ok ? result.data : result.data ?? result
  }
  token=(await api('/auth/login',{userNo,password:process.env.PRD_DEMO_CRED})).accessToken
  assert.ok(token)
  return api
}
function endpoints(type){
  const issue=type==='BSCM04'
  const prefix=issue?'/oa-sync':'/oa-sync/presales'
  const query=issue?'':'?workflowType='+type
  return {settings:prefix+'/settings'+query,run:(suffix='')=>prefix+'/runs'+suffix+query}
}
async function configure(api,type){
  const {settings}=endpoints(type)
  const {workflowType,...old}=await api(settings)
  const endpointUrl='http://127.0.0.1:28999/TuShu/getWorkflowInfo'
  await api(settings,{...old,enabled:true,endpointUrl,startDate:boundaries[type],timeoutSeconds:30})
}
async function sync(api,type){
  const {run}=endpoints(type)
  const {runId}=await api(run(),undefined,202,'POST')
  for(let i=0;i<120;i++){
    const snapshot=await api(run('/'+runId))
    if(!['QUEUED','RUNNING'].includes(snapshot.status)) {
      assert.equal(snapshot.status,'SUCCEEDED',type+' '+snapshot.status+' '+snapshot.batchError)
      return snapshot
    }
    await wait(250)
  }
  throw Error('Batch timeout')
}
async function login(browser,user='e2eadmin'){
  const page=await browser.newPage({baseURL:base,viewport:{width:1440,height:960}})
  page.setDefaultTimeout(10000)
  await page.route('**/*',r=>new URL(r.request().url()).origin===base?r.continue():r.abort())
  await page.goto('/login')
  await page.locator('[name=username]').fill(user)
  await page.locator('[name=password]').fill(process.env.PRD_DEMO_CRED)
  await page.getByRole('button',{name:'登录',exact:true}).click()
  await page.waitForURL(u=>u.pathname!=='/login')
  return page
}
async function withBrowser(test){
  const browser=await chromium.launch({channel:'msedge',headless:true})
  try {await test(browser)} finally {await browser.close()}
}
module.exports={signIn,sync,login,withBrowser,wait,configure,endpoints,startFixture,assert,boundaries}
