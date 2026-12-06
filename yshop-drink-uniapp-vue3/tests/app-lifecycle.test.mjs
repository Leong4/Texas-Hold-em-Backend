import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import test from 'node:test'
import vm from 'node:vm'

const flush = () => new Promise(resolve => setImmediate(resolve))

function miniLoginService({ apiUrl = '', calls, login = async () => ({ code: 'mini-code' }),
  authSession = async () => ({ openId: 'openid', userInfo: { id: 7 }, accessToken: 'token' }) } = {}) {
  let source = readFileSync(new URL('../utils/mini-login.js', import.meta.url), 'utf8')
  source = source.replace(/^import[\s\S]*?from\s+['"][^'"]+['"]\s*;?/gm, '')
    .replace(/^export\s+/gm, '')
  const context = vm.createContext({ useBrandNavigation: () => {},
    VUE_APP_API_URL: apiUrl,
    userAuthSession: payload => { calls.auth.push(payload); return authSession(payload) },
    uni: { login: options => { calls.login.push(options); return login(options) } },
    console: { warn: (...values) => calls.warnings.push(values) },
  })
  vm.runInContext(source, context)
  return vm.runInContext('getWechatMiniLoginSession', context)
}

function appHarness({ apiUrl = '', main: providedMain = null, getSession: sharedSession = null, login = async () => ({ code: 'mini-code' }),
  authSession = async () => ({ openId: 'openid', userInfo: { id: 7 }, accessToken: 'token' }) } = {}) {
  const hooks = {}
  const calls = { login: [], auth: [], openId: [], member: [], token: [], warnings: [] }
  const main = providedMain || {
    isLogin: false,
    init() {},
    SET_OPENID(value) { calls.openId.push(value) },
    SET_MEMBER(value) { calls.member.push(value) },
    SET_TOKEN(value) { calls.token.push(value); this.isLogin = !!value },
  }
  const getSession = sharedSession || miniLoginService({ apiUrl, calls, login, authSession })
  const sourcePath = new URL('../App.vue', import.meta.url)
  let source = readFileSync(sourcePath, 'utf8').match(/<script setup>([\s\S]*?)<\/script>/)[1]
  source = source.replace(/^import[\s\S]*?from\s+['"][^'"]+['"]\s*;?/gm, '')
  source = source.replace(/\/\/ #ifdef H5[\s\S]*?\/\/ #endif\s*/g, '')

  const context = vm.createContext({ useBrandNavigation: () => {},
    onHide: callback => { hooks.hide = callback },
    onLaunch: callback => { hooks.launch = callback },
    onShow: callback => { hooks.show = callback },
    storeToRefs() {},
    useMainStore: () => main,
    isWeixin: () => false,
    parseQuery: () => ({}),
    cookie: { set() {} },
    getWechatMiniLoginSession: getSession,
    userAuthSession: payload => { calls.auth.push(payload); return authSession(payload) },
    wechatAuth: async () => ({}),
    APP_ID: '',
    VUE_APP_API_URL: apiUrl,
    uni: {
      login: options => { calls.login.push(options); return login(options) },
      getStorageSync() { return '' },
    },
    console: {
      log() {},
      warn: (...values) => calls.warnings.push(values),
      error: (...values) => calls.warnings.push(values),
    },
  })
  vm.runInContext(source, context)
  return { calls, hooks, main, getSession }
}

function loginPageHarness({ apiUrl = '', main = null, getSession: sharedSession = null, login = async () => ({ code: 'mini-code' }),
  authSession = async () => ({ openId: 'openid', userInfo: { id: 7 }, accessToken: 'token' }),
  phoneLogin = async () => null } = {}) {
  const hooks = {}
  const calls = { login: [], auth: [], phoneLogin: [], openId: [], member: [], token: [], warnings: [], toasts: [] }
  main ||= {
    isLogin: false,
    openid: '',
    SET_OPENID(value) { calls.openId.push(value); this.openid = value },
    SET_MEMBER(value) { calls.member.push(value) },
    SET_TOKEN(value) { calls.token.push(value); this.isLogin = !!value },
  }
  const getSession = sharedSession || miniLoginService({ apiUrl, calls, login, authSession })
  let source = readFileSync(new URL('../pages-user/login/login.vue', import.meta.url), 'utf8')
    .match(/<script setup>([\s\S]*?)<\/script>/)[1]
  source = source.replace(/^import[\s\S]*?from\s+['"][^'"]+['"]\s*;?/gm, '')

  const context = vm.createContext({ useBrandNavigation: () => {},
    ref: value => ({ value }),
    computed: getter => ({ get value() { return getter() } }),
    onLoad: callback => { hooks.load = callback },
    onShow: callback => { hooks.show = callback },
    useMainStore: () => main,
    getWechatMiniLoginSession: getSession,
    userAuthSession: payload => { calls.auth.push(payload); return authSession(payload) },
    userLoginForWechatMini: payload => { calls.phoneLogin.push(payload); return phoneLogin(payload) },
    smsSend: async () => null,
    userLogin: async () => null,
    restoreAfterLogin() {},
    util: { isWeixin: () => false },
    testMobible: () => true,
    uni: { login: options => { calls.login.push(options); return login(options) } },
    setTimeout() {},
    console: {
      log() {},
      warn: (...values) => calls.warnings.push(values),
      error: (...values) => calls.warnings.push(values),
    },
  })
  vm.runInContext(source, context)
  return { calls, hooks, main, context }
}

test('app startup does not begin WeChat login without an API base URL', async () => {
  const app = appHarness({ apiUrl: '' })
  app.hooks.launch()
  app.hooks.show()
  await flush()

  assert.equal(app.calls.login.length, 0)
  assert.equal(app.calls.auth.length, 0)
})

test('mini-program login rejects a server result without an OpenID', async () => {
  const calls = { login: [], auth: [], warnings: [] }
  const getSession = miniLoginService({
    apiUrl: 'https://shangshui.online/app-api',
    calls,
    authSession: async () => ({ userInfo: { id: 7 }, accessToken: 'token-fixture' }),
  })

  assert.equal(await getSession(), null)
  assert.equal(calls.login.length, 1)
  assert.equal(calls.auth.length, 1)
})

test('launch and show share one in-flight silent login and keep existing session updates', async () => {
  let resolveAuth
  const pendingAuth = new Promise(resolve => { resolveAuth = resolve })
  const app = appHarness({ apiUrl: 'http://localhost:48081/app-api',
    authSession: () => pendingAuth })

  app.hooks.launch()
  app.hooks.show()
  await flush()
  assert.equal(app.calls.login.length, 1)
  assert.equal(app.calls.auth.length, 1)

  resolveAuth({ openId: 'openid-7', userInfo: { id: 7 }, accessToken: 'token-7' })
  await flush()
  assert.deepEqual(app.calls.openId, ['openid-7'])
  assert.deepEqual(app.calls.member, [{ id: 7 }])
  assert.deepEqual(app.calls.token, ['token-7'])
  assert.equal(app.main.isLogin, true)
  app.hooks.show()
  await flush()
  assert.equal(app.calls.login.length, 1)
  assert.equal(app.calls.auth.length, 1)
})

test('silent login failures are handled instead of becoming unhandled rejections', async () => {
  let authCalls = 0
  const app = appHarness({ apiUrl: 'http://localhost:48081/app-api',
    authSession: async () => {
      authCalls += 1
      if (authCalls === 1) throw new Error('offline')
      return { openId: 'openid-7', userInfo: { id: 7 }, accessToken: 'token-7' }
    } })
  const unhandled = []
  const listener = reason => unhandled.push(reason)
  process.on('unhandledRejection', listener)
  try {
    app.hooks.launch()
    app.hooks.show()
    await flush()
    await flush()
    assert.deepEqual(unhandled, [])
    assert.equal(app.calls.login.length, 1)
    assert.equal(app.calls.auth.length, 1)
    assert.equal(app.calls.warnings.length, 1)

    app.hooks.show()
    await flush()
    await flush()
    assert.deepEqual(unhandled, [])
    assert.equal(app.calls.login.length, 2)
    assert.equal(app.calls.auth.length, 2)
    assert.equal(app.main.isLogin, true)
  } finally {
    process.off('unhandledRejection', listener)
  }
})

test('login page skips WeChat login when no API URL is configured', async () => {
  const page = loginPageHarness({ apiUrl: '' })
  page.hooks.show()
  await flush()

  assert.equal(page.calls.login.length, 0)
  assert.equal(page.calls.auth.length, 0)
})

test('login page handles a rejected automatic WeChat login without an unhandled rejection', async () => {
  const unhandled = []
  const listener = reason => unhandled.push(reason)
  process.on('unhandledRejection', listener)
  try {
    const page = loginPageHarness({
      apiUrl: 'http://localhost:48081/app-api',
      login: async () => { throw new Error('offline') },
    })
    page.hooks.show()
    await flush()
    await flush()

    assert.deepEqual(unhandled, [])
    assert.equal(page.calls.login.length, 1)
    assert.equal(page.calls.auth.length, 0)
    assert.equal(page.calls.warnings.length, 1)
    assert.deepEqual(page.calls.openId, [''])
    assert.equal(page.main.isLogin, false)
  } finally {
    process.off('unhandledRejection', listener)
  }
})

test('app and login page share one pending silent session and ignore it after manual login', async () => {
  let resolveAuth
  const pendingAuth = new Promise(resolve => { resolveAuth = resolve })
  const shared = { login: [], auth: [], openId: [], member: [], token: [], warnings: [] }
  const main = {
    isLogin: false,
    openid: '',
    init() {},
    SET_OPENID(value) { shared.openId.push(value); this.openid = value },
    SET_MEMBER(value) { shared.member.push(value) },
    SET_TOKEN(value) { shared.token.push(value); this.isLogin = !!value },
  }
  const app = appHarness({
    apiUrl: 'http://localhost:48081/app-api', main,
    getSession: miniLoginService({
      apiUrl: 'http://localhost:48081/app-api', calls: shared,
      login: async () => ({ code: 'mini-code' }),
      authSession: () => pendingAuth,
    }),
    login: options => { shared.login.push(options); return Promise.resolve({ code: 'mini-code' }) },
    authSession: payload => { shared.auth.push(payload); return pendingAuth },
  })
  const page = loginPageHarness({
    apiUrl: 'http://localhost:48081/app-api', main,
    getSession: app.getSession,
  })
  // Both VM contexts represent the same application store and platform runtime.
  app.hooks.launch()
  page.hooks.show()
  await flush()

  assert.equal(shared.login.length, 1, JSON.stringify(shared))
  assert.equal(shared.auth.length, 1, JSON.stringify(shared))

  main.SET_MEMBER({ id: 'manual-account' })
  main.SET_TOKEN('manual-token')
  resolveAuth({ openId: 'automatic-openid', userInfo: { id: 'automatic-account' }, accessToken: 'automatic-token' })
  await flush()
  await flush()

  assert.deepEqual(shared.openId, [])
  assert.deepEqual(shared.member, [{ id: 'manual-account' }])
  assert.deepEqual(shared.token, ['manual-token'])
  assert.equal(main.openid, '')
  assert.equal(main.isLogin, true)
})

test('late failed silent login cannot clear an OpenID after explicit login completed', async () => {
  let resolveAuth
  const pendingAuth = new Promise(resolve => { resolveAuth = resolve })
  const shared = { login: [], auth: [], openId: [], member: [], token: [], warnings: [] }
  const main = {
    isLogin: false,
    openid: '',
    init() {},
    SET_OPENID(value) { shared.openId.push(value); this.openid = value },
    SET_MEMBER() {},
    SET_TOKEN(value) { shared.token.push(value); this.isLogin = !!value },
  }
  const getSession = miniLoginService({
    apiUrl: 'http://localhost/app-api', calls: shared,
    authSession: () => pendingAuth,
  })
  const app = appHarness({ apiUrl: 'http://localhost/app-api', main, getSession })
  const page = loginPageHarness({ apiUrl: 'http://localhost/app-api', main, getSession })

  app.hooks.launch()
  page.hooks.show()
  await flush()
  main.SET_OPENID('manual-openid')
  main.SET_TOKEN('manual-token')
  resolveAuth(null)
  await flush()

  assert.deepEqual(shared.openId, ['manual-openid'])
  assert.equal(main.openid, 'manual-openid')
  assert.equal(main.isLogin, true)
})

test('phone authorization reuses its existing code2session OpenID and never rotates wx.login after encryption', async () => {
  let sessionNumber = 0
  const page = loginPageHarness({
    apiUrl: 'http://localhost/app-api',
    authSession: async () => ({ openId: `openid-${++sessionNumber}` }),
    phoneLogin: async () => null,
  })
  page.hooks.show()
  await flush()
  await flush()
  assert.equal(page.main.openid, 'openid-1')
  assert.equal(page.calls.login.length, 1)

  vm.runInContext('isChecked.value = true; uToast.value = { show: value => toastRecorder(value) }', page.context)
  page.context.toastRecorder = value => page.calls.toasts.push(value)
  await vm.runInContext('loginForWechatMini({ detail: { encryptedData: "encrypted-fixture", iv: "iv-fixture" } })', page.context)

  assert.equal(page.calls.login.length, 2)
  assert.deepEqual(JSON.parse(JSON.stringify(page.calls.phoneLogin)), [{
    encryptedData: 'encrypted-fixture',
    iv: 'iv-fixture',
    openid: 'openid-1',
  }])
  assert.equal(page.main.openid, 'openid-2')
  assert.match(page.calls.toasts.at(-1).message, /重新点击手机号快捷登录/)

  await vm.runInContext('loginForWechatMini({ detail: { encryptedData: "encrypted-next", iv: "iv-next" } })', page.context)
  assert.equal(page.calls.phoneLogin.length, 2)
  assert.equal(page.calls.phoneLogin[1].openid, 'openid-2')
  assert.equal(page.calls.login.length, 3)
})

test('phone authorization without a warmed OpenID does not log in or send encrypted data', async () => {
  const page = loginPageHarness({ apiUrl: '' })
  vm.runInContext('isChecked.value = true; uToast.value = { show: value => toastRecorder(value) }', page.context)
  page.context.toastRecorder = value => page.calls.toasts.push(value)
  await vm.runInContext('loginForWechatMini({ detail: { encryptedData: "encrypted-fixture", iv: "iv-fixture" } })', page.context)

  assert.equal(page.calls.login.length, 0)
  assert.equal(page.calls.phoneLogin.length, 0)
  assert.match(page.calls.toasts[0].message, /登录服务暂不可用/)
})

test('late phone authorization result cannot overwrite a completed explicit login', async () => {
  let resolvePhoneLogin
  const pendingPhoneLogin = new Promise(resolve => { resolvePhoneLogin = resolve })
  const page = loginPageHarness({
    apiUrl: 'http://localhost/app-api',
    phoneLogin: () => pendingPhoneLogin,
  })
  page.hooks.show()
  await flush()
  await flush()
  vm.runInContext('isChecked.value = true; uToast.value = { show: value => toastRecorder(value) }', page.context)
  page.context.toastRecorder = value => page.calls.toasts.push(value)
  const pendingAction = vm.runInContext('loginForWechatMini({ detail: { encryptedData: "encrypted-fixture", iv: "iv-fixture" } })', page.context)
  await flush()

  page.main.SET_OPENID('manual-openid')
  page.main.SET_MEMBER({ id: 'manual-account' })
  page.main.SET_TOKEN('manual-token')
  resolvePhoneLogin(null)
  await pendingAction

  assert.equal(page.main.openid, 'manual-openid')
  assert.deepEqual(page.calls.token, ['manual-token'])
  assert.equal(page.calls.login.length, 1)
})
