// Run the session store with real Pinia and a deferred identity response. No network.
const assert = require('node:assert/strict')
const file = require('node:path').resolve(__dirname,'../../../prdmanage-frontend/src/stores/session.ts')
const local = require('node:module').createRequire(file)
const ts = local('typescript')
const {createPinia} = local('pinia')
const source = ts.transpileModule(require('node:fs').readFileSync(file,'utf8'), {
  compilerOptions: {module:ts.ModuleKind.CommonJS,target:ts.ScriptTarget.ES2022}
}).outputText
const requests=[]
const mocks={
  '../api/auth': {authApi:{me:()=>new Promise(resolve=>requests.push(resolve))}},
  '../utils/http': {ApiError:Error},
  './pageReturn': {usePageReturnStore:()=>({clear(){}})}
}
const moduleExports={}
new Function('exports','require','sessionStorage',source)(moduleExports,key=>mocks[key]??local(key),
  {getItem(){return null},setItem(){},removeItem(){}})
async function run(){
  const session=moduleExports.useSessionStore(createPinia())
  const identity={accessToken:'synthetic',user:{monthlyAdjustmentEntry:false}}
  session.establish(identity)
  const stale=session.verify(true)
  session.clear()
  session.establish(identity)
  const current=session.verify(true)
  assert.equal(requests.length,2)
  requests[0]({monthlyAdjustmentEntry:true})
  await stale
  assert.equal(session.canReadAdjustments(),false)
  const duplicate=session.verify(true)
  assert.equal(requests.length,2)
  requests[1]({monthlyAdjustmentEntry:true})
  await Promise.all([current,duplicate])
  assert.equal(session.canEnterAdjustments(),true)
  session.clear()
  assert.equal(session.canEnterAdjustments(),false)
  console.log('PASS late account response ignored, current reads coalesced, logout clears entry')
}
run().catch(error=>{console.error(error);process.exitCode=1})
