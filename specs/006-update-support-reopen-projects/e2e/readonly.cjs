// SC-005/009. One fresh deterministic tag per independent database copy.
const {signIn,sync,login,withBrowser,configure,startFixture,assert,boundaries}=require('./client.cjs')
async function main(){
  const tag=process.env.FIXTURE_TAG || 'READ006'
  assert.match(tag,/^READ006[A-Z0-9]*$/)
  const server=startFixture(28999,tag,()=> 'valid')
  try{
    const admin=await signIn(), records=[]
    for(const type of Object.keys(boundaries)){
      await configure(admin,type)
      const run=await sync(admin,type)
      assert.equal(run.createdCount,1,type)
      console.log(type,run.runId)
      assert.equal((await sync(admin,type)).createdCount,0)
      const ops=type==='BSCM04'
      const path=ops?'/technical-support/operations':'/presales-supports'
      const query=ops?'':'?workflowType='+type
      const list=await admin(path+query+(ops?'?':'&')+'q='+tag)
      assert.equal(list.items.length,1,type)
      const row=list.items[0]
      assert.equal(row.hasOaSource,true)
      records.push({type,path,query,ops,row})
    }
    await withBrowser(async browser=>{
      let count=0
      for(const user of ['e2eadmin','e2eself']){
        const api=await signIn(user)
        const page=await login(browser,user)
        for(const {type,path,query,ops,row} of records){
          const detail=path+'/'+row.id+query
          const before=await api(detail)
          await page.goto('/presales-supports?tab='+type+'&q='+tag)
          const tr=page.locator('tbody tr').filter({hasText:row.issueNo||row.supportNo}).first()
          await tr.waitFor()
          assert.equal(await tr.locator('input[type=checkbox],a[href*="/edit"]').count(),0)
          assert.equal(await page.locator('a[href*="/new"]').filter({hasText:/新建/}).count(),0)
          const create={title:'只读验证',requirementHtml:'<p>隔离</p>'}
          await api(path+query,create,ops?[404,405]:409)
          const body={version:row.version,title:'只读验证',attachmentFileIds:[]}
          assert.equal((await api(detail,body,409)).errorCode,'OA_SOURCE_READ_ONLY')
          await api(detail,undefined,[404,405],'DELETE')
          count+=3
          if(ops){
            const issue='/issues/'+row.id
            await api(issue,body,409)
            await api(issue,undefined,[404,405],'DELETE')
            await api(issue+'/priority',{version:row.version,priorityItemId:row.priorityItemId},409,'PATCH')
          }
          assert.deepEqual(await api(detail),before)
          const url=(ops?'/issues/':'/presales-supports/')+row.id+'/edit?workflowType='+type
          await page.goto(url)
          await page.getByRole('button',{name:'OA 来源',exact:true}).waitFor()
          assert.equal(await page.getByRole('link',{name:'编辑',exact:true}).count(),0)
          console.log(user,type,'OK')
        }
        await page.goto('/presales-supports/new')
        await page.waitForURL(u=>u.pathname==='/presales-supports')
      }
      const denied=await signIn('e2enone')
      for(const r of records) await denied(r.path+'/'+r.row.id+r.query,undefined,[403,404])
      console.log('read-only',count)
    })
  }finally{server.close();server.closeAllConnections()}
}
main().catch(e=>{console.error(e.stack);process.exitCode=1})
