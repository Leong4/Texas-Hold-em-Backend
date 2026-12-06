import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { createRequire } from 'node:module'
import vm from 'node:vm'
import {
  buildWechatV3PaymentRequest,
  confirmDrinkCardPayment,
  confirmOrderPayment,
  exactDrinkCardAmount,
  exactOrderAmount,
  verifiedWechatV3PaymentStatus,
} from '../pages-checkout/utils/order-payment.js'
import { formatTenths } from '../utils/bar-format.js'
import { isCustomerOrderTypeEnabled, ORDER_TYPE_DISABLED_MESSAGE } from '../pages-checkout/utils/order-capabilities.js'
import {
  checkoutAttemptStorageKey,
  checkoutCartOwnerStorageKey,
  clearCheckoutAttemptIfMatches,
  createCheckoutRequestId,
  makeCheckoutAttempt,
  persistCheckoutAttempt,
  readCheckoutAttempt,
} from '../utils/checkout-attempt.js'

const require = createRequire(import.meta.url)
const vue = require('vue')
const API_SCOPE = 'https://unit.test/app-api'
const WECHAT_APP_ID = 'wx834927bdc3a49fac'
const CART = [{ id: 1, number: 1, price: 0, valueStr: '杯', name: '测试商品' }]
const CARD_CART = [{ id: 1, number: 1, price: '88.88', valueStr: '杯', name: '测试商品',
  barShopId: 1001, barApiScope: API_SCOPE, drinkCardPriceTenths: 4 }]
const preprocessUniPlatform = (source, platform) => {
  const output = []
  const parents = []
  let active = true
  for (const line of source.split('\n')) {
    const ifdef = line.match(/^\s*\/\/ #ifdef ([A-Z0-9-]+)\s*$/)
    if (ifdef) {
      parents.push(active)
      active = active && ifdef[1] === platform
      continue
    }
    if (/^\s*\/\/ #endif\s*$/.test(line)) {
      active = parents.pop() ?? true
      continue
    }
    if (active) output.push(line)
  }
  return output.join('\n')
}

function checkout(overrides = {}) {
  const main = vue.reactive({
    member: { id: 7, mobile: '13800000000' }, store: { id: 2 }, orderType: 'takein',
    address: {}, mycoupon: {}, DEL_COUPON() { this.mycoupon = {} },
  })
  const calls = { created: [], payments: [], requestPayments: [], removed: [], notices: [], routes: [], statuses: [], wechatStatuses: [], details: [], authSessions: [],
    storageWrites: [], events: [], wallets: [], modals: [] }
  const storage = overrides.storage || new Map([['cart', structuredClone(CART)]])
  const lifecycle = {}
  const { uni: uniOverrides, getWechatMiniLoginSession: sessionOverride, ...apiOverrides } = overrides
  const { showModal: modalOverride, ...otherUniOverrides } = uniOverrides || {}
  const uni = {
    showToast: value => calls.notices.push(value.title),
    hideLoading() {},
    getStorageSync: key => storage.has(key) ? storage.get(key) : '',
    setStorageSync: (key, value) => {
      calls.storageWrites.push([key, structuredClone(value)])
      calls.events.push(`write:${key}`)
      storage.set(key, structuredClone(value))
    },
    setStorage() {},
    removeStorageSync: key => { calls.removed.push(key); storage.delete(key) },
    showModal: value => {
      calls.modals.push(value)
      return modalOverride ? modalOverride(value) : value.success({ confirm: true })
    },
    getAccountInfoSync: () => ({ miniProgram: { appId: WECHAT_APP_ID } }),
    requestPayment: options => {
      calls.requestPayments.push(options)
      calls.events.push('requestPayment')
      options.success({ errMsg: 'requestPayment:ok' })
    },
    switchTab: value => calls.routes.push(value.url),
    navigateTo: value => calls.routes.push(value.url),
    ...otherUniOverrides,
  }
  const context = vm.createContext({ useBrandNavigation: () => {}, ...vue, confirmDrinkCardPayment, confirmOrderPayment,
    buildWechatV3PaymentRequest, exactDrinkCardAmount, exactOrderAmount, verifiedWechatV3PaymentStatus, formatTenths,
    isCustomerOrderTypeEnabled, ORDER_TYPE_DISABLED_MESSAGE,
    checkoutAttemptStorageKey,
    checkoutCartOwnerStorageKey,
    clearCheckoutAttemptIfMatches,
    createCheckoutRequestId,
    makeCheckoutAttempt,
    persistCheckoutAttempt,
    readCheckoutAttempt,
    useMainStore: () => main,
    storeToRefs: store => Object.fromEntries(Object.keys(store).map(key => [key, vue.toRef(store, key)])),
    onShow: callback => { lifecycle.show = callback },
    onHide: callback => { lifecycle.hide = callback },
    onLoad: callback => { lifecycle.load = callback },
    onPullDownRefresh() {},
    isWeixin: () => false,
    VUE_APP_API_URL: API_SCOPE,
    BAR_API_URL: apiOverrides.BAR_API_URL || API_SCOPE,
    uni,
    couponCount: async () => 0,
    ...apiOverrides,
    getWechatMiniLoginSession: async () => {
      calls.authSessions.push(true)
      calls.events.push('auth-session')
      return sessionOverride
        ? sessionOverride()
        : { userInfo: { id: 7 }, openId: 'verified-openid' }
    },
    orderCreateStatus: async requestId => {
      calls.statuses.push(requestId)
      calls.events.push('status')
      return apiOverrides.orderCreateStatus
        ? apiOverrides.orderCreateStatus(requestId)
        : { creationConfirmationVersion: 1, state: 'NOT_FOUND' }
    },
    orderWechatV3Status: async orderId => {
      calls.wechatStatuses.push(String(orderId))
      calls.events.push('wechat-status')
      if (apiOverrides.orderWechatV3Status) return apiOverrides.orderWechatV3Status(orderId)
      throw new Error('mock unavailable')
    },
    getWallet: async shopId => {
      calls.wallets.push(shopId)
      return apiOverrides.getWallet ? apiOverrides.getWallet(shopId) : { drinkCardTenths: 100 }
    },
    orderSubmit: async data => {
      calls.created.push(structuredClone(data))
      calls.events.push('post')
      return apiOverrides.orderSubmit
        ? apiOverrides.orderSubmit(data)
        : { creationConfirmationVersion: 1, orderId: 'O-1' }
    },
    orderDetail: async id => {
      calls.details.push(String(id))
      calls.events.push('detail')
      return apiOverrides.orderDetail
        ? apiOverrides.orderDetail(id)
        : { orderId: String(id), uid: 7, shopId: 2, paymentConfirmationVersion: 1,
          payPrice: '5.00', paid: 0, cancelStatus: 0, refundStatus: 0 }
    },
    payUnify: async data => {
      calls.payments.push(data)
      calls.events.push('payment')
      return apiOverrides.payUnify ? apiOverrides.payUnify(data) : { status: 'ok' }
    },
  })
  let source = readFileSync(new URL('../pages-checkout/pay/pay.vue', import.meta.url), 'utf8').match(/<script setup>([\s\S]*?)<\/script>/)[1]
  source = source.replace(/^import[\s\S]*?from\s+['"][^'"]+['"]\s*;?/gm, '')
  if (apiOverrides.mpWeixin === true) source = preprocessUniPlatform(source, 'MP-WEIXIN')
  vm.runInContext(source + '\nglobalThis.page = {pay, cart, visibleCart, payType, paymentBusy, attemptState, recoveryAttempt, replayAllowed, attemptNotice, checkAttemptStatus, replayAttempt, continueAttempt, loadCurrentAccountState, paymentIntent, setPayType, coupon, drinkCardBalance, drinkCardWalletLoading, drinkCardWalletError, refreshDrinkCardWallet, drinkCardEstimateTenths, drinkCardEstimateLabel, footerEstimateLabel, drinkCardAvailable, drinkCardAvailabilityMessage}', context)
  lifecycle.load({})
  return { page: context.page, main, calls, storage, lifecycle, uni }
}

const deferred = () => { let resolve; let reject; const promise = new Promise((yes, no) => { resolve = yes; reject = no }); return { promise, resolve, reject } }
const tick = () => new Promise(resolve => setTimeout(resolve, 0))
const attemptFor = (uid, requestId, options = {}) => {
  const identity = { uid: String(uid), tenantId: '', apiScope: API_SCOPE }
  const payload = { requestId, shopId: 2, orderType: 'takein', productId: ['1'], spec: ['杯'], number: ['1'], payType: 'yue',
    ...(options.payType ? { payType: options.payType } : {}),
    ...(options.payAsset ? { payAsset: options.payAsset, payType: 'drink_card' } : {}) }
  return makeCheckoutAttempt({ ...identity, requestId, intent: `intent-${uid}`, payload,
    orderId: options.orderId || '', paymentAttempted: options.paymentAttempted === true })
}

const cardOrder = (overrides = {}) => ({ orderId: 'O-1', uid: 7, shopId: 2,
  paymentConfirmationVersion: 1, payPrice: '0.00', paid: 0, cancelStatus: 0, refundStatus: 0,
  payAsset: 'DRINK_CARD', drinkCardPaymentVersion: 1, drinkCardTenthsPayable: 6, ...overrides })
const closedWechatStatus = (overrides = {}) => ({ paymentStatusVersion: 1, orderId: 'O-1', uid: 7,
  shopId: 2, payAsset: 'CASH', state: 'CLOSED', ...overrides })

test('checkout footer follows the selected payment asset', async () => {
  const page = checkout({ storage: new Map([['cart', structuredClone(CARD_CART)]]) })
  await page.page.refreshDrinkCardWallet()
  assert.equal(page.page.footerEstimateLabel.value, '￥88.88')

  page.page.setPayType('drink_card')
  assert.equal(page.page.footerEstimateLabel.value, page.page.drinkCardEstimateLabel.value)
  assert.equal(page.page.footerEstimateLabel.value, formatTenths(4))

  page.page.setPayType('weixin')
  assert.equal(page.page.footerEstimateLabel.value, '￥88.88')
})

test('same storage survives page recreation and delayed POST replay uses identical requestId and payload without paying', async () => {
  const storage = new Map([['cart', structuredClone(CART)]])
  const delayedPost = deferred()
  let postCount = 0
  const first = checkout({ storage, orderSubmit: async data => {
    postCount += 1
    return delayedPost.promise
  } })
  const firstPay = first.page.pay()
  await tick()
  assert.equal(first.calls.created.length, 1, JSON.stringify(first.calls.notices))
  const original = [...storage.entries()].find(([key]) => key.startsWith('checkout_create_attempt_v1:'))[1]
  assert.match(original.requestId, /^[A-Za-z0-9_-]{32,64}$/)
  assert.equal(original.payload.requestId, original.requestId)
  assert.ok(first.calls.events.indexOf(`write:${checkoutAttemptStorageKey('7', '', API_SCOPE)}`) < first.calls.events.indexOf('post'))
  first.lifecycle.hide()

  const second = checkout({ storage, orderSubmit: async data => {
    postCount += 1
    return { creationConfirmationVersion: 1, orderId: 'O-1' }
  } })
  assert.equal(second.page.recoveryAttempt.value.requestId, original.requestId)
  await second.page.checkAttemptStatus()
  assert.equal(second.page.replayAllowed.value, true)
  await second.page.replayAttempt()
  assert.equal(postCount, 2, JSON.stringify({ notices: second.calls.notices, replayAllowed: second.page.replayAllowed.value, attempt: second.page.recoveryAttempt.value }))
  assert.deepEqual(second.calls.created[0], first.calls.created[0])
  assert.equal(second.calls.payments.length, 0)
  assert.equal(second.page.recoveryAttempt.value.orderId, 'O-1')

  delayedPost.resolve({ creationConfirmationVersion: 1, orderId: 'O-1' })
  await firstPay
  assert.equal(first.calls.payments.length, 0, 'late response from hidden page must not auto-pay')
  assert.equal(storage.get(checkoutAttemptStorageKey('7', '', API_SCOPE)).requestId, original.requestId)
})

test('different current intent cannot overwrite an unresolved attempt', async () => {
  const storage = new Map([['cart', structuredClone(CART)]])
  const { page, calls } = checkout({ storage, orderSubmit: async () => { throw new Error('timeout') } })
  await page.pay()
  const key = checkoutAttemptStorageKey('7', '', API_SCOPE)
  const original = structuredClone(storage.get(key))
  page.cart.value = [{ id: 9, number: 2, price: 10, valueStr: '大杯' }]
  await page.pay()
  assert.deepEqual(storage.get(key), original)
  assert.equal(calls.created.length, 1, JSON.stringify(calls.notices))
  assert.equal(page.recoveryAttempt.value.requestId, original.requestId)
})

test('switching accounts hides old attempt and cart while preserving the old account record', async () => {
  const storage = new Map([['cart', structuredClone(CART)]])
  const first = checkout({ storage, orderSubmit: async () => { throw new Error('timeout') } })
  await first.page.pay()
  const oldAttempt = structuredClone(storage.get(checkoutAttemptStorageKey('7', '', API_SCOPE)))
  first.main.member = { id: 8, mobile: '13900000000' }
  first.lifecycle.show()
  await vue.nextTick()
  assert.equal(first.page.recoveryAttempt.value, null)
  assert.equal(first.page.visibleCart.value.length, 0)
  assert.deepEqual(storage.get(checkoutAttemptStorageKey('7', '', API_SCOPE)), oldAttempt)
  assert.equal(first.calls.created.length, 1, JSON.stringify(first.calls.notices))
})

test('storage failure blocks order creation and payment', async () => {
  const storage = new Map([['cart', structuredClone(CART)]])
  const { page, calls } = checkout({
    storage,
    uni: { setStorageSync(key, value) {
      if (key.startsWith('checkout_create_attempt_v1:')) throw new Error('storage full')
      storage.set(key, structuredClone(value))
    } },
  })
  await page.pay()
  assert.equal(calls.statuses.length, 1)
  assert.equal(calls.created.length, 0)
  assert.equal(calls.payments.length, 0)
  assert.ok(calls.notices.some(text => text.includes('恢复信息未能安全保存')))
})

test('missing create-status version blocks POST before the old backend can create an order', async () => {
  const { page, calls } = checkout({ orderCreateStatus: async requestId => {
    calls.statuses.push(requestId)
    return { state: 'NOT_FOUND' }
  } })
  await page.pay()
  assert.equal(calls.created.length, 0)
  assert.equal(calls.payments.length, 0)
  assert.ok(calls.notices.some(text => text.includes('不支持安全下单恢复')))
})

test('shopping intent change while create-status is pending prevents posting the stale payload', async () => {
  const wait = deferred()
  const { page, calls, storage } = checkout({ orderCreateStatus: () => wait.promise })
  const pending = page.pay()
  await tick()
  assert.equal(calls.statuses.length, 1)
  page.cart.value[0].number = 2
  wait.resolve({ creationConfirmationVersion: 1, state: 'NOT_FOUND' })
  await pending
  assert.equal(calls.created.length, 0)
  assert.equal(storage.has(checkoutAttemptStorageKey('7', '', API_SCOPE)), false)
  assert.ok(calls.notices.some(text => text.includes('购物内容已变化')))
})

test('paymentAttempted is durably stored before the payment endpoint is invoked', async () => {
  const { page, calls, storage } = checkout()
  await page.pay()
  const attempt = storage.get(checkoutAttemptStorageKey('7', '', API_SCOPE))
  assert.equal(attempt.orderId, 'O-1')
  assert.equal(attempt.paymentAttempted, true)
  assert.ok(calls.events.indexOf(`write:${checkoutAttemptStorageKey('7', '', API_SCOPE)}`) < calls.events.indexOf('payment'))
  assert.equal(calls.payments.length, 1)
  assert.deepEqual(JSON.parse(JSON.stringify(calls.payments[0])),
    { uni: 'O-1', confirmedPayPrice: '5.00', from: 'h5', paytype: 'weixin' },
    'cash confirmation payload remains unchanged')
})

test('marked V3 response invokes only the fixed RSA whitelist and server detail alone decides paid', async () => {
  const { page, calls, storage } = checkout({ mpWeixin: true, payUnify: async () => ({
    payment_version: 3, trade_type: 'JSAPI',
    data: { appId: WECHAT_APP_ID, timeStamp: '1793290010', nonceStr: 'nonce',
      packageValue: 'prepay_id=prepay_1', signType: 'RSA', paySign: 'signature',
      amount: 500, provider: 'attacker', extra: 'ignored' },
    amount: 500, provider: 'attacker',
  }) })
  await page.pay()

  assert.equal(calls.requestPayments.length, 1)
  const { success, fail, ...request } = calls.requestPayments[0]
  assert.deepEqual(JSON.parse(JSON.stringify(request)), {
    provider: 'wxpay', timeStamp: '1793290010', nonceStr: 'nonce',
    package: 'prepay_id=prepay_1', signType: 'RSA', paySign: 'signature',
  })
  assert.equal(typeof success, 'function')
  assert.equal(typeof fail, 'function')
  assert.deepEqual(JSON.parse(JSON.stringify(calls.payments[0])), {
    uni: 'O-1', confirmedPayPrice: '5.00', from: 'routine', paytype: 'weixin',
  })
  assert.deepEqual(calls.details, ['O-1', 'O-1'])
  assert.ok(calls.events.indexOf('detail') < calls.events.indexOf('payment'))
  assert.equal(calls.authSessions.length, 1)
  assert.ok(calls.events.indexOf('auth-session') < calls.events.indexOf('payment'))
  assert.ok(calls.events.lastIndexOf(`write:${checkoutAttemptStorageKey('7', '', API_SCOPE)}`) < calls.events.indexOf('payment'))
  assert.ok(calls.events.indexOf('payment') < calls.events.indexOf('requestPayment'))
  assert.ok(calls.events.indexOf('requestPayment') < calls.events.lastIndexOf('detail'))
  assert.equal(storage.get(checkoutAttemptStorageKey('7', '', API_SCOPE)).paymentAttempted, true)
  assert.equal(calls.routes.length, 0, 'native payment success is not a local paid result')
  assert.ok(calls.notices.some(text => text.includes('只能查询订单状态')))
})

test('different WeChat session UID stops before persisting paymentAttempted or calling pay', async () => {
  const { page, calls, storage } = checkout({ mpWeixin: true,
    getWechatMiniLoginSession: async () => ({ userInfo: { id: 88 }, openId: 'another-user-openid' }) })

  await page.pay()

  const attempt = storage.get(checkoutAttemptStorageKey('7', '', API_SCOPE))
  assert.equal(attempt.paymentAttempted, false)
  assert.equal(calls.authSessions.length, 1)
  assert.equal(calls.payments.length, 0)
  assert.equal(calls.requestPayments.length, 0)
  assert.ok(calls.notices.some(text => text.includes('微信登录身份与当前账号无法核对')))
})

test('late same-UID WeChat session response after page hide cannot persist or pay', async () => {
  const wait = deferred()
  const { page, calls, storage, lifecycle } = checkout({ mpWeixin: true,
    getWechatMiniLoginSession: () => wait.promise })
  const pending = page.pay()
  for (let i = 0; i < 10 && calls.authSessions.length === 0; i += 1) await tick()
  assert.equal(calls.authSessions.length, 1)

  lifecycle.hide()
  wait.resolve({ userInfo: { id: 7 }, openId: 'same-user-openid' })
  await pending

  assert.equal(storage.get(checkoutAttemptStorageKey('7', '', API_SCOPE)).paymentAttempted, false)
  assert.equal(calls.payments.length, 0)
  assert.equal(calls.requestPayments.length, 0)
})

test('a second WeChat entry rechecks the shared attempt after waiting for identity proof', async () => {
  const seed = attemptFor(7, 'abcdefghijklmnopqrstuvwx_123456789055', { orderId: 'O-1', payType: 'weixin' })
  const storage = new Map([
    ['cart', structuredClone(CART)],
    [checkoutAttemptStorageKey('7', '', API_SCOPE), seed],
    [checkoutCartOwnerStorageKey(API_SCOPE), { uid: '7', tenantId: '', apiScope: API_SCOPE }],
  ])
  const firstProof = deferred()
  const secondProof = deferred()
  const response = { payment_version: 3, trade_type: 'JSAPI',
    data: { appId: WECHAT_APP_ID, timeStamp: '1793290010', nonceStr: 'nonce',
      packageValue: 'prepay_id=prepay_1', signType: 'RSA', paySign: 'signature' } }
  const first = checkout({ storage, mpWeixin: true, getWechatMiniLoginSession: () => firstProof.promise,
    payUnify: async () => response })
  const second = checkout({ storage, mpWeixin: true, getWechatMiniLoginSession: () => secondProof.promise,
    payUnify: async () => response })

  const firstPayment = first.page.continueAttempt()
  const secondPayment = second.page.continueAttempt()
  for (let i = 0; i < 10 && (first.calls.authSessions.length === 0 || second.calls.authSessions.length === 0); i += 1) await tick()
  assert.equal(first.calls.authSessions.length, 1)
  assert.equal(second.calls.authSessions.length, 1)

  firstProof.resolve({ userInfo: { id: 7 }, openId: 'same-user-openid' })
  await firstPayment
  assert.equal(storage.get(checkoutAttemptStorageKey('7', '', API_SCOPE)).paymentAttempted, true)

  secondProof.resolve({ userInfo: { id: 7 }, openId: 'same-user-openid' })
  await secondPayment

  assert.equal(first.calls.payments.length, 1)
  assert.equal(first.calls.requestPayments.length, 1)
  assert.equal(second.calls.payments.length, 0)
  assert.equal(second.calls.requestPayments.length, 0)
  assert.ok(second.calls.notices.some(text => text.includes('已有支付请求')))
})

test('legacy, unmarked, wrong-version, and malformed JSAPI responses never call requestPayment', async () => {
  const rejectedResponses = [
    { status: 'ok' },
    { trade_type: 'JSAPI', data: { timeStamp: '1', nonceStr: 'n', packageValue: 'prepay_id=x', signType: 'MD5', paySign: 'sig' } },
    { payment_version: 2, trade_type: 'JSAPI', data: {} },
    { payment_version: 3, trade_type: 'JSAPI_V3', data: {} },
    { payment_version: 3, trade_type: 'JSAPI', data: { appId: 'wx1111111111111111', timeStamp: '1', nonceStr: 'n', packageValue: 'prepay_id=x', signType: 'RSA', paySign: 'sig' } },
  ]
  for (const response of rejectedResponses) {
    const { page, calls, storage } = checkout({ mpWeixin: true, payUnify: async () => response })
    await page.pay()
    assert.equal(calls.requestPayments.length, 0)
    assert.deepEqual(calls.details, ['O-1', 'O-1'])
    assert.equal(storage.get(checkoutAttemptStorageKey('7', '', API_SCOPE)).paymentAttempted, true)
    assert.ok(calls.notices.some(text => text.includes('只能查询订单状态')))
  }
})

test('late V3 prepay response after account switch cannot launch requestPayment', async () => {
  const prepay = deferred()
  const { page, calls, storage, main, lifecycle } = checkout({ mpWeixin: true, payUnify: () => prepay.promise })
  const pending = page.pay()
  for (let attempt = 0; attempt < 10 && calls.payments.length === 0; attempt++) await tick()
  assert.equal(calls.payments.length, 1)

  main.member = { id: 8, mobile: '13900000000' }
  lifecycle.show()
  await vue.nextTick()
  prepay.resolve({ payment_version: 3, trade_type: 'JSAPI',
    data: { appId: WECHAT_APP_ID, timeStamp: '1793290010', nonceStr: 'nonce',
      packageValue: 'prepay_id=prepay_1', signType: 'RSA', paySign: 'signature' } })
  await pending

  assert.equal(calls.requestPayments.length, 0)
  assert.equal(storage.get(checkoutAttemptStorageKey('7', '', API_SCOPE)).paymentAttempted, true)
  assert.equal(storage.has(checkoutAttemptStorageKey('8', '', API_SCOPE)), false)
  assert.equal(calls.routes.length, 0)
})

test('native requestPayment failure still reads server order and retains the no-repeat guard', async () => {
  const nativeRequests = []
  const { page, calls, storage } = checkout({ mpWeixin: true,
    uni: { requestPayment: options => {
      nativeRequests.push(options)
      options.fail({ errMsg: 'requestPayment:fail cancel' })
    } },
    payUnify: async () => ({ payment_version: 3, trade_type: 'JSAPI',
      data: { appId: WECHAT_APP_ID, timeStamp: '1793290010', nonceStr: 'nonce',
        packageValue: 'prepay_id=prepay_1', signType: 'RSA', paySign: 'signature' } }),
  })
  await page.pay()

  assert.equal(nativeRequests.length, 1)
  assert.deepEqual(calls.details, ['O-1', 'O-1'])
  assert.equal(storage.get(checkoutAttemptStorageKey('7', '', API_SCOPE)).paymentAttempted, true)
  assert.equal(calls.routes.length, 0)
  assert.ok(calls.notices.some(text => text.includes('只能查询订单状态')))
})

test('restored paymentAttempted attempt only queries the order and never invokes payment again', async () => {
  const attempt = attemptFor(7, 'abcdefghijklmnopqrstuvwx_123456789012', { orderId: 'O-1', paymentAttempted: true })
  const storage = new Map([
    ['cart', structuredClone(CART)],
    [checkoutAttemptStorageKey('7', '', API_SCOPE), attempt],
    [checkoutCartOwnerStorageKey(API_SCOPE), { uid: '7', tenantId: '', apiScope: API_SCOPE }],
  ])
  const { page, calls } = checkout({ storage })
  assert.equal(page.recoveryAttempt.value.paymentAttempted, true)
  await page.continueAttempt()
  assert.deepEqual(calls.details, ['O-1'])
  assert.equal(calls.created.length, 0)
  assert.equal(calls.payments.length, 0)
  assert.ok(calls.notices.some(text => text.includes('只能查询订单状态')))
  assert.ok(storage.has(checkoutAttemptStorageKey('7', '', API_SCOPE)))
})

test('confirmed paid result clears the matching attempt and preserves cart from a different intent', async () => {
  const attempt = attemptFor(7, 'abcdefghijklmnopqrstuvwx_123456789013', { orderId: 'O-1' })
  const storage = new Map([
    ['cart', structuredClone(CART)],
    [checkoutAttemptStorageKey('7', '', API_SCOPE), attempt],
    [checkoutCartOwnerStorageKey(API_SCOPE), { uid: '7', tenantId: '', apiScope: API_SCOPE }],
  ])
  const { page, calls } = checkout({ storage, orderDetail: async id => ({ orderId: String(id), uid: 7, shopId: 2,
    paymentConfirmationVersion: 1, payPrice: '5.00', paid: 1, cancelStatus: 0, refundStatus: 0 }) })
  await page.continueAttempt()
  assert.equal(storage.has(checkoutAttemptStorageKey('7', '', API_SCOPE)), false)
  assert.equal(storage.has('cart'), true, 'an old restored order must not clear a newer shopping cart')
  assert.equal(calls.payments.length, 0)
  assert.ok(calls.routes.some(path => path.includes('/pages-order/orders/detail?id=O-1')))
})

test('detail failure after cancellation does not invent a terminal status or unlock the attempt', async () => {
  const attempt = attemptFor(7, 'abcdefghijklmnopqrstuvwx_123456789014', { orderId: 'O-1' })
  const storage = new Map([
    ['cart', structuredClone(CART)],
    [checkoutAttemptStorageKey('7', '', API_SCOPE), attempt],
    [checkoutCartOwnerStorageKey(API_SCOPE), { uid: '7', tenantId: '', apiScope: API_SCOPE }],
  ])
  const { page, calls } = checkout({ storage, orderDetail: async () => { throw new Error('订单不存在') } })
  await page.continueAttempt()
  assert.equal(storage.has(checkoutAttemptStorageKey('7', '', API_SCOPE)), true)
  assert.equal(calls.payments.length, 0)
  assert.ok(calls.notices.some(text => text.includes('订单不存在')))
})

test('matching V3 CLOSED status after soft deletion clears only the attempt and preserves cart and coupon', async () => {
  const attempt = attemptFor(7, 'abcdefghijklmnopqrstuvwx_123456789015', {
    orderId: 'O-1', paymentAttempted: true,
  })
  const key = checkoutAttemptStorageKey('7', '', API_SCOPE)
  const cart = structuredClone(CART)
  const storage = new Map([[key, attempt], ['cart', cart],
    [checkoutCartOwnerStorageKey(API_SCOPE), { uid: '7', tenantId: '', apiScope: API_SCOPE }]])
  const { page, calls, main } = checkout({ storage,
    orderDetail: async () => { throw new Error('订单不存在') },
    orderWechatV3Status: async orderId => closedWechatStatus({ orderId }),
  })
  main.mycoupon = { id: 'coupon-1', amount: '5.00' }
  await page.continueAttempt()

  assert.deepEqual(calls.wechatStatuses, ['O-1'])
  assert.equal(storage.has(key), false)
  assert.deepEqual(storage.get('cart'), cart)
  assert.deepEqual(main.mycoupon, { id: 'coupon-1', amount: '5.00' })
  assert.equal(calls.created.length, 0)
  assert.equal(calls.payments.length, 0)
  assert.equal(calls.requestPayments.length, 0)
  assert.ok(calls.notices.some(text => text.includes('恢复记录已清除')))
})

test('invalid, mismatched, PAID, or PENDING V3 status preserves the recovery attempt', async () => {
  const base = closedWechatStatus()
  const responses = [
    { ...base, paymentStatusVersion: '1' },
    { ...base, orderId: 'O-2' },
    { ...base, uid: 8 },
    { ...base, shopId: 3 },
    { ...base, payAsset: 'DRINK_CARD' },
    { ...base, state: 'PAID' },
    { ...base, state: 'PENDING' },
    { ...base, state: 'NOTPAY' },
    null,
  ]
  for (let index = 0; index < responses.length; index++) {
    const attempt = attemptFor(7, `abcdefghijklmnopqrstuvwx_1234567890${String(20 + index).padStart(2, '0')}`, {
      orderId: 'O-1', paymentAttempted: true,
    })
    const key = checkoutAttemptStorageKey('7', '', API_SCOPE)
    const storage = new Map([[key, attempt], ['cart', structuredClone(CART)],
      [checkoutCartOwnerStorageKey(API_SCOPE), { uid: '7', tenantId: '', apiScope: API_SCOPE }]])
    const { page, calls } = checkout({ storage,
      orderDetail: async () => { throw new Error('detail unavailable') },
      orderWechatV3Status: async () => responses[index],
    })
    await page.continueAttempt()
    assert.equal(storage.get(key).requestId, attempt.requestId)
    assert.equal(storage.get(key).paymentAttempted, true)
    assert.equal(calls.payments.length, 0)
    assert.equal(calls.requestPayments.length, 0)
    assert.equal(calls.created.length, 0)
  }
})

test('V3 status 404 and non-cash attempts retain their recovery guards', async () => {
  const cashAttempt = attemptFor(7, 'abcdefghijklmnopqrstuvwx_123456789031', {
    orderId: 'O-1', paymentAttempted: true,
  })
  const key = checkoutAttemptStorageKey('7', '', API_SCOPE)
  const storage = new Map([[key, cashAttempt], ['cart', structuredClone(CART)],
    [checkoutCartOwnerStorageKey(API_SCOPE), { uid: '7', tenantId: '', apiScope: API_SCOPE }]])
  const cash = checkout({ storage, orderDetail: async () => { throw new Error('detail unavailable') },
    orderWechatV3Status: async () => { throw { statusCode: 404 } } })
  await cash.page.continueAttempt()
  assert.equal(storage.get(key).requestId, cashAttempt.requestId)
  assert.equal(storage.get(key).paymentAttempted, true)

  const cardAttempt = attemptFor(7, 'abcdefghijklmnopqrstuvwx_123456789032', {
    orderId: 'O-1', paymentAttempted: true, payAsset: 'DRINK_CARD',
  })
  const cardStorage = new Map([[key, cardAttempt], ['cart', structuredClone(CARD_CART)],
    [checkoutCartOwnerStorageKey(API_SCOPE), { uid: '7', tenantId: '', apiScope: API_SCOPE }]])
  const card = checkout({ storage: cardStorage, orderDetail: async () => { throw new Error('detail unavailable') } })
  await card.page.continueAttempt()
  assert.equal(cardStorage.get(key).requestId, cardAttempt.requestId)
  assert.equal(card.calls.wechatStatuses.length, 0)
  assert.equal(card.calls.payments.length, 0)
})

test('late CLOSED proof after switching accounts cannot clear the old recovery attempt', async () => {
  const attempt = attemptFor(7, 'abcdefghijklmnopqrstuvwx_123456789030', {
    orderId: 'O-1', paymentAttempted: true,
  })
  const oldKey = checkoutAttemptStorageKey('7', '', API_SCOPE)
  const response = deferred()
  const storage = new Map([[oldKey, attempt], ['cart', structuredClone(CART)],
    [checkoutCartOwnerStorageKey(API_SCOPE), { uid: '7', tenantId: '', apiScope: API_SCOPE }]])
  const { page, calls, main, lifecycle } = checkout({ storage,
    orderDetail: async () => { throw new Error('detail unavailable') },
    orderWechatV3Status: () => response.promise,
  })
  const pending = page.continueAttempt()
  await tick()
  assert.deepEqual(calls.wechatStatuses, ['O-1'])
  main.member = { id: 8, mobile: '13900000000' }
  lifecycle.show()
  await vue.nextTick()
  response.resolve(closedWechatStatus())
  await pending

  assert.equal(storage.get(oldKey).requestId, attempt.requestId)
  assert.equal(storage.get(oldKey).paymentAttempted, true)
  assert.equal(storage.has(checkoutAttemptStorageKey('8', '', API_SCOPE)), false)
  assert.equal(calls.payments.length, 0)
  assert.equal(calls.requestPayments.length, 0)
})

test('late CLOSED proof after page hide and show cannot clear the recovery attempt', async () => {
  const attempt = attemptFor(7, 'abcdefghijklmnopqrstuvwx_123456789033', {
    orderId: 'O-1', paymentAttempted: true,
  })
  const key = checkoutAttemptStorageKey('7', '', API_SCOPE)
  const response = deferred()
  const storage = new Map([[key, attempt], ['cart', structuredClone(CART)],
    [checkoutCartOwnerStorageKey(API_SCOPE), { uid: '7', tenantId: '', apiScope: API_SCOPE }]])
  const { page, calls, lifecycle } = checkout({ storage,
    orderDetail: async () => { throw new Error('detail unavailable') },
    orderWechatV3Status: () => response.promise,
  })
  const pending = page.continueAttempt()
  await tick()
  assert.deepEqual(calls.wechatStatuses, ['O-1'])
  lifecycle.hide()
  lifecycle.show()
  await vue.nextTick()
  response.resolve(closedWechatStatus())
  await pending

  assert.equal(storage.get(key).requestId, attempt.requestId)
  assert.equal(storage.get(key).paymentAttempted, true)
  assert.equal(calls.payments.length, 0)
  assert.equal(calls.requestPayments.length, 0)
})

test('closed status after payment-result detail failure clears attempt without clearing cart or coupon', async () => {
  let detailReads = 0
  const { page, calls, storage, main } = checkout({ mpWeixin: true,
    orderDetail: async id => {
      if (++detailReads === 1) return { orderId: String(id), uid: 7, shopId: 2,
        paymentConfirmationVersion: 1, payPrice: '5.00', paid: 0, cancelStatus: 0, refundStatus: 0 }
      throw new Error('订单详情已不可读')
    },
    payUnify: async () => ({ payment_version: 3, trade_type: 'JSAPI',
      data: { appId: WECHAT_APP_ID, timeStamp: '1793290010', nonceStr: 'nonce',
        packageValue: 'prepay_id=prepay_1', signType: 'RSA', paySign: 'signature' } }),
    orderWechatV3Status: async orderId => closedWechatStatus({ orderId }),
  })
  const cart = structuredClone(storage.get('cart'))
  main.mycoupon = { id: 'coupon-2' }
  await page.pay()

  assert.equal(calls.requestPayments.length, 1)
  assert.equal(calls.wechatStatuses.length, 1)
  assert.equal(storage.has(checkoutAttemptStorageKey('7', '', API_SCOPE)), false)
  assert.deepEqual(storage.get('cart'), cart)
  assert.deepEqual(main.mycoupon, { id: 'coupon-2' })
  assert.equal(calls.created.length, 1)
  assert.equal(calls.payments.length, 1)
})

test('unsupported WeChat-browser payment fails before capability lookup, POST, or payment', async () => {
  const { page, calls } = checkout({ isWeixin: () => true })
  page.payType.value = 'weixin'
  await page.pay()
  assert.equal(calls.statuses.length, 0)
  assert.equal(calls.created.length, 0)
  assert.equal(calls.payments.length, 0)
  assert.ok(calls.notices.every(text => text.includes('公众号支付尚未接通')))
})

test('a delayed create response from a switched account is saved only under its original user and is never paid', async () => {
  const wait = deferred()
  const { page, main, calls, storage } = checkout({ orderSubmit: async data => {
    return wait.promise
  } })
  const pending = page.pay()
  await tick()
  const requestId = calls.created[0].requestId
  main.member = { id: 8, mobile: '13900000000' }
  wait.resolve({ creationConfirmationVersion: 1, orderId: 'O-8' })
  await pending
  assert.equal(calls.payments.length, 0)
  assert.equal(storage.get(checkoutAttemptStorageKey('7', '', API_SCOPE)).requestId, requestId)
  assert.equal(storage.get(checkoutAttemptStorageKey('7', '', API_SCOPE)).orderId, 'O-8')
  assert.equal(storage.has(checkoutAttemptStorageKey('8', '', API_SCOPE)), false)
})

test('late create completion never resets a paymentAttempted flag written by a recreated page', async () => {
  const storage = new Map([['cart', structuredClone(CART)]])
  const response = deferred()
  const first = checkout({ storage, orderSubmit: () => response.promise })
  const pending = first.page.pay()
  await tick()
  first.lifecycle.hide()
  const second = checkout({ storage })
  await second.page.checkAttemptStatus()
  await second.page.replayAttempt()
  second.page.payType.value = 'yue'
  await second.page.continueAttempt()
  const key = checkoutAttemptStorageKey('7', '', API_SCOPE)
  assert.equal(second.calls.payments.length, 1)
  assert.equal(storage.get(key).paymentAttempted, true)
  response.resolve({ creationConfirmationVersion: 1, orderId: 'O-1' })
  await pending
  assert.equal(storage.get(key).paymentAttempted, true)
  const third = checkout({ storage })
  await third.page.continueAttempt()
  assert.equal(third.calls.payments.length, 0)
})

test('late create completion cannot resurrect a terminal record already cleared by a new page', async () => {
  const storage = new Map([['cart', structuredClone(CART)]])
  const response = deferred()
  const first = checkout({ storage, orderSubmit: () => response.promise })
  const pending = first.page.pay()
  await tick()
  first.lifecycle.hide()
  const second = checkout({ storage, orderDetail: async id => ({ orderId: id, uid: 7, shopId: 2,
    paymentConfirmationVersion: 1, payPrice: '5.00', paid: 1, refundStatus: 0 }) })
  await second.page.checkAttemptStatus()
  await second.page.replayAttempt()
  await second.page.continueAttempt()
  const key = checkoutAttemptStorageKey('7', '', API_SCOPE)
  assert.equal(storage.has(key), false)
  response.resolve({ creationConfirmationVersion: 1, orderId: 'O-1' })
  await pending
  assert.equal(storage.has(key), false)
  assert.equal(first.calls.payments.length, 0)
})

test('paid detail without the exact payment contract cannot clear recovery state', async () => {
  const attempt = attemptFor(7, 'abcdefghijklmnopqrstuvwx_123456789099', { orderId: 'O-1' })
  const key = checkoutAttemptStorageKey('7', '', API_SCOPE)
  const storage = new Map([[key, attempt], ['cart', structuredClone(CART)]])
  const page = checkout({ storage, orderDetail: async id => ({ orderId: id, uid: 7, shopId: 2,
    payPrice: '5.00', paid: 1, refundStatus: 0 }) })
  await page.page.continueAttempt()
  assert.equal(storage.has(key), true)
  assert.equal(page.calls.payments.length, 0)
})

test('account switch during capability lookup prevents posting the old cart using the new account', async () => {
  const lookup = deferred()
  const page = checkout({ orderCreateStatus: () => lookup.promise })
  const pending = page.page.pay()
  page.main.member = { id: 8 }
  await tick()
  lookup.resolve({ creationConfirmationVersion: 1, state: 'NOT_FOUND' })
  await pending
  assert.equal(page.calls.created.length, 0)
  assert.equal(page.calls.payments.length, 0)
  assert.equal(page.page.visibleCart.value.length, 0)
})

test('drink-card checkout requires complete SKU card prices; configured zero remains valid', async () => {
  const missingCart = structuredClone(CARD_CART)
  delete missingCart[0].drinkCardPriceTenths
  const missing = checkout({ storage: new Map([['cart', missingCart]]) })
  await missing.page.refreshDrinkCardWallet()
  assert.equal(missing.page.drinkCardEstimateTenths.value, null)
  assert.equal(missing.page.drinkCardAvailable.value, false)
  assert.deepEqual(missing.calls.wallets, [], 'missing price must block before wallet lookup')
  missing.page.setPayType('drink_card')
  assert.notEqual(missing.page.payType.value, 'drink_card')
  missing.page.payType.value = 'drink_card'
  await missing.page.pay()
  assert.equal(missing.calls.statuses.length, 0)
  assert.equal(missing.calls.created.length, 0)
  assert.equal(missing.calls.payments.length, 0)
  assert.ok(missing.calls.notices.some(text => text.includes('未配置有效水卡价')))

  const zeroCart = structuredClone(CARD_CART)
  zeroCart[0].drinkCardPriceTenths = 0
  const zero = checkout({ storage: new Map([['cart', zeroCart]]), getWallet: async () => ({ drinkCardTenths: 0 }) })
  await zero.page.refreshDrinkCardWallet()
  assert.equal(zero.page.drinkCardEstimateTenths.value, 0)
  assert.equal(zero.page.drinkCardAvailable.value, true)
  zero.page.setPayType('drink_card')
  assert.equal(zero.page.payType.value, 'drink_card')
})

test('drink-card checkout fails closed on insufficient balance, wallet failure, coupon, and mismatched API scope', async () => {
  const low = checkout({ storage: new Map([['cart', structuredClone(CARD_CART)]]),
    getWallet: async shopId => ({ drinkCardTenths: shopId === 1001 ? 3 : 100 }) })
  await low.page.refreshDrinkCardWallet()
  assert.deepEqual(low.calls.wallets, [1001], 'wallet lookup must use bar shop id, not mall shop id')
  assert.equal(low.page.drinkCardAvailable.value, false)
  assert.match(low.page.drinkCardAvailabilityMessage.value, /余额不足/)
  low.page.payType.value = 'drink_card'
  await low.page.pay()
  assert.equal(low.calls.created.length, 0)

  const failedWallet = checkout({ storage: new Map([['cart', structuredClone(CARD_CART)]]),
    getWallet: async () => { throw new Error('offline') } })
  await failedWallet.page.refreshDrinkCardWallet()
  assert.equal(failedWallet.page.drinkCardAvailable.value, false)
  assert.match(failedWallet.page.drinkCardAvailabilityMessage.value, /读取失败/)

  const coupon = checkout({ storage: new Map([['cart', structuredClone(CARD_CART)]]) })
  coupon.page.coupon.value = { id: 123, value: '1.00' }
  await coupon.page.refreshDrinkCardWallet()
  assert.deepEqual(coupon.calls.wallets, [])
  assert.match(coupon.page.drinkCardAvailabilityMessage.value, /不支持优惠券/)

  const takeout = checkout({ storage: new Map([['cart', structuredClone(CARD_CART)]]) })
  takeout.main.orderType = 'takeout'
  await takeout.page.refreshDrinkCardWallet()
  assert.deepEqual(takeout.calls.wallets, [])
  assert.match(takeout.page.drinkCardAvailabilityMessage.value, /仅支持店内订单/)
  takeout.page.payType.value = 'drink_card'
  await takeout.page.pay()
  assert.equal(takeout.calls.created.length, 0)

  const scopeMismatch = checkout({ storage: new Map([['cart', structuredClone(CARD_CART)]]), BAR_API_URL: 'https://bar.other/app-api' })
  await scopeMismatch.page.refreshDrinkCardWallet()
  assert.deepEqual(scopeMismatch.calls.wallets, [])
  assert.equal(scopeMismatch.page.drinkCardAvailable.value, false)
  assert.match(scopeMismatch.page.drinkCardAvailabilityMessage.value, /服务环境不一致/)
})

test('drink-card creation requires the new create-status capability before POST', async () => {
  const page = checkout({ storage: new Map([['cart', structuredClone(CARD_CART)]]),
    orderCreateStatus: async () => ({ creationConfirmationVersion: 1, state: 'NOT_FOUND' }) })
  await page.page.refreshDrinkCardWallet()
  page.page.setPayType('drink_card')
  await page.page.pay()
  assert.equal(page.calls.statuses.length, 1)
  assert.equal(page.calls.created.length, 0)
  assert.equal(page.calls.payments.length, 0)
  assert.ok(page.calls.notices.some(text => text.includes('不支持水卡支付确认')))
})

test('drink-card payment uses frozen server tenths after confirmation and keeps payment recovery durable', async () => {
  let detailReads = 0
  const page = checkout({ storage: new Map([['cart', structuredClone(CARD_CART)]]),
    orderCreateStatus: async () => ({ creationConfirmationVersion: 1, drinkCardPaymentVersion: 1, state: 'NOT_FOUND' }),
    orderDetail: async id => {
      detailReads += 1
      return cardOrder({ orderId: String(id), paid: detailReads > 1 ? 1 : 0, drinkCardTenthsPayable: 6 })
    } })
  await page.page.refreshDrinkCardWallet()
  page.page.setPayType('drink_card')
  assert.equal(page.page.drinkCardEstimateTenths.value, 4, 'local cart estimate intentionally differs from server freeze')
  await page.page.pay()

  assert.equal(page.calls.created.length, 1)
  assert.equal(page.calls.created[0].payAsset, 'DRINK_CARD')
  assert.equal(page.calls.created[0].payType, 'drink_card')
  assert.equal(page.calls.payments.length, 1)
  assert.deepEqual(JSON.parse(JSON.stringify(page.calls.payments[0])),
    { uni: 'O-1', paytype: 'drink_card', confirmedDrinkCardTenths: 6 })
  assert.equal(Object.hasOwn(page.calls.payments[0], 'confirmedPayPrice'), false)
  assert.equal(Object.hasOwn(page.calls.payments[0], 'from'), false)
  assert.match(page.calls.modals[0].content, /0\.6张/)
  const attemptKey = checkoutAttemptStorageKey('7', '', API_SCOPE)
  assert.equal(page.storage.has(attemptKey), false, 'confirmed paid result clears only the matching attempt')
  assert.ok(page.calls.events.indexOf(`write:${attemptKey}`) < page.calls.events.indexOf('payment'))
})

test('canceling the exact drink-card confirmation does not call debit and preserves the created attempt', async () => {
  const page = checkout({ storage: new Map([['cart', structuredClone(CARD_CART)]]),
    orderCreateStatus: async () => ({ creationConfirmationVersion: 1, drinkCardPaymentVersion: 1, state: 'NOT_FOUND' }),
    orderDetail: async id => cardOrder({ orderId: String(id) }),
    uni: { showModal: value => value.success({ confirm: false }) } })
  await page.page.refreshDrinkCardWallet()
  page.page.setPayType('drink_card')
  await page.page.pay()
  const key = checkoutAttemptStorageKey('7', '', API_SCOPE)
  assert.equal(page.calls.created.length, 1)
  assert.equal(page.calls.payments.length, 0)
  assert.equal(page.storage.get(key).orderId, 'O-1')
  assert.equal(page.storage.get(key).paymentAttempted, false)
  assert.ok(page.calls.notices.some(text => text.includes('取消了水卡扣卡确认')))
})

test('wallet response arriving after an account switch is discarded and cannot enable checkout', async () => {
  const wait = deferred()
  const page = checkout({ storage: new Map([['cart', structuredClone(CARD_CART)]]), getWallet: () => wait.promise })
  const loading = page.page.refreshDrinkCardWallet()
  assert.equal(page.page.drinkCardWalletLoading.value, true)
  page.main.member = { id: 8, mobile: '13900000000' }
  page.lifecycle.show()
  await vue.nextTick()
  wait.resolve({ drinkCardTenths: 100 })
  await loading
  assert.equal(page.page.visibleCart.value.length, 0)
  assert.equal(page.page.drinkCardBalance.value, null)
  assert.equal(page.page.drinkCardAvailable.value, false)
  await page.page.pay()
  assert.equal(page.calls.created.length, 0)
  assert.equal(page.calls.payments.length, 0)
})

test('paid drink-card recovery verifies the card asset and queries without another debit', async () => {
  const attempt = attemptFor(7, 'abcdefghijklmnopqrstuvwx_123456789188', { orderId: 'O-1', payAsset: 'DRINK_CARD' })
  const key = checkoutAttemptStorageKey('7', '', API_SCOPE)
  const storage = new Map([[key, attempt], ['cart', structuredClone(CARD_CART)],
    [checkoutCartOwnerStorageKey(API_SCOPE), { uid: '7', tenantId: '', apiScope: API_SCOPE }]])
  const page = checkout({ storage, orderCreateStatus: async () => ({
    creationConfirmationVersion: 1, drinkCardPaymentVersion: 1, state: 'CREATED', orderId: 'O-1',
  }), orderDetail: async id => cardOrder({ orderId: String(id), paid: 1 }) })
  await page.page.continueAttempt()
  assert.deepEqual(page.calls.details, ['O-1'])
  assert.equal(page.calls.payments.length, 0)
  assert.equal(storage.has(key), false)
  assert.ok(page.calls.routes.some(path => path.includes('/pages-order/orders/detail?id=O-1')))
})

test('paymentAttempted drink-card recovery remains query-only', async () => {
  const attempt = attemptFor(7, 'abcdefghijklmnopqrstuvwx_123456789189', {
    orderId: 'O-1', paymentAttempted: true, payAsset: 'DRINK_CARD',
  })
  const key = checkoutAttemptStorageKey('7', '', API_SCOPE)
  const storage = new Map([[key, attempt], ['cart', structuredClone(CARD_CART)],
    [checkoutCartOwnerStorageKey(API_SCOPE), { uid: '7', tenantId: '', apiScope: API_SCOPE }]])
  const page = checkout({ storage, orderDetail: async id => cardOrder({ orderId: String(id) }) })
  await page.page.continueAttempt()
  assert.deepEqual(page.calls.details, ['O-1'])
  assert.equal(page.calls.payments.length, 0)
  assert.equal(storage.get(key).paymentAttempted, true)
  assert.ok(page.calls.notices.some(text => text.includes('只能查询订单状态')))
})

test('frozen drink-card order can be queried after the current cart changes and loses its price', async () => {
  const attempt = attemptFor(7, 'abcdefghijklmnopqrstuvwx_123456789190', {
    orderId: 'O-1', payAsset: 'DRINK_CARD',
  })
  const key = checkoutAttemptStorageKey('7', '', API_SCOPE)
  const changedCart = structuredClone(CARD_CART)
  changedCart[0].price = '1.00'
  changedCart[0].drinkCardPriceTenths = null
  const storage = new Map([[key, attempt], ['cart', changedCart],
    [checkoutCartOwnerStorageKey(API_SCOPE), { uid: '7', tenantId: '', apiScope: API_SCOPE }]])
  const page = checkout({ storage,
    orderCreateStatus: async () => ({ creationConfirmationVersion: 1, drinkCardPaymentVersion: 1,
      state: 'CREATED', orderId: 'O-1' }),
    orderDetail: async id => cardOrder({ orderId: String(id) }),
  })
  assert.equal(page.page.drinkCardAvailable.value, false)
  await page.page.checkAttemptStatus()
  assert.deepEqual(page.calls.details, ['O-1'])
  assert.equal(page.calls.created.length, 0)
  assert.equal(page.calls.payments.length, 0)
  assert.equal(storage.get(key).orderId, 'O-1')
  assert.ok(page.calls.notices.some(text => text.includes('需要你单独确认')))
})

test('frozen drink-card order can be queried when the current wallet is below the cart estimate', async () => {
  const attempt = attemptFor(7, 'abcdefghijklmnopqrstuvwx_123456789191', {
    orderId: 'O-1', payAsset: 'DRINK_CARD',
  })
  const key = checkoutAttemptStorageKey('7', '', API_SCOPE)
  const storage = new Map([[key, attempt], ['cart', structuredClone(CARD_CART)],
    [checkoutCartOwnerStorageKey(API_SCOPE), { uid: '7', tenantId: '', apiScope: API_SCOPE }]])
  const page = checkout({ storage, getWallet: async () => ({ drinkCardTenths: 0 }),
    orderCreateStatus: async () => ({ creationConfirmationVersion: 1, drinkCardPaymentVersion: 1,
      state: 'CREATED', orderId: 'O-1' }),
    orderDetail: async id => cardOrder({ orderId: String(id) }),
  })
  await page.page.refreshDrinkCardWallet()
  assert.equal(page.page.drinkCardAvailable.value, false)
  await page.page.checkAttemptStatus()
  assert.deepEqual(page.calls.details, ['O-1'])
  assert.equal(page.calls.created.length, 0)
  assert.equal(page.calls.payments.length, 0)
  assert.equal(storage.get(key).orderId, 'O-1')
})

test('trusted insufficient-card rejection unlocks only the same frozen order for explicit retry after top-up', async () => {
  const storage = new Map([['cart', structuredClone(CARD_CART)]])
  let balance = 4
  let paymentCalls = 0
  const orderDetail = async id => cardOrder({
    orderId: String(id),
    paid: paymentCalls >= 2 ? 1 : 0,
  })
  const first = checkout({ storage,
    getWallet: async () => ({ drinkCardTenths: balance }),
    orderCreateStatus: async () => ({ creationConfirmationVersion: 1, drinkCardPaymentVersion: 1, state: 'NOT_FOUND' }),
    orderDetail,
    payUnify: async () => {
      paymentCalls += 1
      if (paymentCalls === 1) throw { code: 1090000001, data: { code: 1090000001 }, res: { statusCode: 200 } }
      return { status: 'ok' }
    },
  })
  await first.page.refreshDrinkCardWallet()
  first.page.setPayType('drink_card')
  await first.page.pay()

  const key = checkoutAttemptStorageKey('7', '', API_SCOPE)
  const declinedAttempt = storage.get(key)
  assert.equal(first.calls.created.length, 1)
  assert.equal(first.calls.payments.length, 1)
  assert.equal(declinedAttempt.paymentAttempted, false)
  assert.equal(declinedAttempt.orderId, 'O-1')
  assert.equal(declinedAttempt.requestId, first.calls.created[0].requestId)
  assert.equal(declinedAttempt.payload.payAsset, 'DRINK_CARD')
  assert.deepEqual(storage.get('cart'), CARD_CART, 'the original cart remains available for recovery')
  assert.ok(first.calls.notices.some(text => text.includes('服务端确认原订单尚未扣卡')))

  balance = 10
  const second = checkout({ storage,
    getWallet: async () => ({ drinkCardTenths: balance }),
    orderDetail,
    payUnify: async () => {
      paymentCalls += 1
      return { status: 'ok' }
    },
  })
  assert.equal(second.page.recoveryAttempt.value.requestId, declinedAttempt.requestId)
  await second.page.refreshDrinkCardWallet()
  assert.equal(second.page.drinkCardAvailable.value, true)
  await second.page.continueAttempt()

  assert.equal(second.calls.created.length, 0, 'retry must use the existing order rather than create another one')
  assert.equal(second.calls.payments.length, 1)
  assert.deepEqual(JSON.parse(JSON.stringify(second.calls.payments[0])), {
    uni: 'O-1', paytype: 'drink_card', confirmedDrinkCardTenths: 6,
  })
  assert.equal(storage.has(key), false, 'the attempt clears only after server detail confirms the retry paid')
})

test('late insufficient-card response after account switch cannot unlock the old account attempt', async () => {
  const attempt = attemptFor(7, 'abcdefghijklmnopqrstuvwx_123456789192', {
    orderId: 'O-1', payAsset: 'DRINK_CARD',
  })
  const key = checkoutAttemptStorageKey('7', '', API_SCOPE)
  const storage = new Map([[key, attempt], ['cart', structuredClone(CARD_CART)],
    [checkoutCartOwnerStorageKey(API_SCOPE), { uid: '7', tenantId: '', apiScope: API_SCOPE }]])
  const response = deferred()
  const page = checkout({ storage,
    orderDetail: async id => cardOrder({ orderId: String(id) }),
    payUnify: () => response.promise,
  })
  const pending = page.page.continueAttempt()
  await tick()
  assert.equal(page.calls.payments.length, 1)
  assert.equal(storage.get(key).paymentAttempted, true)

  page.main.member = { id: 8, mobile: '13900000000' }
  page.lifecycle.show()
  await vue.nextTick()
  response.reject({ code: 1090000001, data: { code: 1090000001 }, res: { statusCode: 200 } })
  await pending

  assert.equal(storage.get(key).requestId, attempt.requestId)
  assert.equal(storage.get(key).paymentAttempted, true)
  assert.equal(storage.has(checkoutAttemptStorageKey('8', '', API_SCOPE)), false)
})

test('late insufficient-card response after same-account hide and show remains query-only', async () => {
  const attempt = attemptFor(7, 'abcdefghijklmnopqrstuvwx_123456789196', {
    orderId: 'O-1', payAsset: 'DRINK_CARD',
  })
  const key = checkoutAttemptStorageKey('7', '', API_SCOPE)
  const storage = new Map([[key, attempt], ['cart', structuredClone(CARD_CART)],
    [checkoutCartOwnerStorageKey(API_SCOPE), { uid: '7', tenantId: '', apiScope: API_SCOPE }]])
  const response = deferred()
  const page = checkout({ storage,
    orderDetail: async id => cardOrder({ orderId: String(id) }),
    payUnify: () => response.promise,
  })

  const pending = page.page.continueAttempt()
  await tick()
  assert.equal(page.calls.payments.length, 1)
  assert.equal(storage.get(key).paymentAttempted, true)

  page.lifecycle.hide()
  page.lifecycle.show()
  await vue.nextTick()
  response.reject({ code: 1090000001, data: { code: 1090000001 }, res: { statusCode: 200 } })
  await pending

  assert.equal(storage.get(key).requestId, attempt.requestId)
  assert.equal(storage.get(key).paymentAttempted, true, 'the stale flow cannot release the debit guard')
  assert.equal(page.calls.payments.length, 1)

  await page.page.continueAttempt()
  assert.equal(page.calls.payments.length, 1, 're-entry after the stale response only queries the server')
  assert.equal(storage.get(key).paymentAttempted, true)
  assert.equal(page.calls.details.length, 3)
})

test('late insufficient-card response cannot reset a replaced recovery request', async () => {
  const attempt = attemptFor(7, 'abcdefghijklmnopqrstuvwx_123456789193', {
    orderId: 'O-1', payAsset: 'DRINK_CARD',
  })
  const key = checkoutAttemptStorageKey('7', '', API_SCOPE)
  const storage = new Map([[key, attempt], ['cart', structuredClone(CARD_CART)],
    [checkoutCartOwnerStorageKey(API_SCOPE), { uid: '7', tenantId: '', apiScope: API_SCOPE }]])
  const response = deferred()
  const page = checkout({ storage,
    orderDetail: async id => cardOrder({ orderId: String(id) }),
    payUnify: () => response.promise,
  })
  const pending = page.page.continueAttempt()
  await tick()
  assert.equal(page.calls.payments.length, 1)

  const replacement = attemptFor(7, 'abcdefghijklmnopqrstuvwx_123456789194', {
    orderId: 'O-2', paymentAttempted: true, payAsset: 'DRINK_CARD',
  })
  storage.set(key, replacement)
  response.reject({ code: 1090000001, data: { code: 1090000001 }, res: { statusCode: 200 } })
  await pending

  assert.equal(storage.get(key).requestId, replacement.requestId)
  assert.equal(storage.get(key).orderId, 'O-2')
  assert.equal(storage.get(key).paymentAttempted, true)
})

test('explicit unknown order asset cannot clear a cash recovery attempt or invoke payment', async () => {
  const attempt = attemptFor(7, 'abcdefghijklmnopqrstuvwx_123456789195', {
    orderId: 'O-1', paymentAttempted: true,
  })
  const key = checkoutAttemptStorageKey('7', '', API_SCOPE)
  const storage = new Map([[key, attempt], ['cart', structuredClone(CART)],
    [checkoutCartOwnerStorageKey(API_SCOPE), { uid: '7', tenantId: '', apiScope: API_SCOPE }]])
  const page = checkout({ storage, orderDetail: async id => ({
    orderId: String(id), uid: 7, shopId: 2, paymentConfirmationVersion: 1,
    payAsset: 'UNKNOWN_ASSET', payPrice: '5.00', paid: 1, cancelStatus: 0, refundStatus: 0,
  }) })

  await page.page.continueAttempt()

  assert.equal(storage.get(key).requestId, attempt.requestId)
  assert.equal(storage.get(key).paymentAttempted, true)
  assert.equal(page.calls.payments.length, 0)
  assert.ok(page.calls.notices.some(text => text.includes('支付资产与当前操作不一致')))
})
