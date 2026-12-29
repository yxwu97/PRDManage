// T074. Only the disposable monthly-review fixture is supported. The restored side is read-only.
const assert = require('node:assert/strict')
const { createHash } = require('node:crypto')
const mode = process.argv[2]
assert.ok(['seed', 'source', 'restored'].includes(mode))
const url = 'http://127.0.0.1:' + (mode === 'restored' ? 28047 : 28037) + '/api'
const fixture = '/issues/991003/comments'
const marker = 'T074-202611-recovery'
const name = marker + '.txt'
const bytes = Buffer.from(marker + '\nHIS-ISSUE / 隔离附件恢复核验\n', 'utf8')
const json = body => ({ method: 'POST', body: JSON.stringify(body), headers: { 'Content-Type': 'application/json' } })

async function call(path, options = {}, token) {
  const headers = { ...options.headers }
  if (token) headers.Authorization = 'Bearer ' + token
  const r = await fetch(url + path, { ...options, redirect: 'error', headers })
  assert.equal(r.status, 200, path + ' HTTP ' + r.status)
  return (await r.json()).data
}

async function main() {
  assert.ok(process.env.PRD_DEMO_CRED)
  const session = await call('/auth/login', json({ userNo: 'e2eadmin', password: process.env.PRD_DEMO_CRED }))
  assert.equal(session.user.id, '991000')
  const token = session.accessToken
  const target = await call('/issues/991003', {}, token)
  assert.equal(target.issueNo, 'HIS-ISSUE')
  const find = async () => (await call(fixture, {}, token)).items.filter(
    row => row.attachments.some(file => file.originalName === name))
  if (mode === 'seed' && !(await find()).length) {
    const form = new FormData()
    form.append('file', new Blob([bytes], { type: 'text/plain' }), name)
    form.append('uploadPurpose', 'COMMENT_ATTACHMENT')
    const file = await call('/files/uploads', { method: 'POST', body: form }, token)
    await call(fixture, json({ parentId: null, clientRequestId: marker,
      body: [{ type: 'text', text: marker }], attachmentFileIds: [file.fileId] }), token)
  }
  const rows = await find()
  assert.equal(rows.length, 1)
  const comment = rows[0]
  assert.equal(comment.attachments.length, 1)
  const file = comment.attachments[0]
  assert.equal(Number(file.sizeBytes), bytes.length)
  const content = url + '/files/' + file.fileId + '/content'
  const download = await fetch(content, { redirect: 'error', headers: { Authorization: 'Bearer ' + token } })
  assert.equal(download.status, 200)
  const actual = Buffer.from(await download.arrayBuffer())
  assert.deepEqual(actual, bytes)
  const denied = await fetch(content, { redirect: 'error' })
  assert.equal(denied.status, 401)
  console.log(JSON.stringify({ mode, issue: target.issueNo, commentId: comment.id, fileId: file.fileId,
    name, bytes: actual.length, sha256: createHash('sha256').update(actual).digest('hex'),
    authorized: download.status, anonymous: denied.status }))
}
main().catch(error => { console.error(error.message); process.exitCode = 1 })
