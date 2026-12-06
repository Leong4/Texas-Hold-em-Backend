import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import test from 'node:test'
import { createRequire } from 'node:module'
import vm from 'node:vm'

const require = createRequire(import.meta.url)
const vue = require('vue')
const pinia = require('pinia')

// F-L5-001: the isLogin getter used to read storage without any reactive
// dependency, so Vue cached the launch-time answer for the whole app lifetime
// and the order-page guard pushed the login page even though storage held a
// valid token. These tests run the real store/store.js source inside real
// Pinia + Vue to lock in the reactive behaviour.

const stripImports = source => source.replace(/^import[\s\S]*?from\s+['"][^'"]+['"]\s*;?/gm, '')
  .replace(/^export\s+/gm, '')

function sessionHarness({ storage = new Map(), onSessionCleared = () => {} } = {}) {
  const routes = []
  globalThis.uni = {
    getStorageSync: key => storage.get(key),
    setStorageSync: (key, value) => storage.set(key, value),
    removeStorageSync: key => storage.delete(key),
    redirectTo: options => routes.push(options.url),
  }
  globalThis.getCurrentPages = () => [{ route: 'pages/order/order', options: {} }]
  const cookie = {
    get: key => storage.get(key),
    set: (key, value) => storage.set(key, value),
    remove: key => storage.delete(key),
    has: key => storage.has(key),
  }

  let source = readFileSync(new URL('../store/store.js', import.meta.url), 'utf8')
  source = stripImports(source)
  source += '\nglobalThis.main = useMainStore()'

  const context = vm.createContext({
    defineStore: pinia.defineStore,
    createPinia: pinia.createPinia,
    setActivePinia: pinia.setActivePinia,
    cookie,
    navigateTo: url => routes.push(url),
    onSessionCleared,
  })
  vm.runInContext('const piniaInstance = createPinia(); setActivePinia(piniaInstance)', context)
  vm.runInContext(source, context)
  return { main: context.main, storage, routes }
}

// App.vue wechatMiniLogin failure branch, verbatim semantics: a failed silent
// login resolves with no data and must only touch the openid, never the token.
async function runSilentLoginFailureBranch(main, { session = null } = {}) {
  if (main.isLogin) return null
  if (!session) {
    main.SET_OPENID('')
    return null
  }
  main.SET_OPENID(session.openId)
  if (Object.prototype.hasOwnProperty.call(session, 'userInfo') && session.accessToken) {
    main.SET_MEMBER(session.userInfo)
    main.SET_TOKEN(session.accessToken)
  }
  return session
}

test('a storage token that appears after launch is honored by the order-page guard', async () => {
  const app = sessionHarness()

  // Cold start: storage empty at onLaunch, App.vue evaluates isLogin once.
  app.main.init()
  assert.equal(app.main.isLogin, false, 'getter first evaluation with empty storage')

  // Harness preset: a real server token is written to storage after launch.
  const token = 'r'.repeat(26)
  app.storage.set('accessToken', token)
  assert.equal(app.storage.get('accessToken'), token)

  // The failed silent login may settle at any time; it must not touch storage.
  assert.equal(await runSilentLoginFailureBranch(app.main), null)
  assert.equal(app.storage.get('accessToken'), token)

  // order.vue onLoad: re-sync then evaluate the guard.
  app.main.init()
  assert.equal(app.main.token, token)
  assert.equal(app.main.isLogin, true, 'guard must see the storage token after re-sync')
})

test('a failed silent login never clears a restored token', async () => {
  const token = 's'.repeat(26)
  const app = sessionHarness({ storage: new Map([['accessToken', token], ['userinfo', { id: 7 }]]) })

  app.main.init()
  assert.equal(app.main.token, token)
  assert.equal(app.main.isLogin, true)

  // Failure path settles while the token is already restored.
  assert.equal(await runSilentLoginFailureBranch(app.main), null)
  assert.equal(app.storage.get('accessToken'), token)
  assert.equal(app.storage.get('userinfo').id, 7)
  assert.equal(app.main.isLogin, true)
  assert.equal(app.main.token, token)
})

test('store-driven session changes flip the guard and logout clears both layers', () => {
  const app = sessionHarness()

  // No launch-time false-cache: a store-driven login must turn the guard on.
  app.main.SET_TOKEN('login-token')
  assert.equal(app.storage.get('accessToken'), 'login-token')
  assert.equal(app.main.isLogin, true)

  // logout clears both the reactive state and storage; guard goes false.
  app.main.logout()
  assert.equal(app.storage.has('accessToken'), false)
  assert.equal(app.storage.has('userinfo'), false)
  assert.equal(app.main.token, '')
  assert.equal(app.main.isLogin, false)
  assert.deepEqual(app.routes, ['/pages-user/login/login'])
})

test('a 401 login failure clears storage and the reactive session together', async () => {
  const token = 't'.repeat(26)
  const storage = new Map([['accessToken', token], ['userinfo', { id: 9 }]])
  globalThis.uni = {
    getStorageSync: key => storage.get(key),
    setStorageSync: (key, value) => storage.set(key, value),
    removeStorageSync: key => storage.delete(key),
    redirectTo() {},
  }
  globalThis.getCurrentPages = () => [{ route: 'pages-checkout/pay/pay', options: {} }]
  const redirect = await import('../utils/login-redirect.js?session-guard-401')

  // The store VM must share the same login-redirect module (listener registry).
  const app = sessionHarness({ storage, onSessionCleared: redirect.onSessionCleared })
  globalThis.getCurrentPages = () => [{ route: 'pages-checkout/pay/pay', options: {} }]
  app.main.init()
  assert.equal(app.main.isLogin, true)

  redirect.handleLoginFailure()

  assert.equal(storage.has('accessToken'), false)
  assert.equal(storage.has('userinfo'), false)
  assert.equal(storage.get('login_redirect'), '/pages-checkout/pay/pay')
  assert.equal(app.main.token, '', 'reactive token must follow the storage clear')
  assert.equal(Object.keys(app.main.member).length, 0, 'reactive member must follow the storage clear')
  assert.equal(app.main.isLogin, false, 'guard must turn off immediately after a 401 clear')
})

test('setAccessToken keeps storage and the reactive token in sync', () => {
  const app = sessionHarness()
  app.main.setAccessToken('synced-token')
  assert.equal(app.storage.get('accessToken'), 'synced-token')
  assert.equal(app.main.token, 'synced-token')
  assert.equal(app.main.isLogin, true)
})
