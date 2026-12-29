// Run the actual Axios interceptors with a local adapter. Never send a network request.
const assert = require('node:assert/strict')
const file = require('node:path').resolve(__dirname,'../../../prdmanage-frontend/src/utils/http.ts')
const local = require('node:module').createRequire(file)
const ts = local('typescript')
const axios = local('axios')
const source = ts.transpileModule(require('node:fs').readFileSync(file,'utf8'), {
  compilerOptions: {module:ts.ModuleKind.CommonJS,target:ts.ScriptTarget.ES2022,esModuleInterop:true}
}).outputText
const api = {}
new Function('exports','require',source)(api,local)

async function check(method,status,data,expected,responseType) {
  let calls=0
  const pending=api.http.request({method,url:'/fixture',responseType,adapter:async config=>{
    calls++
    const response={config,status,data,headers:{}}
    if(status>=400)throw new axios.AxiosError('error','ERR_BAD_RESPONSE',config,null,response)
    return response
  }})
  if(expected) await assert.rejects(pending,expected)
  else assert.equal((await pending).data,data)
  assert.equal(calls,1)
}

async function run() {
  for(const method of ['post','patch','delete']){
    for(const status of [408,500,502,503,504]){
      await check(method,status,{code:status,message:'网关超时'},/先核对实际结果/)
      await check(method,status,{code:422,message:'业务拒绝',data:{errorCode:'VALIDATION_ERROR'}},/业务拒绝/)
      await check('get',status,{code:status,message:'查询超时'},/查询超时/)
    }
    for(const body of ['','<html>timeout</html>']) await check(method,504,body,/先核对实际结果/)
    for(const body of ['',{message:'ok'},{code:200}]) await check(method,200,body,/先核对实际结果/)
    await check(method,403,{code:403,message:'无权限'},/无权限/)
    await check(method,200,{code:422,message:'业务拒绝'},/业务拒绝/)
    await check(method,200,{code:200,message:'成功',data:null})
  }
  await check('get',504,'',/请求失败/)
  await check('get',200,'',/服务器响应格式有误/)
  await check('post',200,new Blob(['binary']),null,'blob')
  console.log('PASS single write, gateway timeout, malformed success, known error, read, download')
}
run().catch(e=>{console.error(e.message);process.exitCode=1})
