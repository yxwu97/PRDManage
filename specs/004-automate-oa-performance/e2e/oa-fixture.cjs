// Loopback-only OA protocol fixture. Inputs contain no credentials or production data.
const http = require('node:http')
const assert = require('node:assert/strict')
const boundaries = { COM04: '2026-12-02', SER01: '2026-12-04', BSAL05: '2026-12-06', BSCM04: '2026-12-08', SER02: '2026-12-10' }
function allRows(type) {
  const center = Date.parse(boundaries[type])
  return [-1, 0, 1].map(offset => {
    const date = new Date(center + offset * 86400000).toISOString().slice(0,10)
    const name = '验收甲'
    return {
      DANH: 'SC004-' + (offset + 2), SHENQRQ: type === 'BSAL05' ? date : '2026-12-01',
      GUIDRQ: type === 'BSAL05' ? '2026-12-12' : date,
      SHENQR: name, KEHMC: '隔离样本客户', KEHUMC: '隔离样本客户', YONGHMC: '隔离样本客户',
      RENWCLR: name, WENTCLGCS: name, ZERENREN: name, RUANJFZR: name, FUWRY: name,
      LIUCZT: '未归档', RENWULX: '问题', RENWUMC: '工作任务样本', XIANGXMS: '运维样本',
      KEFXQMS: '售前样本', RUANJSSNR: '施工样本', KEHXQMS: '售后样本'
    }
  })
}
function select(type,date) {
  const column = type === 'BSAL05' ? 'SHENQRQ' : 'GUIDRQ'
  return allRows(type).filter(row => row[column] > date)
}
for (const [type, date] of Object.entries(boundaries)) {
  assert.deepEqual(select(type,date).map(row => row.DANH),['SC004-3'])
}
function startFixture(port,tag = 'SC004') {
  return http.createServer(async (req,res) => {
    try {
      if (req.method !== 'POST' || req.url !== '/TuShu/getWorkflowInfo') throw Error()
      let raw = ''
      for await(const chunk of req) { raw += chunk; if (raw.length > 2000) throw Error() }
      const {wftype, date} = JSON.parse(raw)
      if (!Object.hasOwn(boundaries,wftype) || date !== boundaries[wftype]) throw Error()
      const mode = process.env['FIXTURE_' + wftype]
      console.log(new Date().toISOString(), wftype, date, mode || 'ok')
      if (mode === 'delay') await new Promise(resolve => setTimeout(resolve,8000))
      const rows = mode === 'empty' ? [] : select(wftype,date)
      for (const row of rows) row.DANH = row.DANH.replace('SC004',tag)
      if (mode === 'duplicate') rows.push(...rows)
      if (mode === 'changed') rows[0].RENWUMC = '变更后的任务'
      res.setHeader('Content-Type','application/json')
      res.end(JSON.stringify({code: mode === 'error' ? '-1':'0', data:rows}))
    } catch { res.writeHead(400).end() }
  }).listen(port,'127.0.0.1')
}
if (require.main === module && !process.argv.includes('--check')) startFixture(28999)
module.exports={boundaries,allRows,select,startFixture}
