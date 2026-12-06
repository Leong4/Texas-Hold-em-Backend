const test = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs'), path = require('node:path'), vm = require('node:vm')
const ts = require('typescript'), Vue = require('vue')
const root = path.join(__dirname, '..')
function load(file, globals = {}) {
  const source = fs.readFileSync(path.join(root, file), 'utf8').replace(/^import .*$/gm, '')
  const context = vm.createContext({ exports: {}, ...globals })
  vm.runInContext(ts.transpileModule(source, { compilerOptions: { target: ts.ScriptTarget.ES2020, module: ts.ModuleKind.CommonJS } }).outputText, context)
  return context.exports
}
const snapshot = shopId => ({ shopId, mallShopId: shopId + 100, statDate: '2026-10-19', todayOrders: 3, paidToday: 2, pendingFulfillment: 1, refunding: 0, todayRevenueFen: 1250 })
const tick = async () => { await Vue.nextTick(); await new Promise(resolve => setImmediate(resolve)) }
function harness(api = {}, extra = {}) {
  const requests = [], scope = Vue.effectScope()
  const input = { userId: Vue.ref(11), shopId: Vue.ref(1), ready: Vue.ref(true), canReadStats: Vue.ref(true), canReadTables: Vue.ref(true), ...extra }
  const mod = load('src/views/river-console/useOverview.ts', { ref: Vue.ref, watch: Vue.watch, onScopeDispose: Vue.onScopeDispose,
    setInterval, clearInterval,
    getShopOrderCount: shop => { requests.push(['stats', shop]); return api.stats ? api.stats(shop) : Promise.resolve(snapshot(shop)) },
    getTables: shop => { requests.push(['tables', shop]); return api.tables ? api.tables(shop) : Promise.resolve([]) }
  })
  const state = scope.run(() => mod.useOverview(input))
  return { mod, state, input, requests, stop: () => scope.stop() }
}
test('snapshot uses explicit authorized shop and exact fen, rejects wrong scope and unsafe amounts', async () => {
  const h = harness(); await tick()
  try {
    assert.equal(JSON.stringify(h.requests), JSON.stringify([['stats', 1], ['tables', 1]]))
    assert.equal(h.mod.displayFen(h.state.stats.value.todayRevenueFen), '¥12.50')
    assert.equal(h.mod.displayFen(null), '—')
    assert.equal(h.mod.displayCount(-1), '—')
    assert.throws(() => h.mod.validateSnapshot(snapshot(2), 1))
    assert.throws(() => h.mod.validateSnapshot({ ...snapshot(1), todayRevenueFen: .1 }, 1))
    assert.throws(() => h.mod.validateSnapshot({ ...snapshot(1), paidToday: undefined }, 1))
    assert.throws(() => h.mod.validateSnapshot({ ...snapshot(1), mallShopId: null }, 1))
  } finally { h.stop() }
})
test('logout, shop change and permission revocation discard late responses and clear old scope', async () => {
  const waiting = []
  const h = harness({ stats: shop => new Promise(resolve => waiting.push({ shop, resolve })) })
  try {
    h.input.shopId.value = 2; await tick()
    assert.equal(h.state.stats.value, null)
    waiting[0].resolve(snapshot(1)); await tick()
    assert.equal(h.state.stats.value, null)
    waiting[1].resolve(snapshot(2)); await tick()
    assert.equal(h.state.stats.value.shopId, 2)
    h.input.canReadStats.value = false; await tick()
    assert.equal(h.state.stats.value, null)
    h.input.userId.value = 0; await tick()
    const n = h.requests.length; await h.state.refresh()
    assert.equal(h.requests.length, n)
    assert.equal(h.state.tables.value, null)
  } finally { h.stop() }
})
test('no requests without ready context, and one failed area does not erase another successful area', async () => {
  const h = harness({ stats: async () => { throw Error('offline') }, tables: async () => [{ id: 1, tableCode: 'T1', name: '一号桌', seats: [] }] })
  try {
    await tick()
    assert.equal(h.state.stats.value, null)
    assert.ok(h.state.statsError.value)
    assert.equal(h.state.tables.value.length, 1)
    h.input.ready.value = false
    const n = h.requests.length; await h.state.refresh()
    assert.equal(h.requests.length, n)
    assert.equal(h.state.statsError.value, '')
    assert.equal(h.state.tables.value, null)
  } finally { h.stop() }
})
test('duplicate table codes and ambiguous seat configurations fail closed', async () => {
  const h = harness({ tables: async () => [{ id: 1, tableCode: 'T1', seats: [] }, { id: 2, tableCode: 'T1', seats: [] }] })
  try {
    await tick(); assert.equal(h.state.tables.value, null); assert.ok(h.state.tablesError.value)
    const seats = h.mod.tableSeatStates({ seats: [{ seatNo: 1, status: 1 }, { seatNo: 2, status: 0 }, { seatNo: 2, status: 0 }, { seatNo: 3, status: 8 }] })
    assert.equal(seats.length, 0)
  } finally { h.stop() }
})
test('overview includes T3 and custom tables, counts actual seats and retains occupied tables', async () => {
  const seats = Array.from({ length: 6 }, (_, index) => ({ seatNo: index + 1, status: index === 0 ? 1 : 0 }))
  const h = harness({ tables: async () => [
    { id: 10, tableCode: 'T10', status: 1, seats },
    { id: 3, tableCode: 'T3', status: 1, seats },
    { id: 1, tableCode: 'T1', status: 0, seats },
    { id: 20, tableCode: 'LOUNGE-1', status: 0, seats }
  ] })
  try {
    await tick()
    assert.deepEqual(Array.from(h.state.tables.value, row => row.tableCode), ['LOUNGE-1', 'T1', 'T3', 'T10'])
    assert.equal(h.mod.tableSeatStates(h.state.tables.value[1]).length, 6)
    assert.equal(h.mod.tableSeatStates(h.state.tables.value[1])[0].state, 'occupied')
    assert.equal(h.mod.tableSeatStates({ seats: [] }).length, 0)
    assert.equal(h.mod.tableSeatStates({ seats: [{ seatNo: 21, status: 0 }] }).length, 0)
    assert.equal(h.mod.tableSeatStates({ seats: [{ seatNo: 10, status: 0 }] }).length, 0)
  } finally { h.stop() }
})
test('unmount invalidates in-flight requests', async () => {
  let release; const h = harness({ stats: () => new Promise(resolve => { release = resolve }) })
  h.stop(); release(snapshot(1)); await tick(); assert.equal(h.state.stats.value, null)
})
test('auto refresh polls silently on interval, keeps last data through failures, stops when toggled off', async () => {
  const { mock } = require('node:test')
  let failing = false
  mock.timers.enable({ apis: ['setInterval'] })
  const h = harness({
    stats: async () => { if (failing) throw Error('offline'); return snapshot(1) },
    tables: async () => [{ id: 1, tableCode: 'T1', name: '一号桌', seats: [{ seatNo: 1, status: 1 }] }]
  }, { autoRefresh: Vue.ref(true), autoIntervalMs: 1000 })
  try {
    await tick()
    const initial = h.requests.length
    assert.equal(h.state.updatedAt.value !== '', true)
    mock.timers.tick(1000); await tick()
    assert.ok(h.requests.length > initial, 'interval should trigger silent poll')
    const afterPoll = h.requests.length
    assert.equal(h.state.updatedAt.value !== '', true)
    failing = true
    mock.timers.tick(1000); await tick()
    assert.ok(h.requests.length > afterPoll, 'poll continues after failure')
    assert.equal(h.state.stats.value?.shopId, 1, 'silent failure keeps last snapshot')
    assert.equal(h.state.tables.value?.length, 1, 'silent failure keeps last tables')
    assert.equal(h.state.statsError.value, '', 'silent failure raises no error banner')
    failing = false
    // 关闭开关：定时器撤销，之后推进时间不再产生请求
    h.input.autoRefresh.value = false; await tick()
    const beforeOff = h.requests.length
    mock.timers.tick(5000); await tick()
    assert.equal(h.requests.length, beforeOff, 'no requests after toggle off')
  } finally { h.stop(); mock.timers.reset() }
})
test('auto refresh stays off until ready and both read permissions exist', async () => {
  const { mock } = require('node:test')
  mock.timers.enable({ apis: ['setInterval'] })
  const h = harness({}, { autoRefresh: Vue.ref(true), autoIntervalMs: 1000, ready: Vue.ref(false) })
  try {
    await tick()
    const before = h.requests.length
    mock.timers.tick(5000); await tick()
    assert.equal(h.requests.length, before, 'no polling without ready context')
    h.input.ready.value = true; await tick()
    const afterReady = h.requests.length
    assert.ok(afterReady > before, 'manual refresh watcher fires on ready')
    mock.timers.tick(1000); await tick()
    assert.ok(h.requests.length > afterReady, 'polling starts once ready')
  } finally { h.stop(); mock.timers.reset() }
})
test('additional navigation retains only granted, registered, visible internal leaves', () => {
  const filter = load('src/views/Home/shortcutRoutes.ts').getAuthorizedShortcuts
  const { otherConsolePages } = load('src/layout/console/navigation.ts', { getAuthorizedShortcuts: filter })
  const component = () => {}, page = (path, name = path, meta = {}) => ({ path, name, component, meta })
  const routes = [page('/settings/users'), page('/settings/hidden', undefined, { hidden: true }), page('/detail/:id'), page('/bar/unmapped'), page('//foreign.test'), page('/404'), page('/only-registered'), page('/known')]
  const granted = routes.filter(r => r.path !== '/only-registered')
  const visible = otherConsolePages(granted, routes, ['/known'])
  assert.equal(JSON.stringify(visible.map(r => r.path)), JSON.stringify(['/settings/users']))
})

// Preserve the actual legacy admin alias and require both role and permission.
test('platform entry and report share the exact role/permission policy', () => {
  const { canReadPlatformReport } = load('src/layout/console/reportPermissions.ts')
  for (const role of ['admin', 'super_admin']) {
    assert.equal(canReadPlatformReport(['order:store-order:query'], [role]), true)
    assert.equal(canReadPlatformReport(['*:*:*'], [role]), true)
    assert.equal(canReadPlatformReport([], [role]), false)
  }
  assert.equal(canReadPlatformReport(['*:*:*'], ['staff']), false)
  assert.equal(canReadPlatformReport(['order:store-order:query'], []), false)
  for (const file of ['Overview.vue', 'PlatformReport.vue']) {
    assert.match(fs.readFileSync(path.join(root, 'src/views/river-console', file), 'utf8'), /canReadPlatformReport\(user.getPermissions, user.getRoles\)/)
  }
})
test('logging out while stats are in flight rejects their late result', async () => {
  let release; const h = harness({ stats: () => new Promise(resolve => { release = resolve }) })
  try {
    h.input.userId.value = 0
    release(snapshot(1)); await tick()
    assert.equal(h.state.stats.value, null)
    assert.equal(h.state.tables.value, null)
    assert.equal(h.state.updatedAt.value, '')
  } finally { h.stop() }
})

test('single-store scope rejects empty, ambiguous and stale selections', () => {
  const { hasSingleShop } = load('src/layout/console/singleShop.ts')
  assert.equal(hasSingleShop([{id:1001}], 1001), true)
  for (const [shops,id] of [[[],undefined],[[{id:1001},{id:1002}],1001],[[{id:1001}],1002],[[{id:0}],0],[[{id:1001}],undefined]]) assert.equal(hasSingleShop(shops,id),false)
})

test('unused restaurant and auxiliary console routes are closed without enabling arbitrary registered pages', () => {
  const { enabledTavernRoute, canManuallyGrantAsset } = load('src/layout/console/tavernFeatures.ts')
  assert.equal(enabledTavernRoute('/mall/coupons',['/mall/coupons']),true)
  assert.equal(enabledTavernRoute('/index',[]),true)
  assert.equal(enabledTavernRoute('/user/profile',[]),true)
  for(const page of ['/mall/order/work','/mall/order/store-order/work','/shop/recharge','/shop/web-print','/system/unconfigured','/infra/codegen']) assert.equal(enabledTavernRoute(page,['/shop/web-print']),false)
  assert.equal(canManuallyGrantAsset('DRINK_CARD'),true)
  assert.equal(canManuallyGrantAsset('TICKET'),true)
  assert.equal(canManuallyGrantAsset('BALANCE'),false)
})
