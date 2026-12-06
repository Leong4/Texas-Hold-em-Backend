const { test } = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const vm = require('node:vm')
const ts = require('typescript')
const vue = require('vue')

function loadComponent(file, exposed, globals = {}) {
  const source = fs.readFileSync(path.join(__dirname, '../src', file), 'utf8')
    .match(/<script setup lang="ts">([\s\S]*?)<\/script>/)[1]
    .replace(/^import .*$/gm, '')
  const code = ts.transpileModule(source + `\nthis.subject = { ${exposed.join(', ')} }`, {
    compilerOptions: { target: ts.ScriptTarget.ES2020, module: ts.ModuleKind.CommonJS }
  }).outputText
  const events = [], messages = []
  const context = vm.createContext({
    ...vue,
    console: { log: () => {}, error: () => {}, warn: () => {} },
    defineExpose: () => {},
    defineEmits: () => (...args) => events.push(args),
    useI18n: () => ({ t: (key) => key }),
    useMessage: () => ({
      success: (value) => messages.push(['success', value]),
      error: (value) => messages.push(['error', value]),
      warning: (value) => messages.push(['warning', value])
    }),
    useRoute: () => ({ params: {} }),
    ...globals
  })
  vm.runInContext(code, context)
  return { subject: context.subject, events, messages }
}

function attachValidForm(subject, valid = true) {
  subject.formRef.value = { validate: async () => valid, resetFields: () => {} }
}

const plain = (value) => JSON.parse(JSON.stringify(value))

test('member create API rejection keeps the editor open and never reports success', async () => {
  const calls = []
  const h = loadComponent('views/mall/member/user/UserForm.vue',
    ['open', 'submitForm', 'formData', 'formRef', 'dialogVisible', 'formLoading'], {
      UserApi: {
        getUser: async () => ({}),
        createUser: async (data) => { calls.push(data); throw Error('offline') },
        updateUser: async () => { throw Error('unexpected update') }
      }
    })
  attachValidForm(h.subject)
  await h.subject.open('create')
  Object.assign(h.subject.formData.value, { username: 'u1', nickname: '测试会员', mobile: '13800000000' })

  await assert.rejects(h.subject.submitForm(), /offline/)

  assert.equal(calls.length, 1)
  assert.equal(h.subject.dialogVisible.value, true)
  assert.equal(h.subject.formLoading.value, false)
  assert.equal(h.events.length, 0)
  assert.equal(h.messages.some(([type]) => type === 'success'), false)
})

test('product edit submits the existing id and generated SKU through the complete-save endpoint', async () => {
  const calls = []
  const sku = {
    pic: 'sku.png', price: 12.5, cost: 4, ot_price: 15, stock: 8,
    drinkCardPriceTenths: 0,
    seckill_stock: 0, seckill_price: 0, pink_stock: 0, pink_price: 0,
    bar_code: '6900001', weight: 0, volume: 0, brokerage: 0, brokerage_two: 0, integral: 2
  }
  const h = loadComponent('views/mall/product/storeProduct/StoreProductForm.vue', [
    'open', 'submitForm', 'formValidate', 'oneFormValidate', 'manyFormValidate',
    'attrs', 'formRef', 'dialogVisible', 'formLoading'
  ], {
    StoreProductApi: {
      getStoreProductInfo: async () => ({
        productInfo: {
          id: 51, shopId: 7, image: 'cover.png', slider_image: ['slide.png'],
          store_name: '热饮', cate_id: '12', price: 12.5, spec_type: 0, attr: sku,
          attrs: [], items: [], stock: 8
        },
        ruleList: []
      }),
      isFormatAttr: async () => ({ value: [], header: [] }),
      createStoreProduct: async (data) => { calls.push(['complete-save', data]) },
      updateStoreProduct: async (data) => { calls.push(['partial-update', data]) }
    },
    ProductCategoryApi: { getCategoryList: async () => [] },
    ShopApi: { getShopList: async () => [{ id: 7, name: '总店' }] },
    StoreProductRuleApi: {}
  })
  attachValidForm(h.subject)

  await h.subject.open('update', 51)
  await h.subject.submitForm()

  assert.equal(calls.length, 1)
  assert.equal(calls[0][0], 'complete-save')
  const payload = calls[0][1]
  assert.equal(payload.id, 51)
  assert.equal(payload.shopId, 7)
  assert.equal(payload.store_name, '热饮')
  assert.deepEqual(plain(payload.attrs[0]), sku)
  assert.equal(payload.attrs[0].drinkCardPriceTenths, 0)
  assert.deepEqual(plain(payload.items), [])
  assert.equal(Object.hasOwn(payload, 'header'), false)
  assert.equal(Object.hasOwn(payload, 'selectRule'), false)
  assert.equal(h.subject.dialogVisible.value, false)
  assert.equal(h.events.at(-1)[0], 'success')
})

test('product multi-SKU editor blocks submission until SKU rows have been generated', async () => {
  const calls = []
  const h = loadComponent('views/mall/product/storeProduct/StoreProductForm.vue', [
    'open', 'submitForm', 'formValidate', 'manyFormValidate', 'attrs', 'formRef',
    'dialogVisible', 'formLoading'
  ], {
    StoreProductApi: { createStoreProduct: async (data) => calls.push(data) },
    ProductCategoryApi: { getCategoryList: async () => [] },
    ShopApi: { getShopList: async () => [] },
    StoreProductRuleApi: {}
  })
  attachValidForm(h.subject)
  await h.subject.open('create')
  Object.assign(h.subject.formValidate.value, {
    shopId: 7, image: 'cover.png', slider_image: ['slide.png'], store_name: '饮品',
    cate_id: '12', price: 12.5, spec_type: 1
  })
  h.subject.attrs.value = [{ value: '规格', detail: ['大杯'] }]
  h.subject.manyFormValidate.value = []

  await h.subject.submitForm()

  assert.equal(calls.length, 0)
  assert.equal(h.subject.dialogVisible.value, true)
  assert.equal(h.subject.formLoading.value, false)
  assert.equal(h.messages.some(([type]) => type === 'warning'), true)
})

test('single-SKU water-card price saves null, zero, and integer values and rejects fractions', async () => {
  const calls = []
  const h = loadComponent('views/mall/product/storeProduct/StoreProductForm.vue', [
    'open', 'submitForm', 'formValidate', 'oneFormValidate', 'setDrinkCardPriceTenths',
    'formRef', 'dialogVisible', 'formLoading'
  ], {
    StoreProductApi: { createStoreProduct: async (data) => calls.push(data) },
    ProductCategoryApi: { getCategoryList: async () => [] },
    ShopApi: { getShopList: async () => [] },
    StoreProductRuleApi: {}
  })
  attachValidForm(h.subject)

  const submitPrice = async (value) => {
    await h.subject.open('create')
    Object.assign(h.subject.formValidate.value, {
      shopId: 7, image: 'cover.png', slider_image: ['slide.png'], store_name: '饮品',
      cate_id: '12', price: 12.5, spec_type: 0
    })
    h.subject.setDrinkCardPriceTenths(h.subject.oneFormValidate.value[0], value)
    await h.subject.submitForm()
  }

  await submitPrice('')
  assert.equal(Object.hasOwn(calls[0].attrs[0], 'drinkCardPriceTenths'), true)
  assert.equal(calls[0].attrs[0].drinkCardPriceTenths, null)
  await submitPrice('0')
  assert.equal(calls[1].attrs[0].drinkCardPriceTenths, 0)
  await submitPrice('15')
  assert.equal(calls[2].attrs[0].drinkCardPriceTenths, 15)
  for (const invalid of ['1.5', '-1', '1e2', '2147483648']) await submitPrice(invalid)
  assert.equal(calls.length, 3)
  assert.equal(h.subject.dialogVisible.value, true)
  assert.ok(h.messages.some(([type]) => type === 'warning'))
})

test('multi-SKU generation restores the configured water-card price before saving', async () => {
  const calls = []
  const sku = {
    sku: '大杯', detail: { 规格: '大杯' }, pic: 'sku.png', price: 12.5, cost: 4, ot_price: 15,
    stock: 8, bar_code: '6900001', weight: 0, volume: 0, drinkCardPriceTenths: 15
  }
  const h = loadComponent('views/mall/product/storeProduct/StoreProductForm.vue', [
    'open', 'submitForm', 'formValidate', 'manyFormValidate', 'setDrinkCardPriceTenths',
    'formRef', 'dialogVisible', 'formLoading'
  ], {
    StoreProductApi: {
      getStoreProductInfo: async () => ({ productInfo: {
        id: 51, shopId: 7, image: 'cover.png', slider_image: ['slide.png'], store_name: '饮品',
        cate_id: '12', price: 12.5, spec_type: 1, attrs: [sku],
        items: [{ value: '规格', detail: ['大杯'] }]
      }, ruleList: [] }),
      isFormatAttr: async () => ({
        value: [{ ...sku, drinkCardPriceTenths: 15 }],
        header: [{ title: '水卡兑换价（0.1张整数）', slot: 'drinkCardPriceTenths' }]
      }),
      createStoreProduct: async (data) => calls.push(data)
    },
    ProductCategoryApi: { getCategoryList: async () => [] },
    ShopApi: { getShopList: async () => [{ id: 7, name: '总店' }] },
    StoreProductRuleApi: {}
  })
  attachValidForm(h.subject)
  await h.subject.open('update', 51)
  await new Promise(setImmediate)
  assert.equal(h.subject.manyFormValidate.value[0].drinkCardPriceTenths, 15)

  h.subject.setDrinkCardPriceTenths(h.subject.manyFormValidate.value[0], '0')
  await h.subject.submitForm()

  assert.equal(calls.length, 1)
  assert.equal(calls[0].attrs[0].drinkCardPriceTenths, 0)
})

test('mall order update maps decimal BigDecimal fields and required identifiers only', async () => {
  const calls = []
  const h = loadComponent('views/mall/order/storeOrder/StoreOrderForm.vue', [
    'open', 'submitForm', 'formData', 'formRef', 'dialogVisible', 'formLoading'
  ], {
    StoreOrderApi: {
      getStoreOrder: async () => ({ id: 91, orderId: 'O-91', uid: 8, payPrice: 10, gainIntegral: 1 }),
      updateStoreOrder: async (data) => calls.push(data)
    }
  })
  attachValidForm(h.subject)
  await h.subject.open('update', 91)
  h.subject.formData.value.payPrice = '9.50'
  h.subject.formData.value.gainIntegral = '1.25'

  await h.subject.submitForm()

  assert.equal(calls.length, 1)
  assert.deepEqual(plain(calls[0]), {
    id: 91, orderId: 'O-91', uid: 8, payPrice: 9.5, gainIntegral: 1.25, updateType: 'updateOrder'
  })
  assert.equal(h.subject.dialogVisible.value, false)
})

test('mall order remark missing backend-required identifiers blocks the update', async () => {
  const calls = []
  const h = loadComponent('views/mall/order/storeOrder/StoreOrderRemark.vue', [
    'open', 'submitForm', 'formData', 'formRef', 'dialogVisible', 'formLoading'
  ], {
    StoreOrderApi: {
      getStoreOrder: async () => ({ id: 92, uid: 8, remark: '已有备注' }),
      updateStoreOrder: async (data) => calls.push(data)
    }
  })
  attachValidForm(h.subject)
  await h.subject.open('update', 92)

  await h.subject.submitForm()

  assert.equal(calls.length, 0)
  assert.equal(h.subject.dialogVisible.value, true)
  assert.equal(h.messages.some(([type]) => type === 'error'), true)
})

test('mall order remark sends a minimal remark update with the backend update type', async () => {
  const calls = []
  const h = loadComponent('views/mall/order/storeOrder/StoreOrderRemark.vue', [
    'open', 'submitForm', 'formData', 'formRef', 'dialogVisible'
  ], {
    StoreOrderApi: {
      getStoreOrder: async () => ({ id: 94, orderId: 'O-94', uid: 8, remark: '原备注', createTime: '2026-10-01' }),
      updateStoreOrder: async (data) => calls.push(data)
    }
  })
  attachValidForm(h.subject)
  await h.subject.open('update', 94)
  h.subject.formData.value.remark = '已联系顾客'

  await h.subject.submitForm()

  assert.deepEqual(plain(calls), [{
    id: 94, orderId: 'O-94', uid: 8, remark: '已联系顾客', updateType: 'remark'
  }])
  assert.equal(h.subject.dialogVisible.value, false)
})

test('mall refund submits only Java refund fields and remains open on API failure', async () => {
  const calls = []
  const h = loadComponent('views/mall/order/storeOrder/StoreOrderRefund.vue', [
    'open', 'submitForm', 'formData', 'formRef', 'dialogVisible', 'formLoading'
  ], {
    StoreOrderApi: {
      getStoreOrder: async () => ({ id: 93, orderId: 'O-93', payPrice: 12.5 }),
      rufundStoreOrder: async (data) => { calls.push(data); throw Error('refund unavailable') }
    }
  })
  attachValidForm(h.subject)
  await h.subject.open('update', 93)
  h.subject.formData.value.payPrice = '6.75'

  await assert.rejects(h.subject.submitForm(), /refund unavailable/)

  assert.deepEqual(plain(calls), [{ id: 93, payPrice: 6.75 }])
  assert.equal(h.subject.dialogVisible.value, true)
  assert.equal(h.subject.formLoading.value, false)
  assert.equal(h.events.length, 0)
  assert.equal(h.messages.some(([type]) => type === 'success'), false)
})

test('shop create maps the single image and omits response-only fields', async () => {
  const calls = []
  const h = loadComponent('views/mall/store/shop/ShopForm.vue', [
    'open', 'submitForm', 'formData', 'formRef', 'dialogVisible', 'formLoading'
  ], {
    ShopApi: {
      getShop: async () => ({}),
      createShop: async (data) => calls.push(data),
      updateShop: async () => { throw Error('unexpected update') }
    },
    UserApi: { getSimpleUserList: async () => [] },
    useCache: () => ({ wsCache: { get: () => ({ user: { shopId: 0 } }) } }),
    CACHE_KEY: { USER: 'user' }
  })
  attachValidForm(h.subject)
  await h.subject.open('create')
  Object.assign(h.subject.formData.value, {
    name: '分店', mobile: '13800000000', image: ['cover.png'], images: ['a.png', 'b.png'],
    address: '地址', addressMap: '定位', lng: '120.1', lat: '30.2', distance: 0,
    minPrice: 10, deliveryPrice: 2, notice: '公告', status: 0, adminId: ['9'],
    uniprintId: '', startTime: new Date('2026-10-01T09:00:00Z'), endTime: new Date('2026-10-01T22:00:00Z')
  })

  await h.subject.submitForm()

  assert.equal(calls.length, 1)
  const payload = calls[0]
  assert.equal(payload.image, 'cover.png')
  assert.deepEqual(Array.from(payload.images), ['a.png', 'b.png'])
  assert.equal(payload.status, 0)
  assert.deepEqual(Array.from(payload.adminId), ['9'])
  assert.equal(Object.hasOwn(payload, 'id'), false)
  assert.equal(Object.hasOwn(payload, 'createTime'), false)
  assert.equal(Object.hasOwn(payload, 'balance'), false)
  assert.equal(h.subject.dialogVisible.value, false)
})

test('shop API rejection does not close the editor or report a successful save', async () => {
  const h = loadComponent('views/mall/store/shop/ShopForm.vue', [
    'open', 'submitForm', 'formData', 'formRef', 'dialogVisible', 'formLoading'
  ], {
    ShopApi: {
      getShop: async () => ({}),
      createShop: async () => { throw Error('shop offline') },
      updateShop: async () => true
    },
    UserApi: { getSimpleUserList: async () => [] },
    useCache: () => ({ wsCache: { get: () => ({ user: { shopId: 0 } }) } }),
    CACHE_KEY: { USER: 'user' }
  })
  attachValidForm(h.subject)
  await h.subject.open('create')
  Object.assign(h.subject.formData.value, {
    name: '分店', mobile: '13800000000', image: ['cover.png'], images: ['a.png'],
    address: '地址', addressMap: '定位', lng: '120.1', lat: '30.2', distance: 0,
    minPrice: 10, deliveryPrice: 2, notice: '公告', status: 1, adminId: [],
    startTime: new Date('2026-10-01T09:00:00Z'), endTime: new Date('2026-10-01T22:00:00Z')
  })

  await assert.rejects(h.subject.submitForm(), /shop offline/)

  assert.equal(h.subject.dialogVisible.value, true)
  assert.equal(h.subject.formLoading.value, false)
  assert.equal(h.events.length, 0)
  assert.equal(h.messages.some(([type]) => type === 'success'), false)
})
