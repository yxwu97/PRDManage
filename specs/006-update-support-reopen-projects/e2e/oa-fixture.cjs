// Loopback only. Reuse the five boundary cases from 004 without retaining state across requests.
const http = require('node:http')
const assert = require('node:assert/strict')
const { boundaries, select: boundaryRows } = require('../../004-automate-oa-performance/e2e/oa-fixture.cjs')
const modes = ['missing', 'valid', 'changed', 'invalid', 'conflict', 'clear', 'restored',
  'archived', 'empty', 'error', 'delay', 'duplicate', 'different']
const completion = '2026-12-17 10:00:00'
const evidence = {
  SER01: { NODENAME: '06任务关闭', TJRQ05D: completion, LIUCZT: '已归档', GUIDRQ: '2026-12-18' },
  SER02: { NODENAME: '08任务关闭审批', TJRQ05: completion, LIUCZT: '已归档', GUIDRQ: '2026-12-18' },
  COM04: { NODENAME: '03检查确认', TJRQ02: completion, JIHUAWCRQ: '2026-12-17', GUIDZT: '已归档', GUIDRQ: '2026-12-18' },
  BSAL05: { NODENAME: '07软件归档', TIJSJ: completion, JIHRJDZRQ: '2026-12-17' },
  BSCM04: { NODENAME: '04问题处理', YUJWCRQ: '2026-12-17', GUIDRQ: null }
}

function select(type, date, mode = 'valid', tag = 'SC006') {
  assert.ok(Object.hasOwn(boundaries, type))
  assert.equal(date, boundaries[type])
  assert.ok(modes.includes(mode))
  if (mode === 'empty' || mode === 'error') return []
  const [seed] = boundaryRows(type, date)
  // Select by the same OA request window even before the maintenance record is archived.
  const row = { ...seed, DANH: tag + '-3', ...evidence[type] }
  if (type === 'BSCM04' && mode === 'archived') {
    Object.assign(row, { GUIDRQ: '2026-12-18', SHIJWCRQ: '2026-12-17', LIUCZT: '已归档', NODENAME: '05归档确认' })
  }
  if (['SER01', 'SER02'].includes(type) && mode !== 'missing') {
    row.yujwcrq = mode === 'clear' ? null : mode === 'invalid' ? '2026-02-30'
      : mode === 'different' ? (type === 'SER01' ? '2026-12-14' : '2026-12-16')
      : mode === 'changed' ? '2026-12-16' : '2026-12-15'
    if (mode === 'conflict') return [row, { ...row, yujwcrq: '2026-12-16' }]
  }
  return mode === 'duplicate' ? [row, { ...row }] : [row]
}

function startFixture(port = 28999, tag = 'SC006', getMode = () => process.env.FIXTURE_006 || 'valid') {
  return http.createServer(async (req, res) => {
    try {
      if (req.method !== 'POST' || req.url !== '/TuShu/getWorkflowInfo') throw Error()
      let raw = ''
      for await (const chunk of req) { raw += chunk; if (raw.length > 2000) throw Error() }
      const { wftype, date } = JSON.parse(raw)
      const mode = getMode(wftype)
      const data = select(wftype, date, mode, tag)
      console.log(new Date().toISOString(), wftype, date, mode)
      if (mode === 'delay') await new Promise(resolve => setTimeout(resolve, 8000))
      res.setHeader('Content-Type', 'application/json')
      res.end(JSON.stringify({ code: mode === 'error' ? '-1' : '0', data }))
    } catch { res.writeHead(400).end() }
  }).listen(port, '127.0.0.1')
}

if (require.main === module && process.argv.includes('--check')) {
  for (const [type, date] of Object.entries(boundaries)) {
    for (const mode of modes) {
      const rows = select(type, date, mode)
      assert.deepEqual(rows, select(type, date, mode))
      if (mode === 'empty' || mode === 'error') assert.equal(rows.length, 0)
      else assert.equal(rows[0].DANH, 'SC006-3')
    }
    if (type.startsWith('SER')) {
      const days = modes.slice(0, 7).map(mode => select(type, date, mode).map(r => r.yujwcrq))
      assert.deepEqual(days, [[undefined], ['2026-12-15'], ['2026-12-16'], ['2026-02-30'],
        ['2026-12-15', '2026-12-16'], [null], ['2026-12-15']])
    }
  }
  assert.notEqual(select('SER01',boundaries.SER01,'different')[0].yujwcrq, select('SER02',boundaries.SER02,'different')[0].yujwcrq)
  console.log('OK 5 workflows x '+modes.length+' replayable snapshots')
} else if (require.main === module) startFixture()
module.exports = { boundaries, select, startFixture }
