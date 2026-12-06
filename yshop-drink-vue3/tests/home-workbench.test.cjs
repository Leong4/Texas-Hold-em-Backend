const { test } = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const vm = require('node:vm')
const ts = require('typescript')
const { createRouter, createMemoryHistory } = require('vue-router')

function loadShortcutFilter() {
  const filename = path.join(__dirname, '../src/views/Home/shortcutRoutes.ts')
  const source = fs.readFileSync(filename, 'utf8')
  const code = ts.transpileModule(source, {
    compilerOptions: { target: ts.ScriptTarget.ES2020, module: ts.ModuleKind.CommonJS }
  }).outputText
  const context = vm.createContext({ exports: {} })
  vm.runInContext(code, context)
  return context.exports.getAuthorizedShortcuts
}

function loadIndexScript(api, { allowed = true, superAdmin = true, barPermission = true } = {}) {
  const filename = path.join(__dirname, '../src/views/river-console/PlatformReport.vue')
  const file = fs.readFileSync(filename, 'utf8')
  const source = file.match(/<script setup lang="ts">([\s\S]*?)<\/script>/)[1]
    .replace(/^import .*$/gm, '')
  const code = ts.transpileModule(source + '\nthis.home = { count, loading, error, getData, canViewPlatformStats }', {
    compilerOptions: { target: ts.ScriptTarget.ES2020, module: ts.ModuleKind.CommonJS }
  }).outputText
  const context = vm.createContext({
    exports: {},
    ref: (value) => ({ value }),
    computed: (getter) => ({ value: getter() }),
    watch: () => {},
    onMounted: () => {},
    StoreOrderApi: api,
    useUserStore: () => ({getPermissions: allowed ? ['order:store-order:query'] : [], getRoles: superAdmin ? ['super_admin'] : ['staff']}),
    canReadPlatformReport: (permissions, roles) => permissions.includes('order:store-order:query') && roles.some(r => ['admin','super_admin'].includes(r)),
    checkPermi: (value) => {
      if (!Array.isArray(value)) return false
      const granted = new Set()
      if (allowed === true) granted.add('order:store-order:query')
      if (barPermission === true) granted.add('bar:asset:read')
      return value.every(p => granted.has(p))
    },
    checkRole: (value) => Array.isArray(value) && value.includes('super_admin') === (superAdmin === true)
  })
  vm.runInContext(code, context)
  return { file, home: context.home }
}

test('workbench shortcuts require a granted leaf page and an exact registered route', () => {
  const component = () => Promise.resolve({})
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      {
        path: '/mall',
        name: 'Mall',
        component,
        children: [
          {
            path: 'product',
            name: 'ProductGroup',
            component,
            children: [{ path: 'store-product', name: 'StoreProductPage', component }]
          }
        ]
      },
      {
        path: '/directory',
        name: 'Directory',
        component,
        children: [{ path: 'entry', name: 'DirectoryEntry', component }]
      },
      { path: '/404', name: 'NoFound', component },
      { path: '/:pathMatch(.*)*', name: '404Page', component },
      { path: '/registered-only', name: 'RegisteredOnly', component }
    ]
  })
  const authorizedRoutes = [
    {
      path: '/mall',
      name: 'Mall',
      component,
      children: [
        {
          path: 'product',
          name: 'ProductGroup',
          component,
          children: [{ path: 'store-product', name: 'StoreProductPage', component }]
        }
      ]
    },
    {
      path: '/directory',
      name: 'Directory',
      component
    },
    { path: '/404', name: 'NoFound', component },
    { path: '/:pathMatch(.*)*', name: '404Page', component },
    { path: '/not-registered', name: 'NotRegistered', component }
  ]
  const shortcuts = [
    { path: '/mall', label: '目录', icon: 'ep:folder' },
    { path: '/mall/product', label: '目录', icon: 'ep:folder' },
    { path: '/mall/product/store-product', label: '商品管理', icon: 'ep:goods' },
    { path: '/directory', label: '目录', icon: 'ep:folder' },
    { path: '/404', label: '404', icon: 'ep:warning' },
    { path: '/:pathMatch(.*)*', label: '兜底路由', icon: 'ep:warning' },
    { path: '/not-registered', label: '未注册页面', icon: 'ep:warning' },
    { path: '/registered-only', label: '未授权页面', icon: 'ep:warning' }
  ]

  const visible = loadShortcutFilter()(shortcuts, authorizedRoutes, router.getRoutes())

  assert.deepEqual(Array.from(visible, (item) => item.path), ['/mall/product/store-product'])
})

test('workbench count starts empty, shows request failure, and retry recovers from the same API', async () => {
  const calls = []
  const response = {
    todayPrice: 12,
    todayCount: 2,
    proPrice: 30,
    proCount: 4,
    monthPrice: 100,
    monthCount: 9,
    lastWeekCount: 6,
    lastWeekPrice: 50,
    userCount: 21,
    orderCount: 18,
    priceCount: 200,
    goodsCount: 15
  }
  let fail = true
  const api = {
    getShopCount: async () => {
      calls.push('getShopCount')
      if (fail) throw Error('offline')
      return response
    }
  }
  const { file, home } = loadIndexScript(api)

  assert.equal(home.count.value, null)
  assert.equal(home.loading.value, true)
  assert.equal(home.error.value, false)

  const initialRequest = home.getData()
  await home.getData()
  await initialRequest
  assert.equal(home.count.value, null)
  assert.equal(home.loading.value, false)
  assert.equal(home.error.value, true)
  assert.deepEqual(calls, ['getShopCount'])

  fail = false
  await home.getData()
  assert.equal(home.loading.value, false)
  assert.equal(home.error.value, false)
  assert.deepEqual(JSON.parse(JSON.stringify(home.count.value)), response)
  assert.deepEqual(calls, ['getShopCount', 'getShopCount'])
  assert.match(file, /v-if="loading"[\s\S]*role="status"/)
  assert.equal(home.canViewPlatformStats, true)
  assert.match(file, /v-else-if="error"[\s\S]*role="alert"[\s\S]*@click="getData"/)
  assert.match(file, /上周订单数/)
})

test('platform stats are hidden and never requested without order query permission', async () => {
  const calls = []
  const api = {
    getShopCount: async () => {
      calls.push('getShopCount')
      return {}
    }
  }
  const { file, home } = loadIndexScript(api, { allowed: false })

  assert.equal(home.canViewPlatformStats, false)
  await home.getData()
  assert.deepEqual(calls, [])
  assert.match(file, /v-if="canViewPlatformStats"/)
  assert.match(file, /未开通统计权限/)
})

test('ordinary order-query permission never requests platform-wide aggregates', async () => {
  let calls = 0
  const { home } = loadIndexScript({ getShopCount: async () => { calls++; return {} } }, { superAdmin: false })
  assert.equal(home.canViewPlatformStats, false)
  await home.getData()
  assert.equal(calls, 0)
})
