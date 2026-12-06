const { test } = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const vm = require('node:vm')
const ts = require('typescript')

const root = path.join(__dirname, '../src/views/mall')
const orderPath = path.join(root, 'order/storeOrder/index.vue')
const productPath = path.join(root, 'product/storeProduct/index.vue')

function loadPage(filename, globals, exposedNames) {
  const file = fs.readFileSync(filename, 'utf8')
  const match = file.match(/<script setup lang="ts"[^>]*>([\s\S]*?)<\/script>/)
  assert.ok(match, 'page must have a script setup block')
  const source = match[1].replace(/^import .*$/gm, '')
  const exposed = exposedNames.join(', ')
  const code = ts.transpileModule(
    source + '\nthis.__page = { ' + exposed + ' }',
    { compilerOptions: { target: ts.ScriptTarget.ES2020, module: ts.ModuleKind.CommonJS } }
  ).outputText
  const context = vm.createContext({
    exports: {},
    ref: (value) => ({ value }),
    reactive: (value) => value,
    onMounted: () => {},
    useMessage: () => ({
      confirm: async () => {},
      delConfirm: async () => {},
      success: () => {}
    }),
    checkPermi: () => true,
    useI18n: () => ({ t: (value) => value }),
    ...globals
  })
  vm.runInContext(code, context)
  return { file, page: context.__page }
}

const orderApiDefaults = {
  getStoreOrderPage: async () => ({ list: [], total: 0 }),
  deleteStoreOrder: async () => {},
  payStoreOrder: async () => {},
  takeStoreOrder: async () => {}
}
const productApiDefaults = {
  getStoreProductPage: async () => ({ list: [], total: 0 }),
  saleStoreProduct: async () => {},
  deleteStoreProduct: async () => {}
}
const statusCodeOf = (row) => row?.statusCode || 'UNKNOWN'

function loadOrderPage(api = {}, routeQuery = {}, extraGlobals = {}) {
  return loadPage(
    orderPath,
    {
      StoreOrderApi: { ...orderApiDefaults, ...api },
      statusCodeOf,
      useRoute: () => ({ query: routeQuery }),
      watch: () => {},
      ...extraGlobals
    },
    [
      'queryParams', 'list', 'total', 'loading', 'queryError', 'orderStatusOptions',
      'orderStatusFilter', 'payStatusFilter', 'normalizeOrderStatusFilter',
      'queryOrderStatus', 'queryPayStatus', 'handleQuery',
      'resetQuery', 'getList', 'orderStatusLabel', 'orderTypeLabel', 'orderAmountLabel',
      'paymentMethodLabel', 'cardPayLabel', 'openForm', 'formRef',
      'formRef2', 'formRef3', 'formRef4', 'formRef5', 'formRef6',
      'handleDelete', 'handlePay', 'handleTake'
    ]
  )
}

function loadProductPage(api = {}, extraGlobals = {}) {
  return loadPage(
    productPath,
    { StoreProductApi: { ...productApiDefaults, ...api }, ...extraGlobals },
    [
      'queryParams', 'list', 'total', 'loading', 'queryError', 'activeName',
      'tableTabs', 'handleDeptNodeClick', 'handleClick', 'handleQuery',
      'resetQuery', 'getList', 'isListed', 'formatMoney', 'formatCount',
      'onSale', 'handleDelete', 'openForm', 'openGrantForm', 'formRef'
    ]
  )
}

function deferred() {
  let resolve
  let reject
  const promise = new Promise((res, rej) => {
    resolve = res
    reject = rej
  })
  return { promise, resolve, reject }
}

function dropdownItem(file, label) {
  const items = [...file.matchAll(/<el-dropdown-item\b[\s\S]*?<\/el-dropdown-item>/g)]
  return items.find(([markup]) => markup.includes(label))?.[0]
}

function assertPermission(markup, permission) {
  assert.ok(markup, 'expected permission-controlled markup to exist')
  assert.ok(markup.includes(`v-hasPermi="['${permission}']"`), `expected ${permission} gate`)
}

test('order status 1 is presented as awaiting fulfillment and maps to the existing paid-unshipped filter', async () => {
  const calls = []
  const { file, page } = loadOrderPage({
    getStoreOrderPage: async (params) => {
      calls.push({ ...params })
      return { list: [], total: 0 }
    }
  })

  page.queryParams.pageNo = 5
  await page.queryOrderStatus('1')

  assert.equal(calls[0].orderStatus, '1')
  assert.equal(calls[0].pageNo, 1)
  assert.equal(calls[0].shopId, undefined)
  assert.ok(page.orderStatusOptions.some((item) => item.value === '1' && item.label === '待履约'))
  assert.equal(page.orderStatusLabel({ statusCode: 'PAID_UNSHIPPED' }), '待履约')
  assert.equal(page.orderStatusLabel({ statusCode: 'UNKNOWN' }), '未知状态')
  assert.match(file, /PAID_UNSHIPPED: '待履约'/)
  assert.doesNotMatch(file, /制作中|接单/)
})

test('order URL filters accept only the existing status values', () => {
  const allowed = ['', '0', '1', '2', '4', '5', '6']
  for (const status of allowed) {
    const { page } = loadOrderPage({}, { orderStatus: status })
    assert.equal(page.queryParams.orderStatus, status)
    assert.equal(page.orderStatusFilter.value, status)
  }

  for (const status of ['3', '7', 'PAID_UNSHIPPED', ['3', '1'], null, undefined]) {
    const { page } = loadOrderPage({}, { orderStatus: status })
    assert.equal(page.queryParams.orderStatus, '')
    assert.equal(page.orderStatusFilter.value, '')
  }
})

test('order requests do not filter by type and status/payment changes restart at page one', async () => {
  const calls = []
  const { page } = loadOrderPage({
    getStoreOrderPage: async (params) => {
      calls.push({ ...params })
      return { list: [], total: 0 }
    }
  })

  assert.equal(Object.hasOwn(page.queryParams, 'orderType'), false)
  await page.getList()
  page.queryParams.pageNo = 4
  await page.queryOrderStatus('1')
  page.queryParams.pageNo = 3
  await page.queryPayStatus('yue')
  page.queryParams.pageNo = 6
  await page.handleQuery()

  assert.equal(calls.length, 4)
  for (const params of calls) {
    assert.equal(Object.hasOwn(params, 'orderType'), false)
    assert.equal(params.shopId, undefined)
  }
  assert.equal(calls[0].pageNo, 1)
  assert.equal(calls[1].orderStatus, '1')
  assert.equal(calls[1].pageNo, 1)
  assert.equal(calls[2].payStatus, 'yue')
  assert.equal(calls[2].orderStatus, '1')
  assert.equal(calls[2].pageNo, 1)
  assert.equal(calls[3].pageNo, 1)
})

test('only current takein orders are labeled as in-store and restaurant-specific details are absent', () => {
  const { file, page } = loadOrderPage()
  const template = file.slice(0, file.indexOf('<script setup'))

  assert.equal(page.orderTypeLabel('takein'), '店内订单')
  assert.equal(page.orderTypeLabel('takeout'), '历史类型待核对')
  assert.equal(page.orderTypeLabel('desk'), '历史类型待核对')
  assert.equal(page.orderTypeLabel(null), '类型待确认')
  assert.doesNotMatch(template, /订单类型|外卖订单|自取订单|取餐|叫号|桌号|预约/)
  assert.match(template, /label="顾客信息"/)
  const fulfillmentAction = [...template.matchAll(/<el-button\b[\s\S]*?<\/el-button>/g)]
    .find(([markup]) => markup.includes('确认履约'))?.[0]
  assert.match(fulfillmentAction, /statusCodeOf\(row\) === 'PAID_UNSHIPPED' && row\.orderType === 'takein'/)
  assert.match(fulfillmentAction, /@click="handleTake\(row\.id\)"/)
  assertPermission(fulfillmentAction, 'order:store-order:delete')
  assert.doesNotMatch(template, /出单|<OrderSend(?=[\s/>])/)
})

test('late order responses cannot overwrite newer filters, and failed queries clear stale rows', async () => {
  const requests = []
  const { page } = loadOrderPage({
    getStoreOrderPage: (params) => {
      const request = deferred()
      requests.push({ ...params, ...request })
      return request.promise
    }
  })

  const first = page.getList()
  const second = page.queryOrderStatus('1')
  requests[1].resolve({ list: [{ id: 20 }], total: 1 })
  await second
  requests[0].resolve({ list: [{ id: 10 }], total: 1 })
  await first

  assert.deepEqual(JSON.parse(JSON.stringify(page.list.value)), [{ id: 20 }])
  assert.equal(page.queryError.value, false)

  const failed = loadOrderPage({ getStoreOrderPage: async () => { throw new Error('offline') } }).page
  failed.list.value = [{ id: 99 }]
  failed.total.value = 8
  await failed.getList()
  assert.deepEqual(JSON.parse(JSON.stringify(failed.list.value)), [])
  assert.equal(failed.total.value, 0)
  assert.equal(failed.queryError.value, true)
  assert.equal(failed.loading.value, false)
})

test('order money and water-card usage stay separate and unknown values remain unknown', () => {
  const { page } = loadOrderPage()
  assert.equal(page.orderAmountLabel({ paid: 1, payAsset: 'CASH', payPrice: 12.5 }), '已支付 · ￥12.50')
  assert.equal(page.paymentMethodLabel({ paid: 1, payType: 'yue' }), '商城余额支付')
  assert.equal(page.orderAmountLabel({ paid: 1, payAsset: 'DRINK_CARD', drinkCardTenthsPayable: 15 }), '已支付 · 1.5 张水卡')
  assert.equal(page.cardPayLabel(null), '水卡用量待确认')
  const product = loadProductPage().page
  assert.equal(product.formatMoney(null), '售价待确认')
  assert.equal(product.formatCount(null), '待确认')
  assert.equal(page.orderAmountLabel({ paid: 1, payPrice: null }), '已支付 · 金额待确认')
})

test('product status tabs and category changes reset pagination without adding bar shop IDs', async () => {
  const calls = []
  const { page } = loadProductPage({
    getStoreProductPage: async (params) => {
      calls.push({ ...params })
      return { list: [], total: 0 }
    }
  })

  page.queryParams.pageNo = 4
  await page.handleClick({ paneName: '3' })
  page.queryParams.pageNo = 7
  await page.handleDeptNodeClick({ id: 22 })

  assert.equal(calls[0].pageNo, 1)
  assert.equal(calls[0].isShow, '1')
  assert.equal(calls[0].stock, '0')
  assert.equal(calls[0].shopId, undefined)
  assert.equal(calls[1].pageNo, 1)
  assert.equal(calls[1].cateId, '22')
  assert.equal(calls[1].shopId, undefined)
})

test('late product responses cannot overwrite a newer tab, and failed queries clear stale rows', async () => {
  const requests = []
  const { page } = loadProductPage({
    getStoreProductPage: (params) => {
      const request = deferred()
      requests.push({ ...params, ...request })
      return request.promise
    }
  })

  const first = page.getList()
  const second = page.handleClick({ paneName: '2' })
  requests[1].resolve({ list: [{ id: 2 }], total: 1 })
  await second
  requests[0].resolve({ list: [{ id: 1 }], total: 1 })
  await first

  assert.deepEqual(JSON.parse(JSON.stringify(page.list.value)), [{ id: 2 }])
  assert.equal(page.queryError.value, false)

  const failed = loadProductPage({ getStoreProductPage: async () => { throw new Error('offline') } }).page
  failed.list.value = [{ id: 99 }]
  failed.total.value = 8
  await failed.getList()
  assert.deepEqual(JSON.parse(JSON.stringify(failed.list.value)), [])
  assert.equal(failed.total.value, 0)
  assert.equal(failed.queryError.value, true)
  assert.equal(failed.loading.value, false)
})

test('order dropdown items have the exact backend permission gates', () => {
  const { file } = loadOrderPage()
  assertPermission(dropdownItem(file, '确认付款'), 'order:store-order:delete')
  assertPermission(dropdownItem(file, '订单详情'), 'order:store-order:query')
  assertPermission(dropdownItem(file, '订单记录'), 'order:store-order:query')
  assertPermission(dropdownItem(file, '删除订单'), 'order:store-order:delete')
  assertPermission(dropdownItem(file, '订单备注'), 'order:store-order:update')
  assertPermission(dropdownItem(file, '后台收货'), 'order:store-order:delete')
})

test('unauthorized order handlers neither prompt nor open dialogs; authorized handlers preserve API flow', async () => {
  const deniedPrompts = []
  const deniedApi = []
  const deniedDialogs = []
  const deniedChecks = []
  const deniedMessage = {
    confirm: async (...args) => deniedPrompts.push(['confirm', ...args]),
    delConfirm: async (...args) => deniedPrompts.push(['delete', ...args]),
    success: () => {}
  }
  const denied = loadOrderPage({
    payStoreOrder: async (...args) => deniedApi.push(['pay', ...args]),
    takeStoreOrder: async (...args) => deniedApi.push(['take', ...args]),
    deleteStoreOrder: async (...args) => deniedApi.push(['delete', ...args])
  }, {}, {
    checkPermi: ([permission]) => {
      deniedChecks.push(permission)
      return false
    },
    useMessage: () => deniedMessage
  }).page
  for (const ref of [denied.formRef, denied.formRef2, denied.formRef3, denied.formRef4, denied.formRef5, denied.formRef6]) {
    ref.value = { open: (...args) => deniedDialogs.push(args) }
  }

  await denied.handlePay(10)
  await denied.handleTake(11)
  await denied.handleDelete(12)
  denied.openForm('orderDetail', 13)
  denied.openForm('orderRecord', 14)
  denied.openForm('remark', 15)

  assert.deepEqual(deniedPrompts, [])
  assert.deepEqual(deniedApi, [])
  assert.deepEqual(deniedDialogs, [])
  assert.deepEqual(deniedChecks, [
    'order:store-order:delete',
    'order:store-order:delete',
    'order:store-order:delete',
    'order:store-order:query',
    'order:store-order:query',
    'order:store-order:update'
  ])

  const allowedPermissions = new Set([
    'order:store-order:delete',
    'order:store-order:query',
    'order:store-order:update'
  ])
  const prompts = []
  const apiCalls = []
  const dialogs = []
  const allowedChecks = []
  const message = {
    confirm: async (...args) => prompts.push(['confirm', ...args]),
    delConfirm: async (...args) => prompts.push(['delete', ...args]),
    success: () => {}
  }
  const allowed = loadOrderPage({
    payStoreOrder: async (...args) => apiCalls.push(['pay', ...args]),
    takeStoreOrder: async (...args) => apiCalls.push(['take', ...args]),
    deleteStoreOrder: async (...args) => apiCalls.push(['delete', ...args])
  }, {}, {
    checkPermi: ([permission]) => {
      allowedChecks.push(permission)
      return allowedPermissions.has(permission)
    },
    useMessage: () => message
  }).page
  for (const ref of [allowed.formRef, allowed.formRef2, allowed.formRef3, allowed.formRef4, allowed.formRef5, allowed.formRef6]) {
    ref.value = { open: (...args) => dialogs.push(args) }
  }

  allowed.openForm('orderDetail', 20)
  allowed.openForm('orderRecord', 21)
  allowed.openForm('remark', 22)
  await allowed.handlePay(23)
  await allowed.handleTake(24)
  await allowed.handleDelete(25)

  assert.deepEqual(dialogs, [
    ['orderDetail', 20],
    ['orderRecord', 21],
    ['remark', 22]
  ])
  assert.deepEqual(prompts, [
    ['confirm', '修改为支付状态'],
    ['confirm', '确认订单已履约？'],
    ['delete']
  ])
  assert.deepEqual(apiCalls, [['pay', 23], ['take', 24], ['delete', 25]])
  assert.deepEqual(allowedChecks, [
    'order:store-order:query',
    'order:store-order:query',
    'order:store-order:update',
    'order:store-order:delete',
    'order:store-order:delete',
    'order:store-order:delete'
  ])
})

test('product sale state has an update gate and existing grant permissions remain intact', () => {
  const { file } = loadProductPage()
  const saleTag = file.match(/<el-tag\b[^>]*class="sale-state"[^>]*>/)?.[0]
  assertPermission(saleTag, 'shop:store-product:update')
  assert.match(file, /shop:store-product:create/)
  assert.match(file, /shop:store-product:update/)
  assert.match(file, /shop:store-product:delete/)
  assert.match(file, /bar:asset:read/)
  assert.match(file, /<ProductGrantForm ref="grantFormRef"/)
})

test('unauthorized product handlers neither prompt nor open forms; authorized operations keep their original arguments', async () => {
  const deniedPrompts = []
  const deniedApi = []
  const deniedDialogs = []
  const deniedChecks = []
  const denied = loadProductPage({
    saleStoreProduct: async (...args) => deniedApi.push(['sale', ...args]),
    deleteStoreProduct: async (...args) => deniedApi.push(['delete', ...args])
  }, {
    checkPermi: ([permission]) => {
      deniedChecks.push(permission)
      return false
    },
    useMessage: () => ({
      confirm: async (...args) => deniedPrompts.push(['confirm', ...args]),
      delConfirm: async (...args) => deniedPrompts.push(['delete', ...args]),
      success: () => {}
    })
  }).page
  denied.formRef.value = { open: (...args) => deniedDialogs.push(args) }

  await denied.onSale(30, '0')
  await denied.handleDelete(31)
  denied.openForm('create')
  denied.openForm('update', 32)

  assert.deepEqual(deniedPrompts, [])
  assert.deepEqual(deniedApi, [])
  assert.deepEqual(deniedDialogs, [])
  assert.deepEqual(deniedChecks, [
    'shop:store-product:update',
    'shop:store-product:delete',
    'shop:store-product:create',
    'shop:store-product:update'
  ])

  const allowedPermissions = new Set([
    'shop:store-product:update',
    'shop:store-product:delete',
    'shop:store-product:create'
  ])
  const prompts = []
  const apiCalls = []
  const dialogs = []
  const allowedChecks = []
  const allowed = loadProductPage({
    saleStoreProduct: async (...args) => apiCalls.push(['sale', ...args]),
    deleteStoreProduct: async (...args) => apiCalls.push(['delete', ...args])
  }, {
    checkPermi: ([permission]) => {
      allowedChecks.push(permission)
      return allowedPermissions.has(permission)
    },
    useMessage: () => ({
      confirm: async (...args) => prompts.push(['confirm', ...args]),
      delConfirm: async (...args) => prompts.push(['delete', ...args]),
      success: () => {}
    })
  }).page
  allowed.formRef.value = { open: (...args) => dialogs.push(args) }

  allowed.openForm('create')
  allowed.openForm('update', 40)
  await allowed.onSale(41, '1')
  await allowed.handleDelete(42)

  assert.deepEqual(dialogs, [['create', undefined], ['update', 40]])
  assert.deepEqual(prompts, [['confirm', '确定要上下架？'], ['delete']])
  assert.deepEqual(apiCalls, [['sale', 41, '1'], ['delete', 42]])
  assert.deepEqual(allowedChecks, [
    'shop:store-product:create',
    'shop:store-product:update',
    'shop:store-product:update',
    'shop:store-product:delete'
  ])
})

test('order operations retain their dialogs and money boundaries', () => {
  const { file } = loadOrderPage()
  for (const component of ['StoreOrderForm', 'OrderSendInfo', 'StoreOrderRemark', 'OrderDetail', 'OrderRecord', 'StoreOrderRefund']) {
    assert.match(file, new RegExp('<' + component + '\\b'))
  }
  assert.match(file, /商城余额支付/)
  assert.doesNotMatch(file, /酒馆余额/)
})
