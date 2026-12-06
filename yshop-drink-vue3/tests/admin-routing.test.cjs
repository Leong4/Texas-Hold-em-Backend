const { test } = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const vm = require('node:vm')
const ts = require('typescript')
const { createRouter, createMemoryHistory } = require('vue-router')

function loadGenerateRoute() {
  const filename = path.join(__dirname, '../src/utils/routerHelper.ts')
  let source = fs.readFileSync(filename, 'utf8').replace(/^import .*$/gm, '')
  source = source.replace(
    "const modules = import.meta.glob('../views/**/*.{vue,tsx}')",
    `const modules = {
      '../views/bar/index.vue': () => Promise.resolve({}),
      '../views/bar/season/index.vue': () => Promise.resolve({}),
      '../views/bar/legacy/index.vue': () => Promise.resolve({}),
      '../views/system/index.vue': () => Promise.resolve({})
    }`
  )
  source = source.replace(
    "export const Layout = () => import('@/layout/Layout.vue')",
    'export const Layout = () => Promise.resolve({})'
  )
  const code = ts.transpileModule(source + '\nthis.generateRoute = generateRoute', {
    compilerOptions: { target: ts.ScriptTarget.ES2020, module: ts.ModuleKind.CommonJS }
  }).outputText
  const context = vm.createContext({
    exports: {},
    isUrl: (value) => /^https?:\/\//i.test(value)
  })
  vm.runInContext(code, context)
  return context.generateRoute
}

const generateRoute = loadGenerateRoute()

test('relative root menu path is normalized before Vue Router registration', () => {
  const routes = generateRoute([
    {
      id: 6000,
      parentId: 0,
      path: 'bar',
      name: '酒馆管理',
      component: '',
      redirect: '',
      visible: true,
      keepAlive: true
    }
  ])

  assert.equal(routes[0].path, '/bar')
  const router = createRouter({ history: createMemoryHistory(), routes: [] })
  assert.doesNotThrow(() => router.addRoute(routes[0]))
  assert.equal(router.getRoutes().some((route) => route.path === '/bar'), true)
})

test('relative children stay relative while absolute children and external links are preserved', () => {
  const routes = generateRoute([
    {
      id: 6000,
      parentId: 0,
      path: 'bar',
      name: '酒馆管理',
      component: '',
      redirect: '',
      visible: true,
      keepAlive: true,
      children: [
        {
          id: 6010,
          parentId: 6000,
          path: 'season',
          name: '赛季',
          component: 'bar/season/index',
          redirect: '',
          visible: true,
          keepAlive: true
        },
        {
          id: 6011,
          parentId: 6000,
          path: '/legacy',
          name: '旧版页面',
          component: 'bar/legacy/index',
          redirect: '',
          visible: true,
          keepAlive: true
        },
        {
          id: 6012,
          parentId: 6000,
          path: 'https://example.com/help',
          name: '帮助中心',
          component: '',
          redirect: '',
          visible: true,
          keepAlive: true
        }
      ]
    },
    {
      id: 1,
      parentId: 0,
      path: '/system',
      name: '系统管理',
      component: '',
      redirect: '',
      visible: true,
      keepAlive: true
    }
  ])

  const bar = routes.find((route) => route.name === 'Bar')
  const system = routes.find((route) => route.path === '/system')
  assert.ok(bar)
  assert.ok(system)
  assert.equal(bar.path, '/bar')
  assert.equal(system.path, '/system')
  assert.equal(bar.children[0].path, 'season')
  assert.equal(bar.children[1].path, '/legacy')
  assert.equal(bar.children[2].path, '/external-link')
  assert.equal(bar.children[2].children[0].path, 'https://example.com/help')

  const router = createRouter({ history: createMemoryHistory(), routes: [] })
  assert.doesNotThrow(() => {
    routes.forEach((route) => router.addRoute(route))
  })
  assert.equal(router.resolve('/bar/season').matched.length, 2)
  assert.equal(router.getRoutes().some((route) => route.path === '/legacy'), true)
  assert.equal(router.getRoutes().some((route) => route.path === '/system'), true)
})
