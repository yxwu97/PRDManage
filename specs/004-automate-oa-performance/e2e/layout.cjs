// Use after the November matrix or the December concurrent review fixture.
const {chromium} = require('playwright')
const assert = require('node:assert/strict')
const path = require('node:path')
const fs = require('node:fs')
const baseURL='http://127.0.0.1:25137'
const dir=path.resolve(__dirname,'../../../.local/plan004/layout')
assert(process.env.PRD_DB_NAME==='prdmanage_review_e2e7' && process.env.PRD_DB_PORT==='23437'
  && process.env.PRD_REDIS_PORT==='26437' && process.env.PRD_DEMO_CRED)
async function run(){
  fs.mkdirSync(dir,{recursive:true})
  const browser=await chromium.launch({channel:'msedge',headless:true})
  try{
    const p=await browser.newPage({baseURL,viewport:{width:1366,height:860}})
    await p.route('**/*',r=>new URL(r.request().url()).origin===baseURL?r.continue():r.abort())
    await p.goto('/login')
    await p.locator('[name=username]').fill('e2eadmin')
    await p.locator('[name=password]').fill(process.env.PRD_DEMO_CRED)
    await p.getByRole('button',{name:'登录',exact:true}).click()
    await p.waitForURL(u=>u.pathname!=='/login')
    for(const [id,url] of [['reviews','/performance/reviews'],['adjustments','/performance-adjustments'],['oa','/system/oa-sync']]){
      console.log('opening',id)
      await p.goto(url)
      if(id==='oa'){
        await p.getByLabel('启用每日同步').waitFor()
        await p.getByRole('button',{name:'执行记录',exact:true}).click()
        await p.locator('.schedule .list-pager').waitFor()
      }
      else{
        const input=p.locator('input[type=month]').first()
        await input.fill(process.env.PRD_LIVE_MONTH==='2026-12'?'2026-12':'2026-11')
        await p.locator('.table-surface tbody tr').first().waitFor()
      }
      const masks=[p.locator('.table-surface tbody, .user-menu, input[type=url]')]
      await p.screenshot({path:path.join(dir,id+'.png'),mask:masks})
      const pagers=p.locator('.list-pager:visible')
      assert.ok(await pagers.count())
      for(const footer of await pagers.all()){
        const widths=await footer.evaluate(el=>{
          el.style.width='290px'
          el.style.maxWidth='290px'
          return [el,...el.children].map(n=>{
            const css=getComputedStyle(n)
            const edge=n.getBoundingClientRect().right-parseFloat(css.paddingRight)-parseFloat(css.borderRightWidth)
            const lines=new Map()
            for(const item of n.children){
              const rect=item.getBoundingClientRect()
              if(!rect.width) continue
              const y=Math.round(rect.top+rect.height/2)
              lines.set(y,Math.max(rect.right,lines.get(y)||0))
            }
            return [css.flexWrap,n.scrollWidth-n.clientWidth,...Array.from(lines.values(),end=>Math.abs(edge-end))]
          })
        })
        for(const [wrap,overflow,...gaps] of widths){
          assert.ok(gaps.length && gaps.every(gap=>gap<2),id+' right edge gaps '+gaps.join(','))
          assert.equal(wrap,'wrap')
          assert.ok(overflow<2,id+' overflow '+overflow)
        }
        await footer.screenshot({path:path.join(dir,id+'-pager.png')})
      }
      console.log(id,'pagination',await pagers.count())
    }
  }finally{await browser.close()}
}
run().catch(e=>{console.error(e.message.split('Call log:')[0],e.stack.split('\n').filter(s=>s.includes('layout.cjs')).join(' '));process.exitCode=1})
