import assert from 'node:assert/strict'
import { mkdtemp, readFile, rm, writeFile } from 'node:fs/promises'
import os from 'node:os'
import path from 'node:path'
import test from 'node:test'
import { pathToFileURL } from 'node:url'

test('login recovery keeps a real subpackage route and switches back to a tab', async () => {
  const storage = new Map()
  const navigation = []
  globalThis.uni = {
    getStorageSync(key) {
      return storage.get(key)
    },
    setStorageSync(key, value) {
      storage.set(key, value)
    },
    removeStorageSync(key) {
      storage.delete(key)
    },
    navigateBack() {
      navigation.push({ method: 'navigateBack' })
    },
    switchTab(options) {
      navigation.push({ method: 'switchTab', ...options })
    },
    redirectTo(options) {
      navigation.push({ method: 'redirectTo', ...options })
    },
  }

  globalThis.getCurrentPages = () => [
    { route: 'pages-bar/scan/index', options: { shopId: 1001, tableCode: 'T1' } },
  ]
  const redirect = await import('../utils/login-redirect.js?auth-api-coupon-test')

  assert.equal(redirect.rememberLoginRedirect(), '/pages-bar/scan/index?shopId=1001&tableCode=T1')
  redirect.restoreAfterLogin()
  assert.deepEqual(navigation, [
    { method: 'redirectTo', url: '/pages-bar/scan/index?shopId=1001&tableCode=T1' },
  ])
  assert.equal(storage.has('login_redirect'), false)

  navigation.length = 0
  globalThis.getCurrentPages = () => [{ route: 'pages/menu/menu', options: {} }]
  assert.equal(redirect.rememberLoginRedirect(), '/pages/menu/menu')
  redirect.restoreAfterLogin()
  assert.deepEqual(navigation, [{ method: 'switchTab', url: '/pages/menu/menu' }])

  navigation.length = 0
  storage.set('login_redirect', '/pages-bar/not-a-real-page/index')
  redirect.restoreAfterLogin()
  assert.deepEqual(navigation, [{ method: 'switchTab', url: '/pages/index/index' }])
})

test('login failure clears the session and records an allowed return page', async () => {
  const storage = new Map([
    ['accessToken', 'expired-token'],
    ['userinfo', { id: 7 }],
  ])
  const navigation = []
  globalThis.uni = {
    getStorageSync: key => storage.get(key),
    setStorageSync: (key, value) => storage.set(key, value),
    removeStorageSync: key => storage.delete(key),
    redirectTo: options => navigation.push(options),
  }
  globalThis.getCurrentPages = () => [{ route: 'pages-checkout/pay/pay', options: { orderId: 'O-1' } }]
  const redirect = await import('../utils/login-redirect.js?auth-failure-test')

  redirect.handleLoginFailure()
  assert.equal(storage.has('accessToken'), false)
  assert.equal(storage.has('userinfo'), false)
  assert.equal(storage.get('login_redirect'), '/pages-checkout/pay/pay?orderId=O-1')
  assert.deepEqual(navigation, [{ url: '/pages-user/login/login' }])
})

test('cancelling a coupon clears both local selections and the checkout page', async () => {
  const { clearCouponSelection } = await import('../pages-checkout/utils/coupon-selection.js?coupon-test')
  const coupon = { value: { id: 3 } }
  const couponId = { value: 3 }
  const previousPage = { coupon: { id: 3 } }
  let deleted = 0

  clearCouponSelection({
    couponRef: coupon,
    couponIdRef: couponId,
    main: { DEL_COUPON: () => { deleted += 1 } },
    previousPage,
  })

  assert.deepEqual(coupon.value, {})
  assert.equal(couponId.value, 0)
  assert.equal(deleted, 1)
  assert.deepEqual(previousPage.coupon, {})
})

test('avatar upload preserves the old avatar on configuration, auth and response failures', async () => {
  const source = await readFile(new URL('../pages-user/mine/userinfo.vue', import.meta.url), 'utf8')
  const handlerSource = source.slice(source.indexOf('const showUploadError ='), source.indexOf('const getDate ='))
  function harness({ url = 'http://127.0.0.1/upload', token = 'stored-token' } = {}) {
    const session = { token }
    const member = { value: { avatar: 'old-avatar' } }
    const notices = []
    let request
    let authFailures = 0
    const handler = new Function('uni', 'VUE_APP_UPLOAD_URL', 'cookie', 'lang', 'member', 'handleLoginFailure',
      `${handlerSource}; return chooseavatar`)(
      { uploadFile(options) { request = options }, showToast(options) { notices.push(options.title) } },
      url, { get: () => session.token }, { value: 'zh-CN' }, member, () => { authFailures += 1 },
    )
    handler({ detail: { avatarUrl: 'local-avatar' } })
    return { member, notices, session, get request() { return request }, get authFailures() { return authFailures } }
  }
  for (const config of [{ url: '' }, { token: '' }]) {
    const run = harness(config)
    assert.equal(run.request, undefined)
    assert.equal(run.member.value.avatar, 'old-avatar')
    assert.equal(run.notices.length, 1)
  }
  for (const response of [
    { statusCode: 500, data: '{"code":0,"data":"bad-avatar"}' },
    { statusCode: 200, data: 'invalid JSON' },
    { statusCode: 200, data: { code: false, data: 'bad-avatar' } },
    { statusCode: 200, data: { code: 42, msg: 'rejected' } },
    { statusCode: 200, data: { code: 0, data: '' } },
  ]) {
    const run = harness()
    run.request.success(response)
    assert.equal(run.member.value.avatar, 'old-avatar')
    assert.equal(run.notices.length, 1)
  }
  for (const response of [
    { statusCode: 401, data: '' },
    { statusCode: 200, data: { code: 401 } },
    { statusCode: 200, data: { code: 1004003004 } },
  ]) {
    const run = harness()
    run.request.success(response)
    assert.equal(run.authFailures, 1)
    assert.equal(run.member.value.avatar, 'old-avatar')
  }
  const networkFailure = harness()
  networkFailure.request.fail({ statusCode: 0 })
  assert.equal(networkFailure.notices.length, 1)
  assert.equal(networkFailure.member.value.avatar, 'old-avatar')
  const success = harness()
  assert.equal(success.request.header.Authorization, 'Bearer stored-token')
  success.request.success({ statusCode: 200, data: '{"code":0,"data":"new-avatar"}' })
  assert.equal(success.member.value.avatar, 'new-avatar')
  assert.equal(success.notices.length, 0)

  const lateSuccess = harness()
  const currentMember = { avatar: 'current-account-avatar' }
  lateSuccess.member.value = currentMember
  lateSuccess.session.token = 'session-b'
  lateSuccess.request.success({ statusCode: 200, data: { code: 0, data: 'old-account-avatar' } })
  assert.equal(lateSuccess.member.value, currentMember)
  assert.equal(lateSuccess.member.value.avatar, 'current-account-avatar')
  assert.equal(lateSuccess.authFailures, 0)
  assert.equal(lateSuccess.notices.length, 0)

  const lateUnauthorized = harness()
  lateUnauthorized.session.token = 'session-c'
  lateUnauthorized.request.success({ statusCode: 401, data: '' })
  assert.equal(lateUnauthorized.authFailures, 0)
  assert.equal(lateUnauthorized.member.value.avatar, 'old-avatar')
  assert.equal(lateUnauthorized.notices.length, 0)

  const lateFailure = harness()
  lateFailure.session.token = 'session-d'
  lateFailure.request.fail({ statusCode: 401 })
  assert.equal(lateFailure.authFailures, 0)
  assert.equal(lateFailure.notices.length, 0)
})

async function loadApiHarness(apiUrl) {
  const sourcePath = new URL('../api/api.js', import.meta.url)
  let source = await readFile(sourcePath, 'utf8')
  source = source.replace(
    /import \{ handleLoginFailure \} from '@\/utils'\r?\nimport \{ isWeixin \} from '@\/utils\/util'\r?\nimport \{ VUE_APP_API_URL \} from '@\/config'\r?\nimport cookie from '@\/utils\/cookie'\r?\nimport \{ logger \} from '@\/utils\/logger'\r?\n/,
    '',
  )

  const prefix = `
const harness = globalThis.__apiHarness
const handleLoginFailure = harness.handleLoginFailure
const isWeixin = () => false
const VUE_APP_API_URL = ${JSON.stringify(apiUrl)}
const cookie = harness.cookie
const logger = harness.logger
`

  const directory = await mkdtemp(path.join(os.tmpdir(), 'river-api-test-'))
  const modulePath = path.join(directory, `api-${apiUrl ? 'configured' : 'missing'}.mjs`)
  const transportSource = await readFile(new URL('../api/uni-request-transport.js', import.meta.url), 'utf8')
  await writeFile(path.join(directory, 'package.json'), JSON.stringify({ type: 'module' }), 'utf8')
  await writeFile(path.join(directory, 'uni-request-transport.js'), transportSource, 'utf8')
  await writeFile(modulePath, `${prefix}\n${source}`, 'utf8')
  return {
    api: (await import(`${pathToFileURL(modulePath).href}?${apiUrl ? 'configured' : 'missing'}`)).default,
    directory,
  }
}

test('public api rejects HTTP and body auth failures, and fails closed without a base URL', async () => {
  const storage = new Map([
    ['accessToken', 'expired-token'],
    ['userinfo', { id: 7 }],
  ])
  const harness = {
    next: { kind: 'success', value: { status: 200, data: { code: 401, msg: 'expired' } } },
    requests: [],
    authFailures: 0,
    storage,
    cookie: {
      get: key => storage.get(key),
      remove: key => storage.delete(key),
    },
    handleLoginFailure: () => {
      harness.authFailures += 1
      storage.delete('accessToken')
      storage.delete('userinfo')
    },
    logger: { debug() {}, info() {}, warn() {}, error() {} },
  }
  globalThis.__apiHarness = harness
  globalThis.uni = {
    hideLoading() {},
    showToast() {},
    request(options) {
      harness.requests.push({ source: 'uni', ...options })
      if (harness.next.kind === 'deferred') {
        harness.respondDeferred = value => options.success(value)
        harness.failDeferred = error => options.fail(error)
      } else if (harness.next.kind === 'error') {
        options.fail(harness.next.value)
      } else {
        options.success(harness.next.value)
      }
    },
  }

  const configured = await loadApiHarness('https://owner.example/app-api')
  try {
    await assert.rejects(configured.api.get('/private'), error => {
      assert.equal(error.code, 401)
      assert.equal(error.toLogin, true)
      return true
    })
    assert.equal(harness.authFailures, 1)
    assert.equal(storage.has('accessToken'), false)
    assert.equal(storage.has('userinfo'), false)

    storage.set('accessToken', 'expired-again')
    storage.set('userinfo', { id: 8 })
    harness.next = {
      kind: 'error',
      value: { status: 401, response: { data: { code: 401, msg: 'expired' } } },
    }
    await assert.rejects(configured.api.get('/private'), error => {
      assert.equal(error.code, 401)
      assert.equal(error.toLogin, true)
      return true
    })
    assert.equal(harness.authFailures, 2)
    assert.equal(storage.has('accessToken'), false)
    assert.equal(storage.has('userinfo'), false)

    storage.set('accessToken', 'expired-response')
    storage.set('userinfo', { id: 9 })
    harness.next = {
      kind: 'success',
      value: { status: 401, data: { code: 0, msg: 'expired' } },
    }
    await assert.rejects(configured.api.get('/private'), error => {
      assert.equal(error.code, 401)
      assert.equal(error.toLogin, true)
      return true
    })
    assert.equal(harness.authFailures, 3)
    assert.equal(storage.has('accessToken'), false)
    assert.equal(storage.has('userinfo'), false)

    harness.next = { kind: 'success', value: { status: 503, data: { code: 0, data: {} } } }
    await assert.rejects(configured.api.get('/health'), error => {
      assert.equal(error.statusCode, 503)
      return true
    })

    const missing = await loadApiHarness('')
    try {
      await assert.rejects(missing.api.get('/private'), error => {
        assert.equal(error.kind, 'configuration')
        return true
      })
      assert.equal(harness.requests.length, 4)
    } finally {
      await rm(missing.directory, { recursive: true, force: true })
    }
  } finally {
    await rm(configured.directory, { recursive: true, force: true })
    delete globalThis.__apiHarness
  }
})

test('generic API ignores old-session 401 and success callbacks after an account switch', async () => {
  const storage = new Map([
    ['accessToken', 'session-a'],
    ['userinfo', { id: 7 }],
  ])
  const harness = {
    next: { kind: 'deferred' },
    requests: [],
    authFailures: 0,
    storage,
    cookie: {
      get: key => storage.get(key),
      remove: key => storage.delete(key),
    },
    handleLoginFailure: () => {
      harness.authFailures += 1
      storage.delete('accessToken')
      storage.delete('userinfo')
    },
    logger: { debug() {}, info() {}, warn() {}, error() {} },
  }
  globalThis.__apiHarness = harness
  globalThis.uni = {
    hideLoading() {},
    showToast() {},
    request(options) {
      harness.requests.push({ source: 'uni', ...options })
      if (harness.next.kind === 'deferred') {
        harness.respondDeferred = value => options.success(value)
        harness.failDeferred = error => options.fail(error)
      } else if (harness.next.kind === 'error') {
        options.fail(harness.next.value)
      } else {
        options.success(harness.next.value)
      }
    },
  }
  const configured = await loadApiHarness('https://owner.example/app-api')
  try {
    const oldAuthRequest = configured.api.get('/private')
    storage.set('accessToken', 'session-b')
    storage.set('userinfo', { id: 8 })
    harness.respondDeferred({ status: 200, data: { code: 401, msg: 'expired' } })
    await assert.rejects(oldAuthRequest, error => error.staleSession === true)
    assert.equal(harness.authFailures, 0)
    assert.equal(storage.get('accessToken'), 'session-b')
    assert.deepEqual(storage.get('userinfo'), { id: 8 })

    harness.next = { kind: 'deferred' }
    const oldSuccessRequest = configured.api.get('/private')
    storage.set('accessToken', 'session-c')
    storage.set('userinfo', { id: 9 })
    harness.respondDeferred({ status: 200, data: { code: 0, data: { id: 7, name: 'old profile' } } })
    await assert.rejects(oldSuccessRequest, error => error.staleSession === true)
    assert.equal(harness.authFailures, 0)
    assert.equal(storage.get('accessToken'), 'session-c')
    assert.deepEqual(storage.get('userinfo'), { id: 9 })
  } finally {
    await rm(configured.directory, { recursive: true, force: true })
    delete globalThis.__apiHarness
  }
})

test('generic API maps GET and POST calls to uni.request without losing the base path', async () => {
  const storage = new Map([['accessToken', 'stored-token']])
  const harness = {
    next: { kind: 'success', value: { statusCode: 200, data: { code: 0, data: { ok: true } } } },
    requests: [],
    storage,
    cookie: { get: key => storage.get(key), remove: key => storage.delete(key) },
    handleLoginFailure() {},
    logger: { debug() {}, info() {}, warn() {}, error() {} },
  }
  const notices = []
  globalThis.__apiHarness = harness
  globalThis.uni = {
    hideLoading() {},
    showToast(options) { notices.push(options.title) },
    request(options) {
      harness.requests.push({ source: 'uni', ...options })
      options.success(harness.next.value)
    },
  }
  const configured = await loadApiHarness('https://owner.example/app-api/')
  try {
    await configured.api.get('/health', { pageNo: 2 })
    const getRequest = harness.requests[0]
    assert.equal(getRequest.source, 'uni')
    assert.equal(getRequest.url, 'https://owner.example/app-api/health')
    assert.equal(getRequest.method, 'GET')
    assert.deepEqual(getRequest.data, { pageNo: 2 })
    assert.equal(getRequest.timeout, 60000)
    assert.equal(getRequest.withCredentials, false)
    assert.equal(getRequest.header.Authorization, 'Bearer stored-token')
    assert.equal(getRequest.header['Content-Type'], 'application/json')

    harness.next = { kind: 'success', value: { statusCode: 200, data: { code: 0, data: { accepted: true } } } }
    await configured.api.post('coupon/receive', { couponId: 5 }, {
      login: false,
      headers: { 'content-type': 'text/plain', 'X-Request-Mode': 'contract' },
      timeout: 2300,
      withCredentials: true,
    })
    const postRequest = harness.requests[1]
    assert.equal(postRequest.url, 'https://owner.example/app-api/coupon/receive')
    assert.equal(postRequest.method, 'POST')
    assert.deepEqual(postRequest.data, { couponId: 5 })
    assert.equal(postRequest.timeout, 2300)
    assert.equal(postRequest.withCredentials, true)
    assert.equal(postRequest.header['content-type'], 'text/plain')
    assert.equal(Object.keys(postRequest.header).filter(key => key.toLowerCase() === 'content-type').length, 1)
    assert.equal(postRequest.header['X-Request-Mode'], 'contract')
    assert.equal(Object.keys(postRequest.header).some(key => key.toLowerCase() === 'authorization'), false)

    harness.next = { kind: 'success', value: { statusCode: 200, data: { code: 0, data: null } } }
    await configured.api.get('/zero-timeout', {}, { timeout: 0 })
    assert.equal(harness.requests[2].timeout, 60000)

    harness.next = { kind: 'success', value: { statusCode: 503, data: { code: 5109, msg: 'business rejected' } } }
    await assert.rejects(configured.api.get('/business-error'), error => error.statusCode === 503)
    assert.deepEqual(notices, ['business rejected'])
  } finally {
    await rm(configured.directory, { recursive: true, force: true })
    delete globalThis.__apiHarness
  }
})

test('generic API handles body authorization failures on non-200 success callbacks and ignores stale sessions', async t => {
  const storage = new Map([['accessToken', 'session-initial'], ['userinfo', { id: 7 }]])
  const harness = {
    requests: [],
    authFailures: 0,
    storage,
    cookie: { get: key => storage.get(key), remove: key => storage.delete(key) },
    handleLoginFailure() {
      harness.authFailures += 1
      storage.delete('accessToken')
      storage.delete('userinfo')
    },
    logger: { debug() {}, info() {}, warn() {}, error() {} },
  }
  const notices = []
  globalThis.__apiHarness = harness
  globalThis.uni = {
    hideLoading() {},
    showToast(options) { notices.push(options.title) },
    request(options) { harness.requests.push(options) },
  }
  const configured = await loadApiHarness('https://owner.example/app-api')
  try {
    for (const code of [401, 1004003004]) {
      await t.test(`HTTP 503 with body code ${code} enters the auth failure path`, async () => {
        const token = `session-${code}`
        storage.set('accessToken', token)
        storage.set('userinfo', { id: code })
        const response = { statusCode: 503, data: { code, msg: 'expired' } }
        const authFailuresBefore = harness.authFailures
        const pending = configured.api.get('/private')
        harness.requests.at(-1).success(response)

        await assert.rejects(pending, error => {
          assert.equal(error.toLogin, true)
          assert.equal(error.code, code)
          assert.equal(error.res, response)
          assert.equal(error.data, response.data)
          return true
        })
        assert.equal(harness.authFailures, authFailuresBefore + 1)
        assert.equal(storage.has('accessToken'), false)
        assert.equal(storage.has('userinfo'), false)
      })
    }

    await t.test('late HTTP 503 auth response cannot clear a newer session', async () => {
      storage.set('accessToken', 'session-old')
      storage.set('userinfo', { id: 8 })
      const response = { statusCode: 503, data: { code: 401, msg: 'expired-old' } }
      const authFailuresBefore = harness.authFailures
      const noticesBefore = notices.length
      const pending = configured.api.get('/private')
      storage.set('accessToken', 'session-new')
      storage.set('userinfo', { id: 9 })
      harness.requests.at(-1).success(response)

      await assert.rejects(pending, error => error.staleSession === true)
      assert.equal(harness.authFailures, authFailuresBefore)
      assert.equal(storage.get('accessToken'), 'session-new')
      assert.deepEqual(storage.get('userinfo'), { id: 9 })
      assert.equal(notices.length, noticesBefore)
    })
  } finally {
    await rm(configured.directory, { recursive: true, force: true })
    delete globalThis.__apiHarness
  }
})
