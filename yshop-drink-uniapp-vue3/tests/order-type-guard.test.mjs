import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { createRequire } from 'node:module'
import vm from 'node:vm'
import {
  CUSTOMER_ORDER_TYPE_CAPABILITIES,
  isCustomerOrderTypeEnabled,
  ORDER_TYPE_DISABLED_MESSAGE,
} from '../pages-checkout/utils/order-capabilities.js'
import {
  couponScopeLabel,
  customerOrderStatusLabel,
  customerOrderTypeLabel,
  couponDiscountLabel,
  couponScopeTargetLabel,
} from '../utils/customer-order-display.js'
import {
  checkoutAttemptStorageKey,
  checkoutCartOwnerStorageKey,
  clearCheckoutAttemptIfMatches,
  makeCheckoutAttempt,
  persistCheckoutAttempt,
  readCheckoutAttempt,
} from '../utils/checkout-attempt.js'
import {
  confirmDrinkCardPayment,
  confirmOrderPayment,
  exactDrinkCardAmount,
  exactOrderAmount,
} from '../pages-checkout/utils/order-payment.js'
import { formatTenths } from '../utils/bar-format.js'

const require = createRequire(import.meta.url)
const vue = require('vue')
const API_SCOPE = 'https://unit.test/app-api'
const CART = [{ id: 1, number: 2, price: '8.50', valueStr: '杯', name: '店内商品' }]
const CARD_CART = [{ id: 1, number: 1, price: '88.88', valueStr: '杯', name: '店内商品',
  barShopId: 1001, barApiScope: API_SCOPE, drinkCardPriceTenths: 4 }]

const stripImports = source => source.replace(/^import[\s\S]*?from\s+['"][^'"]+['"]\s*;?/gm, '')

function mountPayPage({ orderType = 'takein', cart = CART, attempt = null } = {}) {
  const main = vue.reactive({
    member: { id: 7, mobile: '13800000000' },
    store: { id: 2, status: 1, distance: 0, deliveryPrice: 0 },
    orderType,
    address: { id: 99 },
    mycoupon: {},
    DEL_COUPON() { this.mycoupon = {} },
    SET_ORDER_TYPE(value) { this.orderType = value },
  })
  const calls = { statuses: [], created: [], details: [], payments: [], wallets: [], coupons: [],
    modals: [], notices: [], routes: [], storageWrites: [] }
  const storage = new Map()
  if (Array.isArray(cart)) storage.set('cart', structuredClone(cart))
  if (attempt) storage.set(checkoutAttemptStorageKey('7', '', API_SCOPE), attempt)
  const lifecycle = {}
  const uni = {
    showToast: value => calls.notices.push(value.title),
    hideLoading() {},
    getStorageSync: key => storage.has(key) ? storage.get(key) : '',
    setStorageSync: (key, value) => {
      calls.storageWrites.push(key)
      storage.set(key, structuredClone(value))
    },
    setStorage() { calls.storageWrites.push('async') },
    removeStorageSync: key => storage.delete(key),
    showModal: options => {
      calls.modals.push(options)
      options.success({ confirm: true })
    },
    navigateTo: value => calls.routes.push(value.url),
    switchTab: value => calls.routes.push(value.url),
  }
  const context = vm.createContext({ useBrandNavigation: () => {},
    ...vue,
    ref: vue.ref,
    computed: vue.computed,
    watch: vue.watch,
    useMainStore: () => main,
    storeToRefs: store => Object.fromEntries(Object.keys(store).map(key => [key, vue.toRef(store, key)])),
    onLoad: callback => { lifecycle.load = callback },
    onShow: callback => { lifecycle.show = callback },
    onHide: callback => { lifecycle.hide = callback },
    onPullDownRefresh() {},
    isWeixin: () => false,
    VUE_APP_API_URL: API_SCOPE,
    BAR_API_URL: API_SCOPE,
    isCustomerOrderTypeEnabled,
    ORDER_TYPE_DISABLED_MESSAGE,
    confirmDrinkCardPayment,
    confirmOrderPayment,
    exactDrinkCardAmount,
    exactOrderAmount,
    formatTenths,
    checkoutAttemptStorageKey,
    checkoutCartOwnerStorageKey,
    makeCheckoutAttempt,
    persistCheckoutAttempt,
    readCheckoutAttempt,
    clearCheckoutAttemptIfMatches,
    createCheckoutRequestId: () => 'R'.repeat(48),
    couponCount: async data => { calls.coupons.push(data); return 0 },
    getWallet: async shopId => { calls.wallets.push(shopId); return { drinkCardTenths: 100 } },
    orderCreateStatus: async requestId => {
      calls.statuses.push(requestId)
      return { creationConfirmationVersion: 1, drinkCardPaymentVersion: 1, state: 'NOT_FOUND' }
    },
    orderSubmit: async payload => { calls.created.push(payload); return { creationConfirmationVersion: 1, orderId: 'O-1' } },
    orderDetail: async id => {
      calls.details.push(String(id))
      return { orderId: String(id), uid: 7, shopId: 2, paymentConfirmationVersion: 1,
        payPrice: '8.50', paid: 0, cancelStatus: 0, refundStatus: 0 }
    },
    payUnify: async payload => { calls.payments.push(payload); return { status: 'ok' } },
    uni,
  })
  let source = readFileSync(new URL('../pages-checkout/pay/pay.vue', import.meta.url), 'utf8')
    .match(/<script setup>([\s\S]*?)<\/script>/)[1]
  source = stripImports(source)
  source += '\nglobalThis.page = { pay, submit, buildOrderPayload, getCoupons, refreshDrinkCardWallet, setPayType, continueAttempt, replayAttempt, restartWithStoreOrder, orderTypeEnabled, recoveryAttemptOrderTypeEnabled, replayAllowed, coupons }'
  vm.runInContext(source, context)
  lifecycle.load({})
  return { page: context.page, main, calls, storage, lifecycle, uni }
}

function mountCartPage(orderType) {
  const main = vue.reactive({
    orderType,
    address: {},
    store: { id: 2, status: 1, distance: 0, far: 0 },
    location: {},
    isLogin: true,
  })
  const calls = { routes: [], writes: [], loading: 0, notices: [] }
  const uni = {
    showToast: value => calls.notices.push(value.title),
    showLoading: () => { calls.loading += 1 },
    hideLoading() {},
    setStorageSync: (key, value) => calls.writes.push([key, value]),
    navigateTo: value => calls.routes.push(value.url),
  }
  const context = vm.createContext({ useBrandNavigation: () => {},
    ...vue,
    ref: vue.ref,
    computed: vue.computed,
    useMainStore: () => main,
    storeToRefs: store => Object.fromEntries(Object.keys(store).map(key => [key, vue.toRef(store, key)])),
    onLoad() {},
    onShow() {},
    isCustomerOrderTypeEnabled,
    ORDER_TYPE_DISABLED_MESSAGE,
    uni,
  })
  let source = readFileSync(new URL('../pages-checkout/cart/cart.vue', import.meta.url), 'utf8')
    .match(/<script setup>([\s\S]*?)<\/script>/)[1]
  source = stripImports(source)
  source += '\nglobalThis.page = { toPay, cart, orderTypeEnabled }'
  vm.runInContext(source, context)
  return { page: context.page, main, calls }
}

function mountAddressPage({ scene, choose = true }) {
  const main = vue.reactive({
    addresses: [],
    isLogin: true,
    orderType: 'takein',
    SET_ADDRESS(value) { this.selectedAddress = value },
    SET_ORDER_TYPE(value) { this.orderType = value },
    SET_STORE(value) { this.store = value },
    SET_LOCATION(value) { this.location = value },
    SET_ADDRESSES(value) { this.addresses = value },
  })
  const calls = { notices: [], routes: [], distance: 0 }
  const lifecycle = {}
  const uni = {
    showToast: value => calls.notices.push(value.title),
    navigateBack: () => calls.routes.push('back'),
    navigateTo: value => calls.routes.push(value.url),
    showModal() {},
  }
  const context = vm.createContext({ useBrandNavigation: () => {},
    ...vue,
    ref: vue.ref,
    computed: vue.computed,
    useMainStore: () => main,
    storeToRefs: store => Object.fromEntries(Object.keys(store).map(key => [key, vue.toRef(store, key)])),
    onLoad: callback => { lifecycle.load = callback },
    onShow() {},
    addressAll: async () => [],
    addressDelete: async () => true,
    shopGetDistanceFromLocation: async () => { calls.distance += 1; return 0 },
    uni,
  })
  let source = readFileSync(new URL('../pages-user/address/address.vue', import.meta.url), 'utf8')
    .match(/<script setup>([\s\S]*?)<\/script>/)[1]
  source = stripImports(source)
  source += '\nglobalThis.page = { chooseAddress, checkoutAddressSelectionDisabled }'
  vm.runInContext(source, context)
  lifecycle.load({ scene, is_choose: choose ? 'true' : '' })
  return { page: context.page, main, calls }
}

function mountPackagesPage({
  orderType = 'takein',
  shopId = 2,
  options = { amount: '10', shop_id: '2', type: '1' },
  couponRows = [],
} = {}) {
  const calls = { requests: [], selections: [], routes: [], notices: [], stoppedRefresh: 0, pending: [], resolveCoupon: null }
  const main = vue.reactive({
    isLogin: true,
    orderType,
    store: { id: shopId },
    mycoupon: {},
    SET_COUPON(value) { calls.selections.push(value); this.mycoupon = value },
    DEL_COUPON() { this.mycoupon = {} },
  })
  const lifecycle = {}
  const context = vm.createContext({ useBrandNavigation: () => {},
    ...vue,
    ref: vue.ref,
    watch: vue.watch,
    useMainStore: () => main,
    storeToRefs: store => ({ isLogin: vue.toRef(store, 'isLogin') }),
    onLoad: fn => { lifecycle.load = fn },
    onPullDownRefresh: fn => { lifecycle.refresh = fn },
    couponMine: params => {
      calls.requests.push(structuredClone(params))
      let response = couponRows
      if (couponRows === 'deferred') {
        response = new Promise(resolve => { calls.resolveCoupon = resolve })
      }
      const pending = couponRows === 'reject' ? Promise.reject(new Error('synthetic unavailable API')) : Promise.resolve(response)
      calls.pending.push(pending)
      return pending
    },
    clearCouponSelection: ({ couponRef, couponIdRef, main: target }) => {
      couponRef.value = {}
      couponIdRef.value = 0
      target.DEL_COUPON()
    },
    couponScopeLabel: value => String(value),
    formatDateTime: value => String(value || ''),
    prePage: () => ({}),
    uni: {
      stopPullDownRefresh: () => { calls.stoppedRefresh += 1 },
      showToast: value => calls.notices.push(value.title),
      navigateBack: () => calls.routes.push('back'),
    },
  })
  const source = readFileSync(new URL('../pages-checkout/packages/index.vue', import.meta.url), 'utf8')
    .match(/<script setup>([\s\S]*?)<\/script>/)[1]
  vm.runInContext(stripImports(source) + '\nglobalThis.page = { getCoupons, useCouponWith, coupons, coupon, couponContextIsCurrent }', context)
  lifecycle.load(options)
  const settle = async () => {
    await Promise.allSettled(calls.pending)
    await new Promise(resolve => setImmediate(resolve))
    await vue.nextTick()
  }
  return { page: context.page, main, calls, lifecycle, settle }
}

test('the customer order capability is exact and fails closed for legacy or malformed values', () => {
  assert.deepEqual(Object.keys(CUSTOMER_ORDER_TYPE_CAPABILITIES), ['takein', 'takeout', 'desk'])
  assert.equal(isCustomerOrderTypeEnabled('takein'), true)
  for (const value of ['takeout', 'desk', 'take-in', 'TOUT', 'toString', '', null, undefined, 0]) {
    assert.equal(isCustomerOrderTypeEnabled(value), false, String(value))
  }
})

test('customer display labels avoid inferring old order or coupon types', () => {
  assert.equal(customerOrderTypeLabel('takein'), '店内订单')
  assert.equal(customerOrderTypeLabel('takeout'), '历史类型待核对')
  assert.equal(customerOrderTypeLabel('desk'), '历史类型待核对')
  assert.equal(customerOrderTypeLabel('unknown'), '订单类型待核对')
  assert.equal(couponScopeLabel(0), '店内消费')
  assert.equal(couponScopeLabel('1'), '店内消费')
  assert.equal(couponScopeLabel(2), '历史范围未启用')
  assert.equal(couponScopeLabel(null), '适用范围待核对')

  const base = { paid: 1, refundStatus: 0 }
  assert.equal(customerOrderStatusLabel({ ...base, status: 0 }), '待履约')
  assert.equal(customerOrderStatusLabel({ ...base, status: 1 }), '履约中')
  assert.equal(customerOrderStatusLabel({ ...base, status: 2 }), '已收货')
  assert.equal(customerOrderStatusLabel({ ...base, status: 3 }), '已完成')
  assert.equal(customerOrderStatusLabel({ ...base, status: 99 }), '未知状态')
  assert.equal(customerOrderStatusLabel({ paid: 1, refundStatus: 0, status: null }), '未知状态')
  assert.equal(customerOrderStatusLabel({ paid: null, refundStatus: 0, status: 0 }), '未知状态')
  assert.equal(customerOrderStatusLabel({ ...base, refundStatus: 1, status: 0 }), '申请退款中')
})

test('takeout and desk cannot submit, build a payload, request payment, or fetch checkout APIs', async () => {
  for (const orderType of ['takeout', 'desk']) {
    const page = mountPayPage({ orderType, cart: CARD_CART })
    assert.equal(page.page.orderTypeEnabled.value, false)
    await page.page.submit()
    await page.page.pay()
    page.page.setPayType('weixin')
    page.page.setPayType('drink_card')
    await page.page.getCoupons()
    assert.equal(await page.page.refreshDrinkCardWallet(), false)
    assert.throws(() => page.page.buildOrderPayload(), error => error.message === ORDER_TYPE_DISABLED_MESSAGE)
    assert.deepEqual(page.calls.statuses, [])
    assert.deepEqual(page.calls.created, [])
    assert.deepEqual(page.calls.details, [])
    assert.deepEqual(page.calls.payments, [])
    assert.deepEqual(page.calls.wallets, [])
    assert.deepEqual(page.calls.coupons, [])
    assert.deepEqual(page.calls.modals, [])
    assert.ok(page.calls.notices.includes(ORDER_TYPE_DISABLED_MESSAGE))
  }
})

test('a stored takeout recovery request cannot be replayed or paid after the current mode is takein', async () => {
  const requestId = 'R'.repeat(48)
  const attempt = makeCheckoutAttempt({ uid: '7', tenantId: '', apiScope: API_SCOPE, requestId,
    intent: 'legacy takeout', orderId: 'OLD-1', paymentAttempted: false,
    payload: { requestId, orderType: 'takeout', shopId: 2, productId: ['1'], spec: ['杯'], number: ['1'], payType: 'yue' } })
  const page = mountPayPage({ orderType: 'takein', attempt })
  page.page.replayAllowed.value = true
  assert.equal(page.page.recoveryAttemptOrderTypeEnabled.value, false)
  await page.page.continueAttempt()
  await page.page.replayAttempt()
  assert.deepEqual(page.calls.statuses, [])
  assert.deepEqual(page.calls.details, [])
  assert.deepEqual(page.calls.created, [])
  assert.deepEqual(page.calls.payments, [])
  assert.deepEqual(page.calls.modals, [])
  assert.ok(page.calls.notices.includes(ORDER_TYPE_DISABLED_MESSAGE))
})

test('takein remains the only current order payload and explicit restart is user initiated', () => {
  const page = mountPayPage({ orderType: 'takein' })
  const payload = page.page.buildOrderPayload()
  assert.equal(payload.orderType, 'takein')
  assert.equal(payload.addressId, 0)
  assert.equal(payload.gettime, 0)

  const legacy = mountPayPage({ orderType: 'desk' })
  legacy.page.restartWithStoreOrder()
  assert.equal(legacy.main.orderType, 'takein')
  assert.deepEqual(legacy.calls.routes, ['/pages/menu/menu'])
})

test('cart blocks unsupported stored modes before persistence or navigation and keeps takein checkout', () => {
  const legacy = mountCartPage('takeout')
  legacy.page.cart.value = structuredClone(CART)
  legacy.page.toPay()
  assert.deepEqual(legacy.calls.routes, [])
  assert.deepEqual(legacy.calls.writes, [])
  assert.equal(legacy.calls.loading, 0)
  assert.ok(legacy.calls.notices.includes(ORDER_TYPE_DISABLED_MESSAGE))

  const current = mountCartPage('takein')
  current.page.cart.value = structuredClone(CART)
  current.page.toPay()
  assert.deepEqual(current.calls.routes, ['/pages-checkout/pay/pay'])
  assert.equal(current.calls.writes.length, 1)
  assert.equal(current.calls.writes[0][0], 'cart')
  assert.equal(current.main.orderType, 'takein')
})

test('legacy address selection scenes cannot call distance lookup or change order type', async () => {
  const address = { id: 3, latitude: 30, longitude: 120 }
  const legacy = mountAddressPage({ scene: 'pay' })
  await legacy.page.chooseAddress(address)
  assert.equal(legacy.page.checkoutAddressSelectionDisabled.value, true)
  assert.equal(legacy.calls.distance, 0)
  assert.equal(legacy.main.orderType, 'takein')
  assert.equal(legacy.main.selectedAddress, undefined)
  assert.deepEqual(legacy.calls.routes, [])
  assert.ok(legacy.calls.notices.includes('当前不支持配送地址选择'))

  const scoreShop = mountAddressPage({ scene: 'scoreShop' })
  await scoreShop.page.chooseAddress(address)
  assert.equal(scoreShop.main.selectedAddress.id, address.id)
  assert.equal(scoreShop.main.orderType, 'takein')
  assert.deepEqual(scoreShop.calls.routes, ['back'])
})

test('customer order pages remove pickup, delivery and restaurant status copy while retaining receive actions', () => {
  const listPages = ['../pages/order/order.vue', '../pages-order/orders/orders.vue']
  for (const file of listPages) {
    const source = readFileSync(new URL(file, import.meta.url), 'utf8')
    const template = source.match(/<template>([\s\S]*?)<\/template>/)[1]
    assert.doesNotMatch(template, /取餐号|确认收到餐|自取|外卖|配送/)
    assert.match(template, /确认收货/)
    assert.match(source, /canReceiveOrder\(item\)/)
    assert.match(source, /orderReceive\(\{\s*uni:\s*order\.orderId\s*\}\)/)
  }

  const detail = readFileSync(new URL('../pages-order/orders/detail.vue', import.meta.url), 'utf8')
  const template = detail.match(/<template>([\s\S]*?)<\/template>/)[1]
  assert.doesNotMatch(template, /取餐号|取餐时间|请取餐|配送中|配送费|外卖|自取|制作中|确认收到餐/)
  assert.match(template, /customerOrderTypeLabel\(order\.orderType\)/)
  assert.match(template, /text="确认收货"/)
  assert.match(detail, /orderReceive\(\{uni:order\.orderId\}\)/)
  assert.match(detail, /await detail\(order\.orderId\)/)
})

test('checkout templates no longer expose transport, address, pickup-time or delivery-price choices', () => {
  const pages = [
    '../pages-checkout/pay/pay.vue',
    '../pages-checkout/cart/cart.vue',
    '../pages-checkout/shop/shop.vue',
    '../pages-checkout/packages/index.vue',
    '../pages-user/coupons/coupons.vue',
  ]
  for (const file of pages) {
    const source = readFileSync(new URL(file, import.meta.url), 'utf8')
    const template = source.match(/<template>([\s\S]*?)<\/template>/)[1]
    assert.doesNotMatch(template, /外卖配送|点餐自取|取餐时间|取餐号|配送费|配送距离|预计送达时间|外卖不配送/)
  }

  const address = readFileSync(new URL('../pages-user/address/address.vue', import.meta.url), 'utf8')
  assert.match(address, /checkoutAddressSelectionDisabled/)
  assert.doesNotMatch(address, /shopGetDistanceFromLocation|SET_ORDER_TYPE\('takeout'\)/)
  const packages = readFileSync(new URL('../pages-checkout/packages/index.vue', import.meta.url), 'utf8')
  const coupons = readFileSync(new URL('../pages-user/coupons/coupons.vue', import.meta.url), 'utf8')
  assert.doesNotMatch(packages + coupons, /外卖和自取|>自取<|>外卖</)
})

test('coupon checkout route accepts only type 1 and the current takein shop', async () => {
  const validCoupon = { id: 11, type: 0, least: '0', value: '1.00' }
  for (const options of [
    { amount: '10', shop_id: '2', type: '2' },
    { amount: '10', shop_id: '99', type: '1' },
    { amount: '10', shop_id: 'bad', type: '1' },
  ]) {
    const page = mountPackagesPage({ options, couponRows: [validCoupon] })
    await page.settle()
    assert.deepEqual(page.calls.requests, [])
    page.page.useCouponWith(validCoupon)
    assert.deepEqual(page.calls.selections, [])
    assert.deepEqual(page.calls.routes, [])
  }

  const wrongOrder = mountPackagesPage({ orderType: 'takeout', couponRows: [validCoupon] })
  await wrongOrder.settle()
  assert.deepEqual(wrongOrder.calls.requests, [])
  wrongOrder.page.useCouponWith(validCoupon)
  assert.deepEqual(wrongOrder.calls.selections, [])
})

test('valid type 1 coupon lookup retains scope 0 and 1 and rejects disabled scope 2', async () => {
  const scopes = [
    { id: 20, type: 0, least: '0', value: '1.00' },
    { id: 21, type: 1, least: '0', value: '1.00' },
    { id: 22, type: 2, least: '0', value: '1.00' },
  ]
  const listing = mountPackagesPage({ couponRows: scopes })
  await listing.settle()
  assert.deepEqual(listing.calls.requests, [{ shop_id: '2', type: '1', page: 1, pagesize: 10000 }])
  assert.deepEqual(listing.page.coupons.value.map(item => item.id), [20, 21])

  for (const coupon of scopes.slice(0, 2)) {
    const selection = mountPackagesPage({ couponRows: [coupon] })
    await selection.settle()
    selection.page.useCouponWith(coupon)
    assert.deepEqual(selection.calls.selections.map(item => item.id), [coupon.id])
    assert.deepEqual(selection.calls.routes, ['back'])
  }
  listing.page.useCouponWith(scopes[2])
  assert.deepEqual(listing.calls.selections, [])
})

test('shop changes invalidate pending coupon results and block later lookup or selection', async () => {
  const coupon = { id: 30, type: 1, least: '0', value: '1.00' }
  const cached = mountPackagesPage({ couponRows: [coupon] })
  await cached.settle()
  assert.equal(cached.page.coupons.value.length, 1)
  cached.main.store.id = 3
  await vue.nextTick()
  assert.equal(cached.page.coupons.value.length, 0)
  await cached.page.getCoupons()
  cached.page.useCouponWith(coupon)
  assert.equal(cached.calls.requests.length, 1)
  assert.deepEqual(cached.calls.selections, [])

  const changedOrder = mountPackagesPage({ couponRows: [coupon] })
  await changedOrder.settle()
  changedOrder.main.orderType = 'takeout'
  await vue.nextTick()
  await changedOrder.page.getCoupons()
  changedOrder.page.useCouponWith(coupon)
  assert.equal(changedOrder.calls.requests.length, 1)
  assert.deepEqual(changedOrder.calls.selections, [])

  const page = mountPackagesPage({ couponRows: 'deferred' })
  assert.deepEqual(page.calls.requests, [{ shop_id: '2', type: '1', page: 1, pagesize: 10000 }])
  page.main.store.id = 3
  await vue.nextTick()
  assert.equal(page.page.coupons.value.length, 0)
  await page.page.getCoupons()
  assert.equal(page.calls.requests.length, 1)
  page.calls.resolveCoupon([coupon])
  await page.settle()
  assert.equal(page.page.coupons.value.length, 0)
  page.page.useCouponWith(coupon)
  assert.deepEqual(page.calls.selections, [])
  assert.deepEqual(page.calls.routes, [])
})

test('disabled checkout address scenes do not render cached member addresses', () => {
  const address = readFileSync(new URL('../pages-user/address/address.vue', import.meta.url), 'utf8')
  const template = address.match(/<template>([\s\S]*?)<\/template>/)[1]
  assert.match(template, /<view v-if="!checkoutAddressSelectionDisabled" class="address-page__main">[\s\S]*?\{\{ address\.realName \}\}[\s\S]*?\{\{ address\.phone \}\}/)
  const config = JSON.parse(readFileSync(new URL('../pages.json', import.meta.url), 'utf8'))
  const checkout = config.subPackages.find(item => item.root === 'pages-checkout')
  const pay = checkout.pages.find(item => item.path === 'pay/pay')
  const remark = checkout.pages.find(item => item.path === 'remark/remark')
  assert.equal(pay.style.navigationBarTextStyle, 'white')
  assert.equal(pay.style.navigationBarBackgroundColor, '#19090d')
  assert.equal(remark.style.navigationBarTextStyle, 'white')
  assert.equal(config.globalStyle.navigationBarTextStyle, 'white')
})

test('disabled checkout address routes cannot read, mutate or navigate; profile reads remain available', async () => {
  for (const scene of ['menu', 'pay', 'profile']) {
    const calls = []
    const main = vue.reactive({ isLogin: true, addresses: [], SET_ADDRESSES(rows) { this.addresses = rows } })
    const lifecycle = {}
    const context = vm.createContext({ useBrandNavigation: () => {}, ...vue,
      useMainStore: () => main,
      storeToRefs: store => ({ addresses: vue.toRef(store, 'addresses'), isLogin: vue.toRef(store, 'isLogin') }),
      onLoad: fn => { lifecycle.load = fn }, onShow: fn => { lifecycle.show = fn },
      addressAll: async () => { calls.push('read'); return [] },
      addressDelete: async () => { calls.push('delete'); return true },
      uni: { showToast() {}, navigateTo() { calls.push('navigate') }, showModal() { calls.push('confirm-delete') } },
      console: { log() {} },
    })
    const source = readFileSync(new URL('../pages-user/address/address.vue', import.meta.url), 'utf8')
      .match(/<script setup>([\s\S]*?)<\/script>/)[1]
    vm.runInContext(stripImports(source) + '\nglobalThis.page={init,add,edit,handleSwipeClick}', context)
    lifecycle.load({scene})
    await context.page.init()
    context.page.add()
    context.page.edit(1)
    await context.page.handleSwipeClick(1)
    assert.deepEqual(calls, scene === 'profile' ? ['read','navigate','navigate','confirm-delete'] : [])
  }
})

test('coupon selection read failure clears data and gives a retry message without writes', async () => {
  const h = mountPackagesPage({ couponRows: 'reject' })
  await h.settle()
  assert.equal(h.page.coupons.value.length, 0)
  assert.equal(h.calls.selections.length, 0)
  assert.equal(h.calls.stoppedRefresh, 1)
  assert.ok(h.calls.notices.some(message => message.includes('读取失败')))
})

// 半价券批次三：折扣券标签与范围描述
test('couponDiscountLabel renders zhe and cap only for discount coupons', () => {
  assert.equal(couponDiscountLabel({ discountType: 1, discountPercent: 50, maxDiscountFen: 0 }), '5折')
  assert.equal(couponDiscountLabel({ discountType: 1, discountPercent: 65, maxDiscountFen: 2000 }), '6.5折·封顶¥20')
  assert.equal(couponDiscountLabel({ discountType: 0, discountPercent: 50, maxDiscountFen: 0 }), '')
  assert.equal(couponDiscountLabel({ discountType: 1, discountPercent: 0 }), '折扣')
})
test('couponScopeTargetLabel describes scope or falls back to whole order', () => {
  assert.equal(couponScopeTargetLabel({ scopeType: 0 }), '整单通用')
  assert.equal(couponScopeTargetLabel({}), '整单通用')
  assert.equal(couponScopeTargetLabel({ scopeType: 1, scopeProductIds: [9210, 9211] }), '指定商品2款')
  assert.equal(couponScopeTargetLabel({ scopeType: 1 }), '指定商品')
})
