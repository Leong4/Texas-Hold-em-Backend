import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { createRequire } from 'node:module'
import { runInNewContext } from 'node:vm'

import {
  createStaffWorkbench,
  hasStaffWorkbenchAccess,
  parseStaffContext,
  parseStaffInventory,
  parseStaffOrders,
  staffOrderStatusLabel,
  staffSessionKey,
} from '../utils/staff-context.js'

const require = createRequire(import.meta.url)
const { nextTick, reactive, watchEffect } = require('vue')

const authorizedContext = (shopId = 1001, capabilities = ['ORDERS_READ', 'INVENTORY_READ']) => ({
  staff: true,
  shops: [{ id: shopId, name: `门店 ${shopId}` }],
  capabilities,
})

const orderPage = (orderId, total = 1) => ({
  list: [{
    orderId,
    createTime: '2026-10-19 12:00:00',
    statusCode: 'PAID_UNSHIPPED',
    totalNum: null,
    payAsset: 'CASH',
    payPriceFen: 1250,
    drinkCardTenthsPayable: null,
  }],
  total,
})

function deferred() {
  let resolve
  let reject
  const promise = new Promise((yes, no) => { resolve = yes; reject = no })
  return { promise, resolve, reject }
}

test('staff context accepts only the exact identity and capability contract', () => {
  const context = parseStaffContext(authorizedContext())
  assert.deepEqual(context, authorizedContext())
  assert.equal(hasStaffWorkbenchAccess(context), true)
  assert.equal(hasStaffWorkbenchAccess(parseStaffContext({ staff: false, shops: [], capabilities: [] })), false)

  for (const invalid of [
    { ...authorizedContext(), staff: 1 },
    { ...authorizedContext(), shops: [{ id: '1001', name: '门店' }] },
    { ...authorizedContext(), capabilities: ['ADMIN'] },
    { ...authorizedContext(), capabilities: ['ORDERS_READ', 'ORDERS_READ'] },
    { staff: false, shops: [{ id: 1001, name: '门店' }], capabilities: [] },
    { ...authorizedContext(), adminId: 9001 },
  ]) {
    assert.throws(() => parseStaffContext(invalid), { kind: 'protocol' })
  }
})

test('missing member identity or token prevents every staff API request', async () => {
  const values = new Map([
    ['userinfo', { id: 7, tenantId: 3 }],
    ['accessToken', ''],
  ])
  const storage = { getStorageSync: key => values.get(key) }
  assert.equal(staffSessionKey({ storage, apiScope: 'https://bar.example' }), '')

  let contextCalls = 0
  let orderCalls = 0
  let inventoryCalls = 0
  const workbench = createStaffWorkbench({
    getContext: async () => { contextCalls += 1; return authorizedContext() },
    getOrders: async () => { orderCalls += 1; return orderPage('unexpected') },
    getInventory: async () => { inventoryCalls += 1; return { list: [], total: 0 } },
  })

  assert.equal(await workbench.refreshContext(staffSessionKey({ storage, apiScope: 'https://bar.example' })), false)
  assert.equal(await workbench.loadData(), false)
  assert.deepEqual([contextCalls, orderCalls, inventoryCalls], [0, 0, 0])

  values.set('accessToken', 'member-token')
  const firstKey = staffSessionKey({ storage, apiScope: 'https://bar.example' })
  values.set('accessToken', 'rotated-token')
  const secondKey = staffSessionKey({ storage, apiScope: 'https://bar.example' })
  assert.notEqual(firstKey, secondKey)
})

test('late context from a previous account is discarded and a 403 revokes loaded staff data', async () => {
  const contexts = [deferred(), deferred()]
  let contextCalls = 0
  let activeSession = 'account-a'
  let orderCalls = 0
  const workbench = createStaffWorkbench({
    getContext: () => contexts[contextCalls++].promise,
    getOrders: async () => { orderCalls += 1; throw Object.assign(new Error('forbidden'), { kind: 'forbidden', code: 403 }) },
    getInventory: async () => ({ list: [], total: 0 }),
    isSessionCurrent: session => session === activeSession,
  })

  const oldAccount = workbench.refreshContext('account-a')
  activeSession = 'account-b'
  const newAccount = workbench.refreshContext('account-b')
  assert.equal(workbench.state.context, null)
  contexts[1].resolve(authorizedContext(2002, ['ORDERS_READ']))
  assert.equal(await newAccount, true)
  contexts[0].resolve(authorizedContext(1001, ['INVENTORY_READ']))
  await oldAccount
  assert.equal(workbench.state.shopId, 2002)
  assert.deepEqual(workbench.state.context.capabilities, ['ORDERS_READ'])

  assert.equal(await workbench.loadData(), false)
  assert.equal(orderCalls, 1)
  assert.equal(workbench.state.context, null)
  assert.deepEqual(workbench.state.rows, [])
  assert.equal(workbench.state.total, 0)
  assert.equal(await workbench.loadData(), false)
  assert.equal(orderCalls, 1)
})

test('shop and page changes gate capabilities and keep late rows from another shop out', async () => {
  const requests = []
  let inventoryCalls = 0
  const workbench = createStaffWorkbench({
    getContext: async () => ({
      staff: true,
      shops: [{ id: 1001, name: 'A店' }, { id: 1002, name: 'B店' }],
      capabilities: ['ORDERS_READ'],
    }),
    getOrders: params => {
      const pending = deferred()
      requests.push({ params, pending })
      if (requests.length === 3) pending.resolve({ list: [], total: 11 })
      return pending.promise
    },
    getInventory: async () => { inventoryCalls += 1; return { list: [], total: 0 } },
  })
  assert.equal(await workbench.refreshContext('member-session'), true)
  assert.equal(await workbench.selectView('inventory'), false)
  assert.equal(inventoryCalls, 0)

  const firstShop = workbench.selectShop(1001)
  const secondShop = workbench.selectShop(1002)
  assert.deepEqual(requests.slice(0, 2).map(request => request.params), [
    { shopId: 1001, pageNo: 1, pageSize: 10 },
    { shopId: 1002, pageNo: 1, pageSize: 10 },
  ])
  requests[1].pending.resolve(orderPage('B-ORDER', 11))
  await secondShop
  requests[0].pending.resolve(orderPage('A-ORDER', 1))
  await firstShop
  assert.equal(workbench.state.shopId, 1002)
  assert.equal(workbench.state.rows[0].orderId, 'B-ORDER')
  assert.equal(workbench.canNext(), true)

  assert.equal(await workbench.setPage(3), false)
  const nextPage = workbench.setPage(2)
  assert.deepEqual(requests[2].params, { shopId: 1002, pageNo: 2, pageSize: 10 })
  assert.equal(await nextPage, true)
  assert.equal(workbench.state.pageNo, 2)
  assert.equal(workbench.canNext(), false)
})

test('staff list parsing keeps nullable amounts and maps the backend status enum', () => {
  const parsedOrder = parseStaffOrders(orderPage(81)).list[0]
  assert.equal(parsedOrder.orderId, '81')
  assert.equal(parsedOrder.totalNum, null)
  assert.equal(parsedOrder.drinkCardTenthsPayable, null)
  assert.equal(staffOrderStatusLabel('UNPAID'), '未支付')
  assert.equal(staffOrderStatusLabel('PAID_UNSHIPPED'), '未发货')
  assert.equal(staffOrderStatusLabel('REFUNDING'), '退款中')
  assert.equal(staffOrderStatusLabel('FUTURE_ENUM'), '未知状态')

  const inventory = parseStaffInventory({
    list: [{ productId: 1, skuId: 2, productName: '精酿', sku: '330ml', stock: null, onSale: false, drinkCardPriceTenths: 15 }],
    total: 1,
  }).list[0]
  assert.equal(inventory.stock, null)
  assert.equal(inventory.onSale, false)
  assert.equal(inventory.drinkCardPriceTenths, 15)
  assert.throws(() => parseStaffOrders({ ...orderPage(81), total: -1 }), { kind: 'protocol' })
})

test('reactive workbench reports async loading, rows, and revoked access changes', async () => {
  const pendingOrders = deferred()
  let shouldRevoke = false
  const workbench = createStaffWorkbench({
    getContext: async () => authorizedContext(),
    getOrders: () => shouldRevoke
      ? Promise.reject(Object.assign(new Error('forbidden'), { kind: 'forbidden', code: 403 }))
      : pendingOrders.promise,
    getInventory: async () => ({ list: [], total: 0 }),
    wrapState: value => reactive(value),
  })
  const state = workbench.state
  const snapshots = []
  const stop = watchEffect(() => snapshots.push({
    context: state.context?.staff ?? null,
    loading: state.loading,
    rows: state.rows.map(row => row.orderId),
  }))

  assert.equal(await workbench.refreshContext('reactive-session'), true)
  await nextTick()
  assert.ok(snapshots.some(snapshot => snapshot.context === true))

  const load = workbench.loadData()
  await nextTick()
  assert.equal(state.loading, true)
  assert.ok(snapshots.some(snapshot => snapshot.loading === true))
  pendingOrders.resolve(orderPage('REACTIVE-ORDER'))
  assert.equal(await load, true)
  await nextTick()
  assert.deepEqual(state.rows.map(row => row.orderId), ['REACTIVE-ORDER'])
  assert.ok(snapshots.some(snapshot => snapshot.rows.includes('REACTIVE-ORDER')))
  assert.equal(state.loading, false)

  shouldRevoke = true
  assert.equal(await workbench.loadData(), false)
  await nextTick()
  assert.equal(state.context, null)
  assert.deepEqual(state.rows, [])
  assert.equal(state.loading, false)
  assert.ok(snapshots.some(snapshot => snapshot.context === null && snapshot.rows.length === 0 && snapshot.loading === false))
  stop()
})

test('actual staff entry script ignores a stale account failure and handles a missing native navigator', async () => {
  const source = readFileSync(new URL('../components/bar/BarStaffEntry.vue', import.meta.url), 'utf8')
  const script = source.match(/<script setup>([\s\S]*?)<\/script>/)?.[1]
  assert.ok(script, 'staff entry component must expose its setup script')
  const executable = script.replace(/^import .*? from ['"][^'"]+['"]\s*;?\s*$/gm, '') +
    '\n;globalThis.__staffEntryHarness = { context, visible, nativeUnavailable, openWorkbench }'

  const storageValues = new Map([
    ['userinfo', { id: 'member-a', tenantId: 1 }],
    ['accessToken', 'token-a'],
  ])
  const uniMock = { getStorageSync: key => storageValues.get(key) ?? '' }
  const previousUni = globalThis.uni
  globalThis.uni = uniMock
  const requests = [deferred(), deferred()]
  let requestIndex = 0
  let watcher
  const props = { loggedIn: true, loading: false }
  const vm = {
    defineProps: () => props,
    computed: getter => ({ get value() { return getter() } }),
    ref: value => ({ value }),
    watch: (_source, callback, options) => {
      watcher = callback
      if (options?.immediate) callback([props.loggedIn, props.loading], undefined)
    },
    BAR_API_URL: 'https://bar.example',
    getStaffContext: () => requests[requestIndex++].promise,
    hasStaffWorkbenchAccess,
    parseStaffContext,
    STAFF_CAPABILITIES: (await import('../utils/staff-context.js')).STAFF_CAPABILITIES,
    staffSessionKey,
    uni: uniMock,
  }

  try {
    runInNewContext(executable, vm)
    assert.equal(requestIndex, 1)
    storageValues.set('userinfo', { id: 'member-b', tenantId: 1 })
    storageValues.set('accessToken', 'token-b')
    props.loading = true
    watcher([true, true], [true, false])
    assert.equal(requestIndex, 2)

    requests[1].resolve(authorizedContext(2002))
    await new Promise(resolve => setImmediate(resolve))
    const entry = vm.__staffEntryHarness
    assert.equal(entry.visible.value, true)
    assert.equal(entry.context.value.shops[0].id, 2002)

    requests[0].reject(new Error('old account request failed'))
    await new Promise(resolve => setImmediate(resolve))
    assert.equal(entry.visible.value, true)
    assert.equal(entry.context.value.shops[0].id, 2002)

    assert.doesNotThrow(() => entry.openWorkbench())
    assert.equal(entry.nativeUnavailable.value, true)
  } finally {
    if (previousUni === undefined) delete globalThis.uni
    else globalThis.uni = previousUni
  }
})
