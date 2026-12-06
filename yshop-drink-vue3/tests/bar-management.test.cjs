const { test } = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const vm = require('node:vm')
const ts = require('typescript')
const vue = require('vue')
const pinia = require('pinia')

const read = file => fs.readFileSync(path.join(__dirname, '../src/', file), 'utf8')
function moduleFrom(file, overrides = {}) {
  const exports = {}
  const context = vm.createContext({ exports, require: name => name in overrides ? overrides[name] : require(name), Intl, Date, BigInt })
  vm.runInContext(ts.transpileModule(read(file), { compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2020 } }).outputText, context)
  return exports
}
function deferred() {
  let resolve, reject
  const promise = new Promise((yes, no) => { resolve = yes; reject = no })
  return { promise, resolve, reject }
}
const format = moduleFrom('views/bar/format.ts')

test('ledger display preserves exact integer units and business-day cutoff uses Shanghai noon', () => {
  assert.equal(format.formatAssetQty('BALANCE', '9007199254740993'), '90071992547409.93元')
  assert.equal(format.formatAssetQty('DRINK_CARD', -15), '-1.5张')
  assert.equal(format.formatAssetQty('TICKET', 0), '0张')
  assert.equal(format.formatAssetQty('BALANCE', 9007199254740992), '数值无法精确显示')
  assert.equal(format.previousBusinessDay(new Date('2026-10-17T03:59:59Z')), '2026-10-15')
  assert.equal(format.previousBusinessDay(new Date('2026-10-17T04:00:00Z')), '2026-10-16')
  assert.equal(format.validClosedDay('2026-02-30'), false)
  assert.equal(format.formatBarDateTime([2026, 10, 17]), '2026-10-17')
  assert.equal(format.parseFrozenPlan('{bad'), null)
  assert.equal(format.parseFrozenPlan('[{"productId":1,"itemId":0,"assetType":"DRINK_CARD","qty":15}]')[0].qty, 15)
})

test('management context merges concurrent reads, fails closed, and discards prior login responses', async () => {
  pinia.setActivePinia(pinia.createPinia())
  const first = deferred(), second = deferred()
  const user = vue.reactive({ getUser: { id: 1 } })
  let calls = 0
  const { useBarContext } = moduleFrom('views/bar/useBarContext.ts', {
    '@/store/modules/user': { useUserStore: () => user },
    '@/api/bar/management': { getManagementContext: () => (++calls === 1 ? first.promise : second.promise) }
  })
  const context = useBarContext()
  const old = context.loadContext()
  await Promise.resolve()
  context.loadContext()
  assert.equal(calls, 1)
  assert.equal(context.hasPermission('bar:asset:write'), false)
  user.getUser.id = 2
  const current = context.loadContext()
  first.resolve({ shops: [{ id: 1, name: '旧店' }], permissions: ['bar:asset:write'], globalSchedule: true })
  await old
  assert.equal(context.shopId.value, undefined)
  second.resolve({ shops: [{ id: 2, name: '授权店' }], permissions: ['bar:asset:read'], globalSchedule: false })
  await current
  assert.equal(context.shopId.value, 2)
  assert.equal(context.hasPermission('bar:asset:write'), false)
  assert.equal(context.hasPermission('bar:asset:read'), true)
  user.getUser.id = 0
  assert.equal(context.shopId.value, undefined)
  assert.equal(context.permissions.value.length, 0)
})

test('context read failures do not reuse previously authorized shops', async () => {
  pinia.setActivePinia(pinia.createPinia())
  let fail = false
  const { useBarContext } = moduleFrom('views/bar/useBarContext.ts', {
    '@/store/modules/user': { useUserStore: () => vue.reactive({ getUser: { id: 1 } }) },
    '@/api/bar/management': { getManagementContext: async () => {
      if (fail) throw Error('offline')
      return { shops: [{ id: 1, name: '门店' }], permissions: ['bar:asset:read'], globalSchedule: false }
    } }
  })
  const context = useBarContext()
  await context.loadContext()
  assert.equal(context.shopId.value, 1)
  fail = true
  await context.loadContext(true)
  assert.equal(context.shopId.value, undefined)
  assert.equal(context.shops.value.length, 0)
  assert.equal(context.hasPermission('bar:asset:read'), false)
  assert.ok(context.error.value)
})

function page(file, exposed, api = {}, settingsApi = {}) {
  const shopId = vue.ref(1), globalSchedule = vue.ref(true), allowed = new Set(['bar:asset:read', 'bar:asset:write', 'bar:score:read', 'bar:score:write', 'bar:season:read'])
  const messages = []
  const io = { confirm: async () => true }
  const script = read(file).match(/<script setup lang="ts">([\s\S]*?)<\/script>/)[1].replace(/^import .*$/gm, '')
  const context = vm.createContext({ ...vue, ...format, api, settingsApi,
    onMounted: () => {},
    useBarContext: () => ({ shopId, globalSchedule, loadContext: async () => {}, hasPermission: p => allowed.has(p) }),
    ElMessage: { error: v => messages.push(v), success: v => messages.push(v), warning: v => messages.push(v) },
    ElMessageBox: { confirm: (...args) => io.confirm(...args) }
  })
  vm.runInContext(ts.transpileModule(script + `\nthis.subject = {${exposed}}`, { compilerOptions: { target: ts.ScriptTarget.ES2020 } }).outputText, context)
  return { s: context.subject, shopId, globalSchedule, allowed, messages, io }
}

test('order queries carry selected shop and late results cannot unlock another shop', async () => {
  const pending = deferred(), calls = []
  const h = page('views/bar/fulfillment/index.vue', 'queryOrder, queriedOrder, queryError, canTrigger, row', {
    getOrderGrant: async (...args) => { calls.push(args); return pending.promise }
  }, { getOrderGrantSettings: async shop => ({ shopId: shop, autoEnabled: true }) })
  const request = h.s.queryOrder('ORDER_1')
  h.shopId.value = 2
  await vue.nextTick()
  pending.resolve({ orderId: 'ORDER_1', shopId: 1, status: 'FAILED' })
  await request
  assert.deepEqual(calls, [['ORDER_1', 1]])
  assert.equal(h.s.queriedOrder.value, '')
  assert.equal(h.s.row.value, null)
  assert.equal(h.s.canTrigger.value, false)
})

test('a late settings read cannot replace a newer result in the same shop', async () => {
  const old = deferred()
  let reads = 0
  const h = page('views/bar/fulfillment/index.vue', 'loadSettings, savedEnabled, settingsReady', {}, {
    getOrderGrantSettings: async shop => ++reads === 1 ? old.promise : { shopId: shop, autoEnabled: true }
  })
  const pending = h.s.loadSettings()
  await h.s.loadSettings()
  old.resolve({ shopId: 1, autoEnabled: false })
  await pending
  assert.equal(h.s.settingsReady.value, true)
  assert.equal(h.s.savedEnabled.value, true)
})

test('order confirmation rechecks shop and write permission before any grant request', async () => {
  let writes = 0
  const confirmation = deferred()
  const h = page('views/bar/fulfillment/index.vue', 'queryOrder, trigger, canTrigger', {
    getOrderGrant: async () => null,
    triggerOrderGrant: async () => { writes++; return 1 }
  }, { getOrderGrantSettings: async shop => ({ shopId: shop, autoEnabled: true }) })
  await h.s.queryOrder('ORDER_2')
  assert.equal(h.s.canTrigger.value, true)
  h.io.confirm = () => confirmation.promise
  const pending = h.s.trigger()
  h.shopId.value = 2
  await vue.nextTick()
  confirmation.resolve(true)
  await pending
  assert.equal(writes, 0)
  await h.s.queryOrder('ORDER_3')
  h.allowed.delete('bar:asset:write')
  await h.s.trigger()
  assert.equal(writes, 0)
})

test('daily close date arrays are decoded and failed reads cannot enable writes', async () => {
  let writes = 0, fail = true
  const h = page('views/bar/settlement/index.vue', 'seasonId, date, loadDays, closeDay, days, daysReady, daysError', {
    getClosedDays: async () => { if (fail) throw Error('offline'); return [[2026, 10, 16]] },
    settleDay: async () => { writes++; return 0 }
  })
  h.s.seasonId.value = 10
  await vue.nextTick()
  await h.s.loadDays()
  assert.equal(h.s.daysReady.value, false)
  assert.equal(h.s.daysError.value, true)
  await h.s.closeDay()
  assert.equal(writes, 0)
  fail = false
  await h.s.loadDays()
  assert.deepEqual(Array.from(h.s.days.value), ['2026-10-16'])
  assert.equal(h.s.daysReady.value, true)
})

test('global schedule write requires global capability and cancels after context switch', async () => {
  let writes = 0
  const confirmation = deferred()
  const h = page('views/bar/settlement/index.vue', 'loadSchedule, updateSchedule, scheduleReady, enabled, cron', {
    getSchedule: async () => ({ enabled: false, cron: '0 40 12 * * ?' }),
    getSeasons: async () => [],
    saveSchedule: async () => { writes++; return true }
  })
  await h.s.loadSchedule()
  assert.equal(h.s.scheduleReady.value, true)
  h.globalSchedule.value = false
  await h.s.updateSchedule()
  assert.equal(writes, 0)
  await vue.nextTick()
  h.globalSchedule.value = true
  await vue.nextTick()
  await h.s.loadSchedule()
  h.io.confirm = () => confirmation.promise
  const pending = h.s.updateSchedule()
  h.shopId.value = 2
  await vue.nextTick()
  confirmation.resolve(true)
  await pending
  assert.equal(writes, 0)
})

test('an in-flight order grant reports its source shop after switching context', async () => {
  const response = deferred()
  const h = page('views/bar/fulfillment/index.vue', 'queryOrder, trigger, operationNotice', {
    getOrderGrant: async () => null, triggerOrderGrant: () => response.promise,
  }, { getOrderGrantSettings: async shop => ({ shopId: shop, autoEnabled: true }) })
  await h.s.queryOrder('ORDER_LATE')
  const write = h.s.trigger(); await new Promise(resolve => setImmediate(resolve))
  h.shopId.value = 2; await vue.nextTick()
  response.resolve(1); await write
  assert.match(h.s.operationNotice.value, /门店1订单ORDER_LATE/)
})
test('returning to a shop before a late settings save completes rereads the saved truth', async () => {
  const response = deferred(); let saved = false
  const h = page('views/bar/fulfillment/index.vue', 'loadSettings, saveSettings, autoEnabled, savedEnabled, operationNotice', {}, {
    getOrderGrantSettings: async shop => ({ shopId: shop, autoEnabled: saved }),
    setOrderGrantSettings: async () => { await response.promise; saved = true; return true },
  })
  await h.s.loadSettings(); h.s.autoEnabled.value = true
  const write = h.s.saveSettings(); await new Promise(resolve => setImmediate(resolve))
  h.shopId.value = 2; await vue.nextTick(); h.shopId.value = 1; await vue.nextTick()
  response.resolve(); await write
  assert.equal(h.s.savedEnabled.value, true)
  assert.match(h.s.operationNotice.value, /门店1/)
})
test('global schedule completion after a context switch rereads instead of leaving a stale plan', async () => {
  const response = deferred(); let saved = false
  const h = page('views/bar/settlement/index.vue', 'loadSchedule, updateSchedule, enabled, notice', {
    getSeasons: async () => [],
    getSchedule: async () => ({ enabled: saved, cron: '0 0 12 * * ?', nextFireTime: null }),
    saveSchedule: async () => { await response.promise; saved = true; return true },
  })
  await h.s.loadSchedule(); h.s.enabled.value = true
  const write = h.s.updateSchedule(); await new Promise(resolve => setImmediate(resolve))
  h.shopId.value = 2; await vue.nextTick()
  response.resolve(); await write
  assert.equal(h.s.enabled.value, true)
  assert.match(h.s.notice.value, /全局日结计划保存已返回/)
})
