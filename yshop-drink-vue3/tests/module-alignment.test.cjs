const test = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const vm = require('node:vm')
const ts = require('typescript')

const root = path.join(__dirname, '..')

function load(file) {
  const source = fs.readFileSync(path.join(root, file), 'utf8').replace(/^import .*$/gm, '')
  const context = vm.createContext({ exports: {} })
  vm.runInContext(ts.transpileModule(source, {
    compilerOptions: { target: ts.ScriptTarget.ES2020, module: ts.ModuleKind.CommonJS }
  }).outputText, context)
  return context.exports
}

test('alignment links exist only for exact routes present in visibleGroups', () => {
  const { moduleCatalog, alignModuleCatalog } = load('src/views/river-console/moduleCatalog.ts')
  const visible = [{ path: '/mall/coupons', label: '优惠券设置与发放' }]
  const rows = alignModuleCatalog(moduleCatalog, visible)
  const coupons = rows.find((row) => row.id === 'coupons')
  const watercards = rows.find((row) => row.id === 'watercards')

  assert.deepEqual(JSON.parse(JSON.stringify(coupons.adminLinks)), [
    { path: '/mall/coupons', label: '优惠券设置与发放' }
  ])
  assert.deepEqual(JSON.parse(JSON.stringify(watercards.adminLinks)), [])
  assert.deepEqual(JSON.parse(JSON.stringify(rows.find((row) => row.id === 'finance').adminLinks)), [])
})

test('unintegrated modules remain read-only placeholders with no admin route', () => {
  const { moduleCatalog } = load('src/views/river-console/moduleCatalog.ts')
  const placeholders = moduleCatalog.filter((item) => item.status === 'not-integrated')

  for (const id of ['finance', 'inventory-ops', 'staff-writes', 'template-transfer', 'member-tags', 'miniapp-decoration']) {
    const item = placeholders.find((entry) => entry.id === id)
    assert.ok(item, `${id} should be documented as not integrated`)
    assert.deepEqual(JSON.parse(JSON.stringify(item.adminRoutePaths)), [])
  }

  const page = fs.readFileSync(path.join(root, 'src/views/river-console/ModuleAlignment.vue'), 'utf8')
  assert.doesNotMatch(page, /@\/api\//)
  assert.doesNotMatch(page, /<el-button|<button\b/)
  assert.match(page, /预约、排队、打印、外卖、自取及多店入口继续关闭/)
  assert.match(page, /v-if="item\.adminLinks\.length"[\s\S]*?<router-link v-for="entry in item\.adminLinks"/)
})

test('asset units and order statistic limits stay explicit in the registry', () => {
  const { moduleCatalog } = load('src/views/river-console/moduleCatalog.ts')
  const orders = moduleCatalog.find((item) => item.id === 'orders')
  const assets = moduleCatalog.find((item) => item.id === 'watercards')

  assert.match(orders.boundary, /北京时间自然日/)
  assert.match(orders.boundary, /未扣退款/)
  assert.match(orders.units, /payPrice \/ totalPrice：元/)
  assert.match(orders.units, /todayRevenueFen：分/)
  assert.match(orders.units, /drinkCardTenthsPayable：十分之一张/)
  assert.match(moduleCatalog.find((item) => item.id === 'finance').units, /商城订单.*：元/)
  assert.match(assets.units, /DRINK_CARD：十分之一张/)
  assert.match(assets.units, /人民币分/)
  assert.match(assets.units, /TICKET：张/)
  assert.match(assets.boundary, /酒馆钱包与商城余额不是同一账本/)
})

test('console comparison is a login-guarded static layout route and only that route opens', () => {
  const routeSource = fs.readFileSync(path.join(root, 'src/router/modules/remaining.ts'), 'utf8')
  const permissionSource = fs.readFileSync(path.join(root, 'src/permission.ts'), 'utf8')
  const consoleSource = fs.readFileSync(path.join(root, 'src/layout/RiverConsole.vue'), 'utf8')
  const featureSource = load('src/layout/console/tavernFeatures.ts')

  assert.match(routeSource, /path: '\/console\/modules'[\s\S]*?component: Layout[\s\S]*?component: \(\) => import\('\@\/views\/river-console\/ModuleAlignment\.vue'\)[\s\S]*?meta: \{[\s\S]*?hidden: true/)
  assert.doesNotMatch(routeSource.slice(routeSource.indexOf("path: '/console/modules'"), routeSource.indexOf("path: '/user'")), /ignoreAuth/)
  assert.match(permissionSource, /router\.beforeEach[\s\S]*?if \(getAccessToken\(\)\)[\s\S]*?next\(`\/login\?redirect=/)
  assert.match(consoleSource, /to="\/console\/modules"[\s\S]*?小程序与业务对照/)
  assert.doesNotMatch(consoleSource, /console-nav-count/)
  assert.equal(featureSource.enabledTavernRoute('/console/modules', []), true)
  assert.equal(featureSource.enabledTavernRoute('/console/modules/anything', []), false)
  assert.equal(featureSource.enabledTavernRoute('/system/unconfigured', []), false)
})

test('overview order is metrics, real work, authorized shortcuts, tables, then directory', () => {
  const overview = fs.readFileSync(path.join(root, 'src/views/river-console/Overview.vue'), 'utf8')
  const order = ['overview-metrics', 'overview-queue', 'overview-quick-actions', 'overview-tables', 'overview-directory']
    .map((needle) => overview.indexOf(needle))

  assert.ok(order.every((index) => index >= 0))
  assert.ok(order.every((index, i) => i === 0 || order[i - 1] < index))
  assert.match(overview, /const quickEntries = computed\(\(\) => quickPaths\.flatMap/)
  assert.match(overview, /:to="entry\.path" class="overview-quick-link"/)
  assert.doesNotMatch(overview, /制作中/)
})
