import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import test from 'node:test'

const dormantRoutes = [
  '/pages-checkout/shop/shop', '/pages-checkout/cart/cart',
  '/pages-user/address/address', '/pages-user/address/add',
  '/pages-user/coupons/coupons', '/pages-user/balance/bill',
  '/pages-score/scoreproduct/list', '/pages-score/scoreproduct/detail',
  '/pages-score/scoreproduct/order', '/pages-score/scoreproduct/orderDetail',
  '/pages-score/scoreproduct/confirm',
]

async function fixture(name) {
  const storage = new Map(), navigation = []
  const state = { route: 'pages/index/index', options: {}, backFails: false }
  globalThis.getCurrentPages = () => [{ route: state.route, options: state.options }]
  globalThis.uni = {
    getStorageSync: key => storage.get(key),
    setStorageSync: (key, value) => storage.set(key, value),
    removeStorageSync: key => storage.delete(key),
    navigateBack(options) {
      navigation.push({ method: 'back' })
      if (state.backFails) options?.fail?.({ errMsg: 'no previous page' })
    },
    switchTab: options => navigation.push({ method: 'tab', url: options.url }),
    redirectTo: options => navigation.push({ method: 'redirect', url: options.url }),
  }
  const api = await import(`../utils/login-redirect.js?scope=${name}`)
  return { api, storage, navigation, state }
}

async function registeredRoutes() {
  const pages = JSON.parse(await readFile(new URL('../pages.json', import.meta.url), 'utf8'))
  return [...pages.pages.map(p => `/${p.path}`), ...pages.subPackages.flatMap(pack => pack.pages.map(p => `/${pack.root}/${p.path}`))]
}

test('dormant commerce pages are excluded from the active package and saved login destinations', async () => {
  const routes = await registeredRoutes()
  const run = await fixture('dormant')
  for (const route of dormantRoutes) {
    assert.equal(routes.includes(route), false, `${route} is still registered`)
    run.state.route = route.slice(1)
    assert.equal(run.api.rememberLoginRedirect(), '', route)
    run.storage.set('login_redirect', `${route}?legacy=1`)
    run.navigation.length = 0
    run.api.restoreAfterLogin()
    assert.deepEqual(run.navigation, [{ method: 'tab', url: '/pages/index/index' }], route)
    assert.equal(run.storage.has('login_redirect'), false)
  }
})

test('every active non-login page can restore its own exact route, including the guarded staff page', async () => {
  const run = await fixture('active')
  const tabs = new Set(['/pages/index/index', '/pages/menu/menu', '/pages/ranks/index', '/pages/mine/mine'])
  for (const route of await registeredRoutes()) {
    if (route === '/pages-user/login/login') continue
    run.state.route = route.slice(1)
    run.state.options = { context: '保留查询参数' }
    const expected = `${route}?context=${encodeURIComponent('保留查询参数')}`
    assert.equal(run.api.rememberLoginRedirect(), expected, route)
    run.navigation.length = 0
    run.api.restoreAfterLogin()
    assert.deepEqual(run.navigation, [{ method: tabs.has(route) ? 'tab' : 'redirect', url: tabs.has(route) ? route : expected }], route)
  }
})

test('unsafe saved redirects and a direct cold login recover to an active page', async () => {
  const run = await fixture('fallback')
  for (const value of ['https://outside.example/path', '//outside.example/path', '/pages-bar/scan/index\\evil', '/pages-user/login/login', '/pages-unknown/index']) {
    run.storage.set('login_redirect', value)
    run.navigation.length = 0
    run.api.restoreAfterLogin()
    assert.deepEqual(run.navigation, [{ method: 'tab', url: '/pages/index/index' }])
    assert.equal(run.storage.has('login_redirect'), false)
  }
  run.navigation.length = 0
  run.storage.set('login_redirect', '')
  run.api.restoreAfterLogin()
  assert.equal(run.storage.has('login_redirect'), false)
  assert.deepEqual(run.navigation, [{ method: 'back' }])
  run.navigation.length = 0
  run.api.restoreAfterLogin()
  assert.deepEqual(run.navigation, [{ method: 'back' }])
  run.navigation.length = 0
  run.state.backFails = true
  run.api.restoreAfterLogin()
  assert.deepEqual(run.navigation, [{ method: 'back' }, { method: 'tab', url: '/pages/index/index' }])
})
