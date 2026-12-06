const { test } = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const vm = require('node:vm')
const ts = require('typescript')
const vue = require('vue')

const root = path.join(__dirname, '../src')

function readView(file) {
  return fs.readFileSync(path.join(root, file), 'utf8')
}

function loadComponent(file, exposed, globals = {}) {
  const source = readView(file).match(/<script setup[^>]*>([\s\S]*?)<\/script>/)?.[1]
  assert.ok(source, `missing script setup in ${file}`)
  const code = ts.transpileModule(
    source.replace(/^import .*$/gm, '') + `\nthis.subject = { ${exposed.join(', ')} }`,
    { compilerOptions: { target: ts.ScriptTarget.ES2020, module: ts.ModuleKind.CommonJS } }
  ).outputText
  const events = []
  const messages = []
  const context = vm.createContext({
    ...vue,
    console: { log: () => {}, error: () => {}, warn: () => {} },
    defineExpose: () => {},
    defineEmits: () => (...args) => events.push(args),
    onMounted: () => {},
    useI18n: () => ({ t: (key) => key }),
    useMessage: () => ({
      success: (value) => messages.push(['success', value]),
      error: (value) => messages.push(['error', value]),
      warning: (value) => messages.push(['warning', value])
    }),
    ...globals
  })
  vm.runInContext(code, context)
  return { subject: context.subject, events, messages }
}

function validForm(subject) {
  subject.formRef.value = { validate: async () => true, resetFields: () => {} }
}

const shopRecord = (overrides = {}) => ({
  id: 42,
  name: '上水RIVER',
  mobile: '13800000000',
  image: 'store.png',
  images: ['store-1.png'],
  address: '门店地址',
  addressMap: '定位地址',
  lng: '120.1',
  lat: '30.2',
  distance: 6.5,
  minPrice: 35,
  deliveryPrice: 5,
  notice: '营业公告',
  status: 1,
  adminId: ['8'],
  uniprintId: 'printer-legacy',
  startTime: new Date('2026-10-20T09:00:00Z'),
  endTime: new Date('2026-10-20T22:00:00Z'),
  ...overrides
})

test('single-store page hides creation and its handler refuses direct create calls', async () => {
  const opened = []
  const source = readView('views/mall/store/shop/index.vue')
  const template = source.split('<script setup')[0]
  assert.doesNotMatch(template, /openForm\(['"]create['"]\)|>\s*新增\s*</)
  assert.doesNotMatch(template, /外卖配送距离|起送价钱|配送价格/)

  const h = loadComponent('views/mall/store/shop/index.vue', ['openForm', 'formRef'], {
    tavernFeatures: { multiStoreCreation: false },
    ShopApi: { getShopPage: async () => ({ list: [], total: 0 }) }
  })
  h.subject.formRef.value = { open: (...args) => opened.push(args) }
  h.subject.openForm('create')

  assert.deepEqual(opened, [])
  assert.ok(h.messages.some(([type, value]) => type === 'warning' && /单店/.test(value)))
})

test('hidden legacy shop settings remain unchanged on edit and are submitted with the edit', async () => {
  const calls = []
  const record = shopRecord()
  const h = loadComponent('views/mall/store/shop/ShopForm.vue', [
    'open', 'submitForm', 'formData', 'formRef', 'dialogVisible', 'formLoading',
    'existingDataLoaded', 'hasLegacyDeliveryValues'
  ], {
    ShopApi: {
      getShop: async () => record,
      createShop: async () => { throw Error('unexpected create') },
      updateShop: async (data) => { calls.push(data) }
    },
    UserApi: { getSimpleUserList: async () => [] },
    useCache: () => ({ wsCache: { get: () => ({ user: { shopId: 0 } }) } }),
    CACHE_KEY: { USER: 'user' }
  })
  validForm(h.subject)
  await h.subject.open('update', 42)

  assert.equal(h.subject.existingDataLoaded.value, true)
  assert.equal(h.subject.formData.value.distance, 6.5)
  assert.equal(h.subject.formData.value.minPrice, 35)
  assert.equal(h.subject.formData.value.deliveryPrice, 5)
  await h.subject.submitForm()

  assert.equal(calls.length, 1)
  assert.equal(calls[0].distance, 6.5)
  assert.equal(calls[0].minPrice, 35)
  assert.equal(calls[0].deliveryPrice, 5)
  assert.equal(calls[0].id, 42)
  assert.equal(h.subject.dialogVisible.value, false)
})

test('shop edit blocks saving when hidden legacy values are absent instead of synthesizing zeroes', async () => {
  let updateCalls = 0
  let validationCalls = 0
  const h = loadComponent('views/mall/store/shop/ShopForm.vue', [
    'open', 'submitForm', 'formData', 'formRef', 'formLoading', 'existingDataLoaded'
  ], {
    ShopApi: {
      getShop: async () => shopRecord({ distance: null, minPrice: undefined }),
      createShop: async () => { throw Error('unexpected create') },
      updateShop: async () => { updateCalls += 1 }
    },
    UserApi: { getSimpleUserList: async () => [] },
    useCache: () => ({ wsCache: { get: () => ({ user: { shopId: 0 } }) } }),
    CACHE_KEY: { USER: 'user' }
  })
  h.subject.formRef.value = { validate: async () => { validationCalls += 1; return true }, resetFields: () => {} }
  await h.subject.open('update', 42)

  assert.equal(h.subject.existingDataLoaded.value, true)
  assert.equal(h.subject.formData.value.distance, null)
  assert.equal(h.subject.formData.value.minPrice, undefined)
  assert.equal(h.subject.formData.value.deliveryPrice, 5)
  await h.subject.submitForm()

  assert.equal(updateCalls, 0)
  assert.equal(validationCalls, 0)
  assert.ok(h.messages.some(([type, value]) => type === 'warning' && /未提交/.test(value)))
})

test('shop form keeps legacy fields out of the editable UI and initializes them as missing, not zero', () => {
  const source = readView('views/mall/store/shop/ShopForm.vue')
  const [template, script = ''] = source.split('<script setup lang="ts">')
  assert.doesNotMatch(template, /label="(?:外卖配送距离\/千米|起送价钱|配送价格)"/)
  assert.doesNotMatch(template, /v-model="formData\.(?:distance|minPrice|deliveryPrice)"/)
  assert.match(script, /distance: undefined/)
  assert.match(script, /minPrice: undefined/)
  assert.match(script, /deliveryPrice: undefined/)
  assert.match(template, /原有隐藏配置未完整加载/)
})

test('legacy order details are labeled conservatively and restaurant-only fields are absent', async () => {
  const h = loadComponent('views/mall/order/storeOrder/OrderDetail.vue', [
    'open', 'orderTypeLabel', 'DetailData', 'drawer'
  ], {
    StoreOrderApi: { getStoreOrder: async () => ({ id: 1, orderId: 'O-1', orderType: 'takein' }) },
    formatDate: (value) => String(value)
  })
  assert.equal(h.subject.orderTypeLabel('takein'), '店内订单')
  assert.equal(h.subject.orderTypeLabel('desk'), '历史类型待核对')
  assert.equal(h.subject.orderTypeLabel('takeout'), '历史类型待核对')
  assert.equal(h.subject.orderTypeLabel(undefined), '订单类型待确认')

  const template = readView('views/mall/order/storeOrder/OrderDetail.vue').split('<script setup')[0]
  assert.doesNotMatch(template, /收货信息|收货地址|取餐号|桌位号|就餐人数|外卖|自取|首次点菜|加菜|邮费/)
})

test('order details keep water-card tenths separate from cash amount and show unknown usage honestly', () => {
  const h = loadComponent('views/mall/order/storeOrder/OrderDetail.vue', [
    'waterCardQuantity', 'DetailData'
  ], {
    StoreOrderApi: { getStoreOrder: async () => ({}) },
    formatDate: (value) => String(value)
  })
  h.subject.DetailData.value = { payAsset: 'DRINK_CARD', payPrice: 0, drinkCardTenthsPayable: 15 }
  assert.equal(h.subject.waterCardQuantity.value, '1.5 张')
  h.subject.DetailData.value.drinkCardTenthsPayable = null
  assert.equal(h.subject.waterCardQuantity.value, '待核对')

  const template = readView('views/mall/order/storeOrder/OrderDetail.vue').split('<script setup')[0]
  assert.match(template, /v-if="DetailData\.payAsset === 'DRINK_CARD'" label="水卡扣款"/)
  assert.match(template, /v-else label="订单金额">\{\{ DetailData\.payPrice \}\}/)
  assert.match(template, /商城余额支付/)
})

test('old order print entry only opens a disabled notice and never calls order APIs', () => {
  const calls = []
  const h = loadComponent('views/mall/order/storeOrder/OrderSend.vue', ['open', 'dialogVisible'], {
    StoreOrderApi: {
      getStoreOrder: async (...args) => calls.push(['read', ...args]),
      updateStoreOrder: async (...args) => calls.push(['write', ...args])
    }
  })
  h.subject.open('orderSend', 42)

  assert.equal(h.subject.dialogVisible.value, true)
  assert.deepEqual(calls, [])
  const source = readView('views/mall/order/storeOrder/OrderSend.vue')
  assert.match(source, /餐饮出单已停用/)
  assert.doesNotMatch(source, /StoreOrderApi\.getStoreOrder|StoreOrderApi\.updateStoreOrder/)
})

test('deprecated workbench is a no-request read-only route fallback', () => {
  const source = readView('views/mall/order/storeOrder/work.vue')
  assert.match(source, /餐饮配餐台已停用/)
  assert.doesNotMatch(source, /StoreOrderApi|getStoreOrderPage|onMounted|@click|<el-button/)
})
