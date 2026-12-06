const { test } = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const vm = require('node:vm')
const ts = require('typescript')
const Vue = require('vue')

const root = path.resolve(__dirname, '..')
function execute(source, globals = {}) {
  const context = vm.createContext({ exports: {}, ...globals })
  vm.runInContext(ts.transpileModule(source, {
    compilerOptions: { target: ts.ScriptTarget.ES2020, module: ts.ModuleKind.CommonJS }
  }).outputText, context)
  return context
}
const modules = execute(fs.readFileSync(path.join(root, 'src/views/Home/workbenchModules.ts'), 'utf8')).exports.workbenchModules
const filter = execute(fs.readFileSync(path.join(root, 'src/views/Home/shortcutRoutes.ts'), 'utf8')).exports.getAuthorizedShortcuts
const entries = modules.flatMap(group => group.entries)
const component = () => Promise.resolve({})
const route = entry => ({ path: entry.path, name: entry.path, component })

function panel({ granted = entries.map(route), registered = entries.map(route), permissions = [] } = {}) {
  const authorization = Vue.reactive({ granted, registered })
  const contextLoading = Vue.ref(false), contextError = Vue.ref(''), permissionsRef = Vue.ref(permissions)
  let contextCalls = 0
  const scope = Vue.effectScope()
  const source = fs.readFileSync(path.join(root, 'src/layout/console/useConsoleNavigation.ts'), 'utf8').replace(/^import .*$/gm, '')
  const instance = scope.run(() => execute(source + '\nthis.panel = useConsoleNavigation()', {
    computed: Vue.computed, watch: Vue.watch,
    disabledTavernRoute: path => path === '/shop/web-print', workbenchModules: modules, getAuthorizedShortcuts: filter, otherConsolePages: () => [],
    usePermissionStore: () => ({ get getAddRouters() { return authorization.granted } }),
    useRouter: () => ({ getRoutes: () => authorization.registered }),
    useBarContext: () => ({
      loading: contextLoading, error: contextError,
      loadContext: () => { contextCalls++; return Promise.resolve() },
      // Keep old grants during reload/error deliberately: the navigation must hide them itself.
      hasPermission: permission => permissionsRef.value.includes(permission)
    })
  }).panel)
  return { ...instance, authorization, permissionsRef, contextLoading, contextError,
    contextCalls: () => contextCalls, stop: () => scope.stop() }
}

test('one catalog covers the mini program operational areas without merging asset meanings', () => {
  assert.deepEqual(Array.from(modules, group => group.id), ['menu', 'orders', 'watercards', 'grants', 'tables', 'ranks', 'member', 'settings'])
  assert.equal(new Set(entries.map(entry => entry.path)).size, entries.length)
  for (const target of ['/mall/product/store-product', '/mall/order/store-order', '/bar/tables', '/bar/competition', '/bar/members', '/bar/wine', '/bar/fulfillment']) {
    assert.ok(entries.some(entry => entry.path === target))
  }
  assert.match(entries.find(entry => entry.path === '/mall/coupons').description, /与入场券分别管理/)
  assert.match(entries.find(entry => entry.path === '/mall/product/store-product').label, /水卡兑换价/)
})

test('registered but ungranted routes never become workbench links or trigger bar context requests', async () => {
  const product = entries.find(entry => entry.path === '/mall/product/store-product')
  const h = panel({ granted: [route(product)] })
  try {
    assert.deepEqual(Array.from(h.visibleGroups.value.flatMap(group => group.entries), e => e.path), [product.path])
    assert.equal(h.contextCalls(), 0)
    h.authorization.granted = []
    await Vue.nextTick()
    assert.equal(h.visibleGroups.value.length, 0)
  } finally { h.stop() }
})

test('bar routes require both current menu registration and business permission, fail closed during reload/error', async () => {
  const h = panel({ permissions: ['bar:wine:read'] })
  const barPaths = () => Array.from(h.visibleGroups.value.flatMap(group => group.entries).filter(e => e.path.startsWith('/bar/')), e => e.path)
  try {
    assert.equal(h.contextCalls(), 1)
    assert.deepEqual(barPaths(), ['/bar/wine'])
    h.contextLoading.value = true
    assert.deepEqual(barPaths(), [])
    h.contextLoading.value = false
    h.contextError.value = 'offline'
    assert.deepEqual(barPaths(), [])
    assert.ok(h.visibleGroups.value.some(group => group.id === 'menu'), 'bar context failure cannot hide authorized mall operations')
    h.contextError.value = ''
    h.permissionsRef.value = ['bar:table:write', 'bar:rule:read']
    assert.deepEqual(barPaths(), ['/bar/tables', '/bar/competition'])
    h.authorization.registered = h.authorization.registered.filter(r => r.path !== '/bar/tables')
    await Vue.nextTick()
    assert.deepEqual(barPaths(), ['/bar/competition'])
  } finally { h.stop() }
})

test('home and operations use the same new console overview and permissions catalog', () => {
  const home = fs.readFileSync(path.join(root, 'src/views/Home/Index.vue'), 'utf8')
  const operations = fs.readFileSync(path.join(root, 'src/views/bar/operations/index.vue'), 'utf8')
  const overview = fs.readFileSync(path.join(root, 'src/views/river-console/Overview.vue'), 'utf8')
  assert.match(home, /<ConsoleOverview/)
  assert.match(operations, /<ConsoleOverview/)
  assert.match(overview, /<PanelGroupT/)
  assert.match(overview, /<details v-if="canViewPlatformStats"/)
  assert.ok(overview.indexOf('<PanelGroupT') < overview.indexOf('<details v-if="canViewPlatformStats"'))
  assert.match(overview, /按付款时间统计，未扣退款/)
})
