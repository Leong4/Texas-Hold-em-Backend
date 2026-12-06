import test from 'node:test'
import assert from 'node:assert/strict'

import {
  buildCheckoutHandoff,
  checkoutIdentity,
  writeCartForCheckout,
} from '../utils/bar-checkout.js'

function memoryStorage(initial = {}) {
  const store = new Map(Object.entries(initial))
  return {
    getStorageSync(key) {
      if (!store.has(key)) return ''
      return store.get(key)
    },
    setStorageSync(key, value) {
      store.set(key, value)
    },
    removeStorageSync(key) {
      store.delete(key)
    },
  }
}

const identity = { uid: '90001', tenantId: '1', apiScope: 'http://api.test' }
const mappedShop = { mallShopId: 2, barShopId: 1001, name: '海珠盈熙广场店' }

function readJson(storage, key) {
  const raw = storage.getStorageSync(key)
  if (typeof raw === 'string' && raw) return JSON.parse(raw)
  return raw
}

const yuanLine = (over = {}) => ({
  productId: 77,
  quantity: 2,
  goods: { id: 77, storeName: '精酿一杯', image: 'https://img/77.png', productValue: { '标准': { sku: '标准', unique: 'u-77', price: '12.50', drinkCardPriceTenths: 15 } } },
  price: { unit: 'yuan', amountMinor: 1250 },
  ...over,
})

const cardLine = (over = {}) => ({
  productId: 88,
  quantity: 1,
  goods: { id: 88, storeName: '存酒券', productValue: { '标准': { sku: '标准', unique: 'u-88' } } },
  price: { unit: 'card', amountMinor: 10 },
  ...over,
})

test('handoff builds mall cart items with the DO sku spec and yuan labels', () => {
  const result = buildCheckoutHandoff({ lines: [yuanLine()], checkoutShop: mappedShop, identity })
  assert.equal(result.ok, true)
  assert.equal(result.mallShopId, 2)
  assert.equal(result.orderType, 'takein')
  assert.equal(result.estimateYuanFen, 2500)
  assert.deepEqual(result.cartItems, [{
    id: '77', name: '精酿一杯', image: 'https://img/77.png',
    number: 2, price: '12.50', valueStr: '标准',
    barShopId: 1001, barApiScope: identity.apiScope, drinkCardPriceTenths: 15,
  }])
})

test('handoff preserves a configured zero card price and keeps a missing price unknown', () => {
  const zero = yuanLine({ goods: { id: 77, storeName: '免费水', productValue: { 标准: {
    sku: '标准', unique: 'u-77', price: '0.00', drinkCardPriceTenths: 0,
  } } }, price: { unit: 'yuan', amountMinor: 0 } })
  const zeroResult = buildCheckoutHandoff({ lines: [zero], checkoutShop: mappedShop, identity })
  assert.equal(zeroResult.ok, true)
  assert.equal(zeroResult.cartItems[0].drinkCardPriceTenths, 0)

  const missing = yuanLine({ goods: { id: 77, storeName: '未配置水卡价', productValue: { 标准: {
    sku: '标准', unique: 'u-77', price: '12.50',
  } } } })
  const missingResult = buildCheckoutHandoff({ lines: [missing], checkoutShop: mappedShop, identity })
  assert.equal(missingResult.ok, true)
  assert.equal(missingResult.cartItems[0].drinkCardPriceTenths, null)
})

test('handoff blocks unlogged, unmapped shop, empty cart and bad quantity', () => {
  const cases = [
    { lines: [yuanLine()], checkoutShop: mappedShop, identity: { ...identity, uid: '' }, reason: /登录/ },
    { lines: [yuanLine()], checkoutShop: { mallShopId: null }, identity, reason: /结算映射/ },
    { lines: [], checkoutShop: mappedShop, identity, reason: /清单为空/ },
    { lines: [yuanLine({ quantity: 0 })], checkoutShop: mappedShop, identity, reason: /数量/ },
  ]
  for (const args of cases) {
    const result = buildCheckoutHandoff(args)
    assert.equal(result.ok, false)
    assert.match(result.reason, args.reason)
  }
})

test('handoff blocks multi-spec lines and card-unit prices instead of guessing', () => {
  const multiSpec = yuanLine({
    goods: { id: 77, storeName: '精酿', productValue: { '大': { sku: '大', unique: 'a', price: '18' }, '小': { sku: '小', unique: 'b', price: '12' } } },
  })
  const noSkuString = yuanLine({
    goods: { id: 77, storeName: '精酿', productValue: { '标准': { unique: 'u-77' } } },
  })
  const unknownPrice = yuanLine({ price: null })
  for (const line of [multiSpec, noSkuString, unknownPrice]) {
    const result = buildCheckoutHandoff({ lines: [line], checkoutShop: mappedShop, identity })
    assert.equal(result.ok, false)
    assert.match(result.reason, /不可下单/)
  }
  const card = buildCheckoutHandoff({ lines: [yuanLine(), cardLine()], checkoutShop: mappedShop, identity })
  assert.equal(card.ok, false)
  assert.match(card.reason, /水卡支付尚未开通/)
})

test('writeCartForCheckout claims an empty owner slot and verifies the write', () => {
  const storage = memoryStorage()
  assert.equal(writeCartForCheckout({ storage, identity, items: [{ id: '77' }] }), true)
  const ownerKey = `checkout_cart_owner_v1:${encodeURIComponent(identity.apiScope)}`
  const owner = readJson(storage, ownerKey)
  assert.equal(owner.uid, identity.uid)
  assert.deepEqual(readJson(storage, 'cart'), [{ id: '77' }])
})

test('writeCartForCheckout refuses another account cart even when that cart is empty', () => {
  const ownerKey = `checkout_cart_owner_v1:${encodeURIComponent(identity.apiScope)}`
  const otherOwner = { uid: '99999', tenantId: '1', apiScope: identity.apiScope }

  const withForeignItems = memoryStorage({ [ownerKey]: otherOwner, cart: [{ id: '1', name: '别人' }] })
  assert.throws(() => writeCartForCheckout({ storage: withForeignItems, identity, items: [] }), /其他账号/)
  assert.deepEqual(readJson(withForeignItems, 'cart'), [{ id: '1', name: '别人' }])

  const foreignButEmptyCart = memoryStorage({ [ownerKey]: otherOwner, cart: [] })
  assert.throws(() => writeCartForCheckout({ storage: foreignButEmptyCart, identity, items: [] }), /其他账号/)
})

test('writeCartForCheckout matches tenant and api scope, and fails when the write cannot be read back', () => {
  const ownerKey = `checkout_cart_owner_v1:${encodeURIComponent(identity.apiScope)}`

  const tenantShifted = memoryStorage({ [ownerKey]: { ...identity, tenantId: '2' } })
  assert.throws(() => writeCartForCheckout({ storage: tenantShifted, identity, items: [] }), /其他账号/)

  const scopeShifted = memoryStorage({ [ownerKey]: { ...identity, apiScope: 'http://other' } })
  assert.throws(() => writeCartForCheckout({ storage: scopeShifted, identity, items: [] }), /其他账号/)

  const broken = memoryStorage({ [ownerKey]: identity })
  broken.setStorageSync = () => { throw new Error('disk full') }
  assert.throws(() => writeCartForCheckout({ storage: broken, identity, items: [{ id: '1' }] }), /停止下单/)
})

test('checkoutIdentity reads the uni storage userinfo channel and tolerates damage', () => {
  const good = memoryStorage({ userinfo: { id: 90001, tenantId: 1 } })
  assert.deepEqual(checkoutIdentity({ storage: good, apiScope: 'http://api.test' }),
    { uid: '90001', tenantId: '1', apiScope: 'http://api.test' })

  const stringified = memoryStorage({ userinfo: JSON.stringify({ id: '7', tenant_id: 3 }) })
  assert.deepEqual(checkoutIdentity({ storage: stringified, apiScope: '' }),
    { uid: '7', tenantId: '3', apiScope: '' })

  const damaged = memoryStorage({ userinfo: '{broken' })
  assert.deepEqual(checkoutIdentity({ storage: damaged, apiScope: '' }),
    { uid: '', tenantId: '', apiScope: '' })

  const missing = memoryStorage()
  assert.deepEqual(checkoutIdentity({ storage: missing, apiScope: '' }),
    { uid: '', tenantId: '', apiScope: '' })
})

test('handoff accepts resolved multi-spec lines and still blocks unresolved ones', () => {
  const multiGoods = {
    id: 16, storeName: '土豆炒肉', image: '',
    productAttr: [
      { attrName: '份量', attrValue: [{ attr: '1人' }, { attr: '3人' }] },
      { attrName: '口味', attrValue: [{ attr: '微辣' }, { attr: '特辣' }] },
    ],
    productValue: {
      '1人,微辣': { sku: '1人,微辣', unique: 'u-a', price: '0.03' },
      '3人,特辣': { sku: '3人,特辣', unique: 'u-c', price: '0.01' },
    },
  }
  const resolvedLine = {
    productId: 16, quantity: 2, goods: multiGoods,
    sku: multiGoods.productValue['1人,微辣'],
    price: { unit: 'yuan', amountMinor: 3 },
  }
  const result = buildCheckoutHandoff({ lines: [resolvedLine], checkoutShop: mappedShop, identity })
  assert.equal(result.ok, true)
  assert.deepEqual(result.cartItems, [{
    id: '16', name: '土豆炒肉', image: '',
    number: 2, price: '0.03', valueStr: '1人,微辣',
    barShopId: 1001, barApiScope: identity.apiScope, drinkCardPriceTenths: null,
  }])
  assert.equal(result.estimateYuanFen, 6)

  // a multi-spec line whose spec was never resolved must not fall back to guessing
  const unresolvedLine = { ...resolvedLine, sku: null }
  const blocked = buildCheckoutHandoff({ lines: [unresolvedLine], checkoutShop: mappedShop, identity })
  assert.equal(blocked.ok, false)
  assert.match(blocked.reason, /待选规格/)
})

test('actual BarMenu checkout call uses the scoped owner slot and preserves a foreign cart', async () => {
  const { readFileSync } = await import('node:fs')
  const { createRequire } = await import('node:module')
  const vm = await import('node:vm')
  const require = createRequire(import.meta.url)
  const vue = require('vue')
  const menuCart = await import('../utils/menu-cart.js')
  const barFormat = await import('../utils/bar-format.js')
  const source = readFileSync(new URL('../components/bar/BarMenu.vue', import.meta.url), 'utf8')
    .match(/<script setup>([\s\S]*?)<\/script>/)[1]
    .replace(/^import[\s\S]*?from\s+['"][^'"]+['"]\s*;?/gm, '')
  const ownerKey = `checkout_cart_owner_v1:${encodeURIComponent(identity.apiScope)}`
  const originalCart = [{ id: 'foreign', number: 1 }]
  const storage = memoryStorage({
    userinfo: { id: 90001, tenantId: 1 },
    [ownerKey]: { uid: '99999', tenantId: '1', apiScope: identity.apiScope },
    cart: originalCart,
  })
  const routes = []
  const previousUni = globalThis.uni
  const testUni = { ...storage, navigateTo: value => routes.push(value.url) }
  const store = { SET_ORDER_TYPE() {}, SET_STORE() {}, DEL_COUPON() {} }
  const props = {
    categories: [{ id: 1, goodsList: [{ id: 77, storeName: '精酿', image: '', productValue: {
      标准: { sku: '标准', unique: 'u-77', price: '12.50', drinkCardPriceTenths: 15 },
    } }] }],
    wallet: null, loggedIn: true, shopId: 1001, loading: false,
    checkoutShop: mappedShop, menuNotice: '', previewPrices: null,
  }
  globalThis.uni = testUni
  try {
    const context = vm.createContext({ ...vue, ...menuCart, ...barFormat,
      buildCheckoutHandoff, checkoutIdentity, writeCartForCheckout,
      VUE_APP_API_URL: identity.apiScope,
      defineProps: () => props, defineEmits: () => () => {}, useMainStore: () => store,
      onBeforeUnmount() {}, watch() {}, uni: testUni,
    })
    vm.runInContext(source + '\nglobalThis.menu = { increase, goCheckout, notice, cart }', context)
    context.menu.increase(props.categories[0].goodsList[0])
    context.menu.goCheckout()
    assert.equal(context.menu.notice.value.includes('其他账号'), true)
    assert.deepEqual(readJson(storage, 'cart'), originalCart)
    assert.deepEqual(routes, [])
  } finally {
    if (previousUni === undefined) delete globalThis.uni
    else globalThis.uni = previousUni
  }
})

test('BarExperience passes the selected bar shop id alongside its mall checkout mapping', async () => {
  const { readFileSync } = await import('node:fs')
  const { createRequire } = await import('node:module')
  const vm = await import('node:vm')
  const require = createRequire(import.meta.url)
  const vue = require('vue')
  const barFormat = await import('../utils/bar-format.js')
  const source = readFileSync(new URL('../components/bar/BarExperience.vue', import.meta.url), 'utf8')
    .match(/<script setup>([\s\S]*?)<\/script>/)[1]
    .replace(/^import[\s\S]*?from\s+['"][^'"]+['"]\s*;?/gm, '')
  const context = vm.createContext({ ...vue, ...barFormat, BarMenu: {},
    process: { env: { UNI_PLATFORM: 'mp-weixin' } },
    defineProps: () => ({ page: 'menu', data: {}, selectedShop: { id: 1001, mallShopId: 2, name: '酒馆' } }),
    defineEmits: () => () => {}, watch() {},
  })
  vm.runInContext(source + '\nglobalThis.checkoutShopValue = checkoutShop.value', context)
  assert.deepEqual(JSON.parse(JSON.stringify(context.checkoutShopValue)),
    { mallShopId: 2, barShopId: 1001, name: '酒馆' })
})
