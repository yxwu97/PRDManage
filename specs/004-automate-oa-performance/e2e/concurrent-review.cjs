// Competing edits share one published baseline. Check both the receipt and the visible list.
const assert = require('node:assert/strict')
const { randomUUID } = require('node:crypto')
exports.concurrentChange = async function concurrentChange({ get, rdLeader, dec, sheet }) {
  const users = ['991001', '991002']
  const before = await Promise.all(users.map(id => sheet(get, 8, id)))
  const changes = users.map((userId, i) => ({
    userId, requestId: randomUUID(), revision: '8', periodVersion: before[i].periodVersion, version: before[i].version,
    operation: 'ADD', indicator: 'MANAGEMENT', description: '同版并发登记',
    event: { kind: 'VIOLATION', quantity: 1, provider: '研发中心', evidenceRef: 'LIVE-CONCURRENT' },
  }))
  const results = await Promise.all(changes.map((change, i) =>
    (i ? rdLeader : get)(dec + '/adjustments/changes', change, [200, 409])))
  const success = results.findIndex(result => result.revision === '9')
  assert.ok(success >= 0)
  assert.ok(results[1 - success].errorCode)
  const list = await get(dec + '/adjustments?indicator=MANAGEMENT')
  assert.equal(list.revision, '9')
  assert.equal(list.page.total, 1)
  assert.equal(list.page.items[0].userId, users[success])
  for (const [i, id] of users.entries()) {
    const after = await sheet(get, 9, id)
    assert.equal(after.total, before[i].total)
    assert.deepEqual(after.scores, before[i].scores)
  }
  console.error('T076 one committed, one conflict, both score deltas 0')
  return 9
}
