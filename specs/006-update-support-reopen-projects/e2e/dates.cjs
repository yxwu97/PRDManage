const {signIn,sync,login,withBrowser,configure,startFixture,assert}=require('./client.cjs')
async function main(){
  let mode='missing'
  const server=startFixture(28999,'SC006',()=>mode)
  try{
    const admin=await signIn()
    const editor=await signIn('e2eself')
    const flows=[['SER01',996001],['SER02',996002]]
    if(process.argv.includes('--before-sync')) await withBrowser(async browser=>{
      const page=await login(browser)
      for(const [type,id] of flows){
        const source=await admin('/presales-supports/'+id+'/oa-source?workflowType='+type)
        assert.equal(source.expectedState,'UNVERIFIED')
        assert.equal(source.expectedDate,null)
        await page.goto('/presales-supports/'+id+'?workflowType='+type)
        await page.getByRole('button',{name:'OA 来源',exact:true}).click()
        await page.getByText('尚无可信 OA 预计完成日期，请等待同步',{exact:true}).waitFor()
        assert.equal(await page.getByText('2026-12-10',{exact:true}).count(),0)
      }
    })
    for(const [type,id] of [['SER01',996001],['SER02',996002]]){
      await configure(admin,type)
      const detail='/presales-supports/'+id+'?workflowType='+type
      for(const [variant,day] of [['clear',null],['missing',null],['valid',15],['changed',16],['invalid',16],['conflict',16],['clear',null],['invalid',null],['restored',15],['restored',15]]){
        mode=variant
        const batch=await sync(admin,type)
        assert.equal(batch.createdCount,0)
        const row=await admin(detail)
        assert.equal(row.expectedCompletionDate,day?'2026-12-'+day:null)
        const source=await admin('/presales-supports/'+id+'/oa-source?workflowType='+type)
        if(['invalid','conflict'].includes(mode)) assert.equal(source.expectedState,'INVALID')
        console.log(type,variant,batch.runId,row.version,source.expectedState,day)
      }
      const row=await admin(detail)
      for(const api of [admin,editor]) for(const date of ['2026-12-15','2026-12-16',null]){
        const error=await api(detail,{version:row.version,expectedCompletionDate:date},409)
        assert.equal(error.errorCode,'OA_SOURCE_READ_ONLY')
      }
      assert.deepEqual(await admin(detail),row)
      const list=await admin('/presales-supports?workflowType='+type+'&expectedFrom=2026-12-15&expectedTo=2026-12-15')
      assert.equal(list.items.length,1)
      assert.equal(list.items[0].id,String(id))
    }
    await withBrowser(async browser=>{
      const page=await login(browser)
      for(const [type,id] of [['SER01',996001],['SER02',996002]]){
        await page.goto('/presales-supports?tab='+type)
        await page.getByLabel('预计完成起始日').waitFor({state:'attached'})
        await page.locator('tbody tr').filter({hasText:'SC006-3'}).getByText('2026-12-15',{exact:true}).first().waitFor()
        await page.goto('/presales-supports/'+id+'/edit?workflowType='+type)
        await page.getByRole('button',{name:'OA 来源',exact:true}).click()
        await page.getByText('采用 OA 预计完成日期').waitFor()
      }
    })
    const snapshots=new Map()
    const days={SER01:15,SER02:15}
    for(const [changed,variant,newDay] of [['SER01','different',14],['SER02','different',16],
        ['SER01','clear',null],['SER02','clear',null],['SER01','restored',15],['SER02','restored',15]]){
      mode=variant
      const run=await sync(admin,changed)
      assert.equal(run.createdCount,0)
      days[changed]=newDay
      for(const [type,id] of flows){
        const detail='/presales-supports/'+id
        const query='?workflowType='+type
        const row=await admin(detail+query)
        const source=await admin(detail+'/oa-source'+query)
        if(type!==changed && snapshots.has(type)) assert.deepEqual({row,source},snapshots.get(type))
        snapshots.set(type,{row,source})
        const expected=days[type]?'2026-12-'+days[type]:null
        assert.equal(row.expectedCompletionDate,expected)
        assert.equal(source.expectedDate,expected)
        assert.equal(source.rawRows[0][type==='SER01'?'TJRQ05D':'TJRQ05'],'2026-12-17 10:00:00')
        const bound=expected||'2026-12-15'
        const list=await admin('/presales-supports'+query+'&q=SC006-3&expectedFrom='+bound+'&expectedTo='+bound)
        assert.deepEqual(list.items.map(record=>record.id),expected?[String(id)]:[])
      }
      console.log('cross',run.runId,JSON.stringify(days))
    }
    console.log('OK dates and old forms')
  }finally{server.close();server.closeAllConnections()}
}
main().catch(e=>{console.error(e.message);process.exitCode=1})
