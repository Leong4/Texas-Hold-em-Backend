const { test } = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs')
const vm = require('node:vm')
const ts = require('typescript')
const vue = require('vue')

// Execute the actual component script, with only I/O replaced. No business writes.
const component = fs.readFileSync(require('node:path').join(__dirname,
  '../src/views/mall/product/storeProduct/ProductGrantForm.vue'), 'utf8')
const source = component.match(/<script setup lang="ts">([\s\S]*?)<\/script>/)[1]
  .replace(/^import .*$/gm, '')
const code = ts.transpileModule(source + `\nthis.subject = {
  open, loadGrants, ensureTicketItems, startCreate, startEdit, cancelEdit, saveGrant, removeGrant,
  handleAutoEnabledChange, parseQtyInput, grants, grantsReady, grantsError,
  autoEnabled, savedAutoEnabled, editForm, editorVisible, visible, saving,
  ticketItems, settingsReady, settingsError, canWriteGrants
}`, { compilerOptions: { target: ts.ScriptTarget.ES2020 } }).outputText
const deferred = () => {
  let resolve, reject
  const promise = new Promise((yes, no) => { resolve = yes; reject = no })
  return { promise, resolve, reject }
}
function harness(overrides = {}, management = async () => ({ shops: [1, 2].map(id => ({ id, mallShopId: id })) })) {
  const calls = [], errors = [], successes = []
  const api = {
    getSkuGrantList: async () => [],
    getOrderGrantSettings: async () => ({ autoEnabled: true }),
    getTicketItems: async () => [{ id: 1, name: '测试券' }],
    upsertSkuGrant: async (data) => { calls.push(['save', data]); return 1 },
    deleteSkuGrant: async (data) => { calls.push(['delete', data]); return true },
    setOrderGrantSettings: async (data) => { calls.push(['settings', data]); return true },
    ...overrides
  }
  const user = vue.reactive({ permissions: ['bar:asset:write'] })
  const message = { error: (v) => errors.push(v), success: (v) => successes.push(v),
    warning: () => {}, delConfirm: async () => true }
  const ctx = vm.createContext({ ...vue, BarOperationsApi: api, getManagementContext: management, useUserStore: () => user,
    useMessage: () => message, defineExpose: () => {} })
  vm.runInContext(code, ctx)
  return { s: ctx.subject, api, user, message, calls, errors, successes }
}
const row = (id) => ({ id, shopId: id })

test('mall shop ids resolve to the authorized bar namespace before any reads or writes', async () => {
  const reads = []
  const h = harness({
    getSkuGrantList: async p => { reads.push(['grants', p.shopId]); return [] },
    getOrderGrantSettings: async id => { reads.push(['settings', id]); return { autoEnabled: true } }
  }, async () => ({ shops: [{ id: 2, mallShopId: 99 }, { id: 1001, mallShopId: 2 }] }))
  await h.s.open({ id: 61, shopId: 2 })
  await h.s.handleAutoEnabledChange(false)
  assert.deepEqual(reads, [['grants', 1001], ['settings', 1001]])
  assert.equal(h.calls[0][1].shopId, 1001)
  h.s.startCreate(); h.s.editForm.qtyInput = '1'
  await h.s.saveGrant()
  await h.s.removeGrant({ id: 9 })
  assert.equal(h.calls.find(([kind]) => kind === 'save')[1].shopId, 1001)
  assert.equal(h.calls.find(([kind]) => kind === 'save')[1].productId, 61)
  assert.equal(h.calls.find(([kind]) => kind === 'delete')[1].shopId, 1001)
})

test('missing, ambiguous and failed shop mappings block all business requests', async () => {
  for (const management of [
    async () => ({ shops: [{ id: 2, mallShopId: 99 }] }),
    async () => ({ shops: [{ id: 1001, mallShopId: 2 }, { id: 1002, mallShopId: 2 }] }),
    async () => { throw Error('unavailable') }
  ]) {
    const reads = []
    const h = harness({ getSkuGrantList: async () => { reads.push('grant'); return [] },
      getOrderGrantSettings: async () => { reads.push('settings'); return { autoEnabled: true } } }, management)
    await h.s.open({ id: 61, shopId: 2 })
    await h.s.handleAutoEnabledChange(false)
    assert.deepEqual(reads, [])
    assert.deepEqual(h.calls, [])
    assert.equal(h.s.canWriteGrants(), false)
    assert.equal(h.s.settingsError.value, true)
  }
})

test('late mapping lookup cannot load or enable a different product context', async () => {
  const old = deferred(), reads = []
  let count = 0
  const h = harness({ getSkuGrantList: async p => { reads.push(p); return [] } },
    () => ++count === 1 ? old.promise : { shops: [{ id: 1002, mallShopId: 2 }] })
  const pending = h.s.open(row(1))
  await h.s.open(row(2))
  old.resolve({ shops: [{ id: 1001, mallShopId: 1 }] })
  await pending
  assert.equal(reads.length, 1)
  assert.equal(reads[0].shopId, 1002)
  assert.equal(reads[0].productId, 2)
})

test('exact units and unsafe/invalid quantities are rejected', () => {
  const { s } = harness()
  assert.equal(s.parseQtyInput('BALANCE', '12.50'), 1250)
  assert.equal(s.parseQtyInput('DRINK_CARD', '1.5'), 15)
  assert.equal(s.parseQtyInput('DRINK_CARD', '0.3'), null)
  for (const type of ['BALANCE', 'DRINK_CARD', 'TICKET']) {
    for (const input of ['0', '-1', 'NaN', '1e3', '9007199254740992']) {
      assert.equal(s.parseQtyInput(type, input), null)
    }
  }
  assert.equal(s.parseQtyInput('BALANCE', '0.001'), null)
  assert.equal(s.parseQtyInput('TICKET', '0.5'), null)
})

test('late reads cannot replace a newly opened product or shop settings', async () => {
  const oldList = deferred(), oldSettings = deferred()
  const oldReadStarted = deferred()
  const { s } = harness({ getSkuGrantList: ({ productId }) => {
      if (productId === 1) { oldReadStarted.resolve(); return oldList.promise }
      return []
    },
    getOrderGrantSettings: (id) => id === 1 ? oldSettings.promise : { autoEnabled: false } })
  const pending = s.open(row(1))
  await oldReadStarted.promise
  await s.open(row(2))
  oldList.resolve([{ id: 77 }]); oldSettings.resolve({ autoEnabled: true })
  await pending
  assert.equal(s.grants.value.length, 0)
  assert.equal(s.autoEnabled.value, false)
  assert.equal(s.grantsReady.value, true)
})

test('delete confirmation cannot cross product contexts', async () => {
  const h = harness(), confirm = deferred()
  await h.s.open(row(1))
  h.message.delConfirm = () => confirm.promise
  const pending = h.s.removeGrant({ id: 77 })
  await h.s.open(row(2)); confirm.resolve(true); await pending
  assert.equal(h.calls.length, 0)
})

test('failed reads and read-only permission prevent writes', async () => {
  const h = harness({ getSkuGrantList: async () => { throw Error('offline') } })
  await h.s.open(row(1)); h.s.startCreate()
  assert.equal(h.s.editorVisible.value, false)
  h.s.editorVisible.value = true; h.s.editForm.qtyInput = '1'
  await h.s.saveGrant(); await h.s.removeGrant({ id: 1 })
  assert.equal(h.calls.length, 0)
  h.api.getSkuGrantList = async () => []; await h.s.loadGrants()
  h.user.permissions = []
  await h.s.saveGrant(); await h.s.handleAutoEnabledChange(false)
  assert.equal(h.calls.length, 0)
})

test('settings failure keeps a successful empty grant list read-only', async () => {
  const h = harness({ getSkuGrantList: async () => [],
    getOrderGrantSettings: async () => { throw Error('internal response details') } })
  await h.s.open(row(1))

  assert.equal(h.s.grantsReady.value, true)
  assert.equal(h.s.grantsError.value, false)
  assert.equal(h.s.settingsReady.value, false)
  assert.equal(h.s.settingsError.value, true)
  assert.equal(h.s.canWriteGrants(), false)
  assert.match(component, /title="无法确认门店状态，商品权益变更已禁用/)

  h.s.startCreate()
  h.s.startEdit({ id: 77, assetType: 'BALANCE', itemId: 0, qty: 100 })
  assert.equal(h.s.editorVisible.value, false)

  h.s.editorVisible.value = true
  h.s.editForm.qtyInput = '1'
  await h.s.saveGrant()
  await h.s.removeGrant({ id: 77 })
  assert.deepEqual(h.calls, [])
  assert.equal(h.errors.includes('internal response details'), false)
})

test('duplicate saves are blocked and late success does not close a new editor', async () => {
  const saving = deferred(), h = harness({ upsertSkuGrant: async (data) => {
    h.calls.push(['save', data]); return saving.promise
  } })
  await h.s.open(row(1)); h.s.startCreate(); h.s.editForm.qtyInput = '2.50'
  const pending = h.s.saveGrant(); await h.s.saveGrant()
  assert.equal(h.calls.length, 1); assert.equal(h.calls[0][1].qty, 250)
  await h.s.open(row(2)); h.s.startCreate()
  saving.resolve(1); await pending
  assert.equal(h.s.editorVisible.value, true)
  assert.equal(h.successes.length, 0)
})

test('delete failure is visible and settings failure rolls back the switch', async () => {
  const h = harness({ deleteSkuGrant: async () => { throw Error('offline') },
    setOrderGrantSettings: async () => false })
  await h.s.open(row(1)); await h.s.removeGrant({ id: 1 })
  h.s.autoEnabled.value = false; await h.s.handleAutoEnabledChange(false)
  assert.equal(h.errors.length, 2)
  assert.equal(h.s.autoEnabled.value, true)
  assert.equal(h.successes.length, 0)
})

test('closing or changing permissions while ticket options load prevents save', async () => {
  for (const action of ['close', 'revoke']) {
    const options = deferred(), h = harness({ getTicketItems: () => options.promise })
    await h.s.open(row(1)); h.s.startCreate()
    Object.assign(h.s.editForm, { assetType: 'TICKET', itemId: 1, qtyInput: '2' })
    const pending = h.s.saveGrant()
    if (action === 'close') h.s.visible.value = false
    else h.user.permissions = []
    options.resolve([{ id: 1, name: '测试券' }]); await pending
    assert.equal(h.calls.length, 0)
  }
})


test('cancelling the editor while ticket options load prevents the pending save', async () => {
  const options = deferred(), h = harness({ getTicketItems: () => options.promise })
  await h.s.open(row(1)); h.s.startCreate()
  Object.assign(h.s.editForm, { assetType: 'TICKET', itemId: 1, qtyInput: '2' })
  const pending = h.s.saveGrant()
  h.s.cancelEdit()
  options.resolve([{ id: 1, name: '测试券' }]); await pending
  assert.equal(h.calls.length, 0)
})
