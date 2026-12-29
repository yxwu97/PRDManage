const {signIn,sync,login,withBrowser,configure,startFixture,assert,endpoints}=require('./client.cjs')
async function main(){
  let mode=process.argv.includes('--clear')?'clear':'delay'
  const server=startFixture(28999,'SC006',()=>mode)
  try{
    const admin=await signIn()
    if(mode==='clear'){
      for(const type of ['SER01','SER02']) console.log(type,(await sync(admin,type)).runId)
      return
    }
    const {run}=endpoints('BSCM04')
    await configure(admin,'BSCM04')
    const other=await admin('/oa-sync/presales/runs/latest?workflowType=SER01')
    await withBrowser(async browser=>{
      for(const user of ['e2eself','e2eview','e2eadmin']){
        const page=await login(browser,user)
        const button=name=>page.getByRole('button',{name,exact:true})
        await page.goto('/presales-supports?tab=BSCM04')
        await page.getByText('运维支持清单',{exact:false}).first().waitFor()
        assert.equal(await button('历史状态更新').count(),0)
        assert.equal(await button('同步').count(),Number(user==='e2eadmin'))
        assert.equal(await button('查看最新结果').count(),Number(user==='e2eadmin'))
        if(user!=='e2eadmin')continue
        let starts=0
        page.on('request',req=>{if(req.method()==='POST'&&req.url().endsWith('/oa-sync/runs'))starts++})
        await button('同步').click()
        const [res]=await Promise.all([page.waitForResponse(r=>r.status()===202),button('开始同步').click()])
        const started=(await res.json()).data
        const duplicate=await admin(run(),undefined,202,'POST')
        assert.equal(duplicate.reused,true)
        assert.equal(duplicate.runId,started.runId)
        await page.getByText('同步成功',{exact:false}).first().waitFor({timeout:20000})
        await button('关闭弹窗').click()
        const latest=await admin(run('/latest'))
        await button('查看最新结果').click()
        await page.getByText('批次 '+started.runId+' ·',{exact:false}).first().waitFor()
        assert.deepEqual(await admin(run('/latest')),latest)
        assert.equal(starts,1)
        assert.deepEqual(await admin('/oa-sync/presales/runs/latest?workflowType=SER01'),other)
        await page.goto('/presales-supports?tab=SER01')
        await page.getByText('售前支持清单',{exact:false}).first().waitFor()
        assert.equal(await button('历史状态更新').count(),0)
        const first=(await admin('/technical-support/operations')).items[0]
        assert.equal((await admin('/issues/'+first.id)).version,first.version)
        mode='archived'
        await sync(admin,'BSCM04')
        const closed=await admin('/technical-support/operations/'+first.id)
        assert.equal((await admin('/issues/'+first.id)).status,closed.status)
        console.log('BSCM04',started.runId,first.status,closed.status)
      }
    })
  }finally{server.close();server.closeAllConnections()}
}
main().catch(e=>{console.error(e.message);process.exitCode=1})
