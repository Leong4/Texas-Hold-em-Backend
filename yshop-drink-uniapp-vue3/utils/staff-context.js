import { checkoutIdentity } from './bar-checkout.js'

export const STAFF_CAPABILITIES = Object.freeze({
  orders: 'ORDERS_READ',
  inventory: 'INVENTORY_READ',
})

const STAFF_STATUS_LABELS = Object.freeze({
  UNPAID: '未支付',
  PAID_UNSHIPPED: '未发货',
  SHIPPED: '待收货',
  TO_REVIEW: '待评价',
  COMPLETED: '已完成',
  REFUNDING: '退款中',
  REFUNDED: '已退款',
  DELETED: '已删除',
  UNKNOWN: '未知状态',
})

const isRecord = value => value !== null && typeof value === 'object' && !Array.isArray(value)
const hasOwn = (value, key) => Object.prototype.hasOwnProperty.call(value, key)

function hasExactKeys(value, expected) {
  return isRecord(value) && Object.keys(value).length === expected.length && expected.every(key => hasOwn(value, key))
}

function invalid(message = '员工接口返回格式错误') {
  const error = new Error(message)
  error.kind = 'protocol'
  return error
}

function safeCount(value, { nullable = false } = {}) {
  return nullable && value === null || Number.isSafeInteger(value) && value >= 0
}

function identifier(value) {
  return Number.isSafeInteger(value) && value > 0 || typeof value === 'string' && value.trim() !== ''
}

export function parseStaffContext(value) {
  if (!hasExactKeys(value, ['staff', 'shops', 'capabilities']) || typeof value.staff !== 'boolean' ||
      !Array.isArray(value.shops) || !Array.isArray(value.capabilities)) {
    throw invalid('员工权限信息格式错误')
  }

  const shops = value.shops.map(shop => {
    if (!hasExactKeys(shop, ['id', 'name']) || !Number.isSafeInteger(shop.id) || shop.id <= 0 ||
        typeof shop.name !== 'string' || !shop.name.trim()) {
      throw invalid('员工门店信息格式错误')
    }
    return { id: shop.id, name: shop.name.trim() }
  })
  if (new Set(shops.map(shop => shop.id)).size !== shops.length) {
    throw invalid('员工门店信息格式错误')
  }

  const capabilities = value.capabilities.slice()
  if (capabilities.some(capability => !Object.values(STAFF_CAPABILITIES).includes(capability)) ||
      new Set(capabilities).size !== capabilities.length) {
    throw invalid('员工权限信息格式错误')
  }
  if (!value.staff && (shops.length || capabilities.length)) {
    throw invalid('非员工账号不能携带门店或员工权限')
  }

  return { staff: value.staff, shops, capabilities }
}

export function hasStaffWorkbenchAccess(context) {
  return Boolean(context?.staff && Array.isArray(context.shops) && context.shops.length &&
    Array.isArray(context.capabilities) && context.capabilities.length)
}

export function staffOrderStatusLabel(statusCode) {
  return STAFF_STATUS_LABELS[statusCode] || '未知状态'
}

function parsePage(value, parseRow) {
  if (!hasExactKeys(value, ['list', 'total']) || !Array.isArray(value.list) ||
      !Number.isSafeInteger(value.total) || value.total < 0 || value.list.length > 10) {
    throw invalid('员工列表格式错误')
  }
  return { list: value.list.map(parseRow), total: value.total }
}

function parseOrder(value) {
  const fields = ['orderId', 'createTime', 'statusCode', 'totalNum', 'payAsset', 'payPriceFen', 'drinkCardTenthsPayable']
  if (!isRecord(value) || fields.some(field => !hasOwn(value, field)) || !identifier(value.orderId) ||
      !(value.createTime === null || typeof value.createTime === 'string' || typeof value.createTime === 'number') ||
      typeof value.statusCode !== 'string' || !value.statusCode.trim() ||
      !(value.totalNum === null || safeCount(value.totalNum)) ||
      !(value.payAsset === null || typeof value.payAsset === 'string') ||
      !(value.payPriceFen === null || safeCount(value.payPriceFen)) ||
      !(value.drinkCardTenthsPayable === null || safeCount(value.drinkCardTenthsPayable))) {
    throw invalid('订单数据格式错误')
  }
  return { ...value, orderId: String(value.orderId), statusCode: value.statusCode.trim() }
}

function parseInventoryItem(value) {
  const fields = ['productId', 'skuId', 'productName', 'sku', 'stock', 'onSale', 'drinkCardPriceTenths']
  const validOnSale = value?.onSale === null || typeof value?.onSale === 'boolean' || value?.onSale === 0 || value?.onSale === 1
  if (!isRecord(value) || fields.some(field => !hasOwn(value, field)) ||
      !identifier(value.productId) || !identifier(value.skuId) ||
      typeof value.productName !== 'string' || !value.productName.trim() ||
      typeof value.sku !== 'string' || !value.sku.trim() ||
      !(value.stock === null || safeCount(value.stock)) || !validOnSale ||
      !(value.drinkCardPriceTenths === null || safeCount(value.drinkCardPriceTenths))) {
    throw invalid('SKU库存数据格式错误')
  }
  return { ...value, productId: String(value.productId), skuId: String(value.skuId), productName: value.productName.trim(), sku: value.sku.trim() }
}

export function parseStaffOrders(value) {
  return parsePage(value, parseOrder)
}

export function parseStaffInventory(value) {
  return parsePage(value, parseInventoryItem)
}

function revoked(error) {
  return ['auth', 'forbidden'].includes(error?.kind) || Number(error?.code) === 401 || Number(error?.code) === 403 ||
    Number(error?.statusCode) === 401 || Number(error?.statusCode) === 403
}

function errorText(error) {
  return typeof error?.message === 'string' && error.message ? error.message : '请求失败，请重试'
}

function uniApi() {
  if (typeof uni !== 'undefined') return uni
  return typeof globalThis !== 'undefined' ? globalThis.uni : null
}

export function staffSessionKey({ storage = uniApi(), apiScope = '' } = {}) {
  if (!storage || typeof storage.getStorageSync !== 'function') return ''
  const identity = checkoutIdentity({ storage, apiScope })
  let token = ''
  try {
    const raw = storage.getStorageSync('accessToken')
    token = typeof raw === 'string' ? raw.trim() : ''
  } catch (_error) {
    return ''
  }
  if (!identity.uid || !token) return ''
  // In-memory session key only: never persist or display the member token.
  return JSON.stringify([identity.apiScope, identity.tenantId, identity.uid, token])
}

export function createStaffWorkbench({ getContext, getOrders, getInventory, isSessionCurrent = () => true, wrapState = value => value }) {
  const state = wrapState({
    context: null,
    contextLoading: false,
    shopId: null,
    view: 'orders',
    pageNo: 1,
    pageSize: 10,
    rows: [],
    total: 0,
    loading: false,
    error: '',
  })
  let session = ''
  let contextVersion = 0
  let queryVersion = 0

  function clearData() {
    queryVersion += 1
    state.rows = []
    state.total = 0
    state.loading = false
  }

  function clear(error = '') {
    session = ''
    contextVersion += 1
    clearData()
    state.context = null
    state.contextLoading = false
    state.shopId = null
    state.view = 'orders'
    state.pageNo = 1
    state.error = error
  }

  function canView(view) {
    const capability = STAFF_CAPABILITIES[view]
    return Boolean(capability && hasStaffWorkbenchAccess(state.context) && state.context.capabilities.includes(capability))
  }

  function revoke(error) {
    contextVersion += 1
    clearData()
    state.context = null
    state.contextLoading = false
    state.shopId = null
    state.error = errorText(error) || '登录或员工权限已失效'
  }

  async function refreshContext(nextSession) {
    session = typeof nextSession === 'string' ? nextSession : ''
    const currentSession = session
    const version = ++contextVersion
    clearData()
    state.context = null
    state.contextLoading = false
    state.shopId = null
    state.view = 'orders'
    state.pageNo = 1
    state.error = ''
    if (!currentSession) {
      state.error = '请先登录后查看员工工作台'
      return false
    }

    state.contextLoading = true
    try {
      const context = parseStaffContext(await getContext())
      if (version !== contextVersion || currentSession !== session) return false
      if (!isSessionCurrent(currentSession)) {
        clear('登录状态已变化，请重新进入员工工作台')
        return false
      }
      state.context = context
      if (!hasStaffWorkbenchAccess(context)) {
        state.error = context.staff ? '员工账号尚未配置可查询门店或权限' : '当前账号没有员工权限'
        return false
      }
      state.shopId = context.shops[0].id
      state.view = context.capabilities.includes(STAFF_CAPABILITIES.orders) ? 'orders' : 'inventory'
      return true
    } catch (error) {
      if (version !== contextVersion || currentSession !== session) return false
      if (!isSessionCurrent(currentSession)) {
        clear('登录状态已变化，请重新进入员工工作台')
      } else if (revoked(error)) {
        revoke(error)
      } else {
        state.error = errorText(error)
      }
      return false
    } finally {
      if (version === contextVersion && currentSession === session) state.contextLoading = false
    }
  }

  async function loadData() {
    if (!session || !state.shopId || !canView(state.view) ||
        !state.context.shops.some(shop => String(shop.id) === String(state.shopId))) {
      return false
    }

    const request = {
      session,
      contextVersion,
      version: ++queryVersion,
      shopId: state.shopId,
      view: state.view,
      pageNo: state.pageNo,
    }
    state.rows = []
    state.total = 0
    state.loading = true
    state.error = ''

    try {
      const params = { shopId: request.shopId, pageNo: request.pageNo, pageSize: 10 }
      const raw = request.view === 'orders' ? await getOrders(params) : await getInventory(params)
      if (request.version !== queryVersion || request.contextVersion !== contextVersion || request.session !== session) return false
      if (!isSessionCurrent(request.session)) {
        clear('登录状态已变化，请重新进入员工工作台')
        return false
      }
      const result = request.view === 'orders' ? parseStaffOrders(raw) : parseStaffInventory(raw)
      if (request.version !== queryVersion || request.contextVersion !== contextVersion || request.session !== session ||
          request.shopId !== state.shopId || request.view !== state.view || request.pageNo !== state.pageNo) return false
      state.rows = result.list
      state.total = result.total
      return true
    } catch (error) {
      if (request.version !== queryVersion || request.contextVersion !== contextVersion || request.session !== session) return false
      state.rows = []
      state.total = 0
      if (!isSessionCurrent(request.session)) {
        clear('登录状态已变化，请重新进入员工工作台')
      } else if (revoked(error)) {
        revoke(error)
      } else {
        state.error = errorText(error)
      }
      return false
    } finally {
      if (request.version === queryVersion && request.contextVersion === contextVersion && request.session === session) {
        state.loading = false
      }
    }
  }

  async function selectShop(shopId) {
    const shop = state.context?.shops?.find(item => String(item.id) === String(shopId))
    if (!shop) return false
    state.shopId = shop.id
    state.pageNo = 1
    clearData()
    return loadData()
  }

  async function selectView(view) {
    if (!canView(view)) return false
    state.view = view
    state.pageNo = 1
    clearData()
    return loadData()
  }

  async function setPage(pageNo) {
    const pages = Math.ceil(state.total / 10)
    if (!Number.isSafeInteger(pageNo) || pageNo < 1 || pageNo > pages || pageNo === state.pageNo) return false
    state.pageNo = pageNo
    clearData()
    return loadData()
  }

  function canPrevious() {
    return state.pageNo > 1
  }

  function canNext() {
    return state.pageNo * 10 < state.total
  }

  return { state, clear, canView, refreshContext, loadData, selectShop, selectView, setPage, canPrevious, canNext }
}
