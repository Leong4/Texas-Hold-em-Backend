const { test } = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const vm = require('node:vm')
const ts = require('typescript')
const vue = require('vue')

const component = fs.readFileSync(path.join(__dirname, '../src/views/bar/competition/DealerApprovalPanel.vue'), 'utf8')
const script = component.match(/<script setup lang="ts">([\s\S]*?)<\/script>/)[1].replace(/^import .*$/gm, '')
const code = ts.transpileModule(script + '\nthis.subject={loadList,approve,reject,drafts,ready}', {
  compilerOptions: { target: ts.ScriptTarget.ES2020 }
}).outputText
const deferred = () => { let resolve; const promise = new Promise(r => { resolve = r }); return { promise, resolve } }
function harness() {
  const calls = [], errors = [], confirmation = { run: async () => true }
  const shopId = vue.ref(1001), allowed = vue.ref(true)
  const row = { id: 11, shopId: 1001, name: '测试局', approvalState: 'PENDING', revision: 'event:101',
    resultJson: JSON.stringify({ kind: 'DEALER_SETTLE_DRAFT', ranks: [1, 2, 3].map(rank => ({ userId: rank, rank })) }) }
  const user = vue.reactive({ getUser: { id: 7 } })
  const context = vm.createContext({ ...vue, onMounted: () => {},
    useBarContext: () => ({ shopId, hasPermission: () => allowed.value, loadContext: async () => {} }),
    useUserStore: () => user,
    listTournaments: async () => ({ list: [row], total: 1 }),
    ElMessage: { success: () => {}, error: x => errors.push(x) },
    ElMessageBox: { confirm: () => confirmation.run() },
    api: {
      approveDealerSettle: async (...args) => { calls.push(['approve', ...args]); return { playerCount: 3, totalPoints: 9 } },
      rejectDealerSettle: async (...args) => { calls.push(['reject', ...args]); return true }
    }
  })
  vm.runInContext(code, context)
  return { s: context.subject, row, calls, errors, allowed, confirmation, user }
}

test('approval and rejection send the exact revision that the operator reviewed', async () => {
  for (const action of ['approve', 'reject']) {
    const h = harness(); await h.s.loadList()
    const confirmation = deferred(); h.confirmation.run = () => confirmation.promise
    const pending = h.s[action](h.row)
    h.row.revision = 'event:102'
    confirmation.resolve(true); await pending
    assert.deepEqual(h.calls, [[action, 11, 'event:101']])
  }
})

test('missing revision and revoked permission never issue approval writes', async () => {
  for (const action of ['approve', 'reject']) {
    const h = harness(); delete h.row.revision; await h.s.loadList(); await h.s[action](h.row)
    assert.deepEqual(h.calls, [])
    h.row.revision = 'event:101'; await h.s.loadList()
    const confirmation = deferred(); h.confirmation.run = () => confirmation.promise
    const pending = h.s[action](h.row); h.allowed.value = false
    confirmation.resolve(true); await pending
    assert.deepEqual(h.calls, [])
  }
})

test('switching the operator during confirmation does not apply an old approval intent', async () => {
  const h = harness(); await h.s.loadList()
  const confirmation = deferred(); h.confirmation.run = () => confirmation.promise
  const pending = h.s.approve(h.row); h.user.getUser.id = 8
  confirmation.resolve(true); await pending
  assert.deepEqual(h.calls, [])
})
