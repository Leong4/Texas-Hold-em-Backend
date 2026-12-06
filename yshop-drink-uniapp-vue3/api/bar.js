import { BAR_API_URL } from '../config/index.js'
import cookie from '../utils/cookie.js'

const BAR_API_BASE = `${String(BAR_API_URL || '').replace(/\/+$/, '')}/bar`

function uniApi() {
  if (typeof uni !== 'undefined') {
    return uni
  }
  return typeof globalThis !== 'undefined' ? globalThis.uni : null
}

export class BarApiError extends Error {
  constructor(message, { code = null, statusCode = null, kind = 'api' } = {}) {
    super(message || '请求失败')
    this.name = 'BarApiError'
    this.code = code
    this.statusCode = statusCode
    this.kind = kind
  }
}

function accessToken() {
  try {
    const token = cookie.get('accessToken')
    return token === null || token === undefined ? '' : String(token)
  } catch (_error) {
    return ''
  }
}

function cleanParams(params = {}) {
  const source = params && typeof params === 'object' ? params : {}
  return Object.keys(source).reduce((result, key) => {
    const value = source[key]
    if (value !== null && value !== undefined && value !== '') {
      result[key] = value
    }
    return result
  }, {})
}

function responseBody(response) {
  const body = response && response.data
  if (typeof body !== 'string') {
    return body
  }

  try {
    return JSON.parse(body)
  } catch (_error) {
    return null
  }
}

function numericCode(value) {
  if (value === null || value === undefined) {
    return null
  }
  if (typeof value !== 'number' && typeof value !== 'string') {
    return null
  }
  if (typeof value === 'string' && value.trim() === '') {
    return null
  }

  const code = Number(value)
  return Number.isFinite(code) ? code : null
}

function bodyCode(body, statusCode) {
  if (body && Object.prototype.hasOwnProperty.call(body, 'code')) {
    return numericCode(body.code)
  }

  // Keep body.code as the business source of truth. HTTP 401 is only a
  // fallback when a broken gateway omitted the normal response envelope.
  return statusCode === 401 ? 401 : null
}

function apiError(code, message, statusCode) {
  const status = numericCode(statusCode)
  const httpFailure = status !== null && (status < 200 || status >= 300)
  let errorCode = numericCode(code)
  if (httpFailure && errorCode === 0) {
    errorCode = null
  }
  if (status === 401 && (errorCode === null || errorCode === 0)) {
    errorCode = 401
  }

  const kind = errorCode === 401
    ? 'auth'
    : errorCode === 403
      ? 'forbidden'
      : httpFailure
        ? 'http'
        : errorCode === null
          ? 'protocol'
          : 'api'
  const safeMessage = errorCode === 401
    ? '请先登录后查看会员数据'
    : message || (kind === 'protocol' ? '接口返回格式错误' : '请求失败')
  return new BarApiError(safeMessage, { code: errorCode, statusCode, kind })
}

function clearExpiredSession(statusCode, code, requestToken) {
  if (Number(statusCode) !== 401 && Number(code) !== 401) {
    return
  }
  if (!requestToken || accessToken() !== requestToken) return

  try {
    const api = uniApi()
    if (api && typeof api.removeStorageSync === 'function') {
      api.removeStorageSync('accessToken')
      api.removeStorageSync('userinfo')
    }
  } catch (_error) {
    // A storage failure must not hide the server auth error.
  }
}

function request(path, {
  method = 'GET',
  params = {},
  data,
  requireAuth = false,
  includeToken = true,
  header = {},
  appRoot = false,
} = {}) {
  if (!BAR_API_URL) return Promise.reject(new BarApiError('请先配置店铺服务地址', { kind: 'configuration' }))
  const token = accessToken()
  const requestToken = includeToken ? token : ''
  if (requireAuth && !token) {
    return Promise.reject(apiError(401, null, null))
  }

  const headers = { ...header }
  if (includeToken && token) {
    headers.Authorization = `Bearer ${token}`
  }

  const requestOptions = {
    url: `${appRoot ? String(BAR_API_URL).replace(/\/+$/, '') : BAR_API_BASE}${path}`,
    method,
    header: headers,
  }

  if (method.toUpperCase() === 'GET') {
    requestOptions.data = cleanParams(params)
  } else if (data !== undefined) {
    requestOptions.data = data
  }

  return new Promise((resolve, reject) => {
    const uniRequestApi = uniApi()
    if (!uniRequestApi || typeof uniRequestApi.request !== 'function') {
      reject(new BarApiError('当前环境不支持网络请求', { kind: 'network' }))
      return
    }

    let settled = false
    const finish = (callback, value) => {
      if (settled) {
        return
      }
      settled = true
      callback(value)
    }

    const success = response => {
      if (requestToken && accessToken() !== requestToken) {
        finish(reject, new BarApiError('会话已切换，本次数据已忽略', { kind: 'stale-session' }))
        return
      }
      const body = responseBody(response)
      const statusCode = response && response.statusCode
      const code = bodyCode(body, statusCode)
      const status = numericCode(statusCode)
      const httpSuccess = status === null || (status >= 200 && status < 300)
      if (!httpSuccess || code !== 0 || !body || typeof body !== 'object') {
        clearExpiredSession(statusCode, code, requestToken)
        finish(reject, apiError(code, body && body.msg, statusCode))
        return
      }
      finish(resolve, body.data)
    }

    const fail = error => {
      finish(reject, new BarApiError('网络请求失败，请稍后重试', {
        kind: 'network',
        statusCode: error && error.statusCode,
      }))
    }

    try {
      const requestTask = uniRequestApi.request({ ...requestOptions, success, fail })
      // Some test/runtime adapters expose uni.request as a Promise. Supporting
      // that shape costs little while retaining the native callback contract.
      if (requestTask && typeof requestTask.then === 'function') {
        requestTask.then(success).catch(fail)
      }
    } catch (error) {
      fail(error)
    }
  })
}

function optionsForShop(shopOrOptions, maybeOptions) {
  if (shopOrOptions && typeof shopOrOptions === 'object') {
    return { ...shopOrOptions, ...(maybeOptions || {}) }
  }
  return { ...(maybeOptions || {}), shopId: shopOrOptions }
}

function shopRequest(path, shopOrOptions, maybeOptions, options = {}) {
  const params = optionsForShop(shopOrOptions, maybeOptions)
  if (params.shopId === null || params.shopId === undefined || params.shopId === '') {
    return Promise.reject(new BarApiError('缺少门店信息', { kind: 'validation', code: 400 }))
  }
  return request(path, { ...options, params: cleanParams(params) })
}

export function getShops(params = {}) {
  return request('/shops', { params, includeToken: true })
}

export function getWallet(shopOrOptions, maybeOptions) {
  return shopRequest('/wallet', shopOrOptions, maybeOptions, { requireAuth: true })
}

export function getClockLiveList(shopOrOptions, maybeOptions) {
  return shopRequest('/clock/live/list', shopOrOptions, maybeOptions)
}

export function getClockLive(shopOrOptions, maybeOptions) {
  return shopRequest('/clock/live', shopOrOptions, maybeOptions)
}

export function getRankCenter(shopOrOptions, maybeOptions) {
  return shopRequest('/rank-center', shopOrOptions, maybeOptions)
}

export function getRankings(shopOrOptions, maybeOptions) {
  const params = optionsForShop(shopOrOptions, maybeOptions)
  return shopRequest('/rankings', {
    ...params,
    board: params.board || 'tier',
    period: params.period || 'total',
    pageNo: params.pageNo === undefined ? 1 : params.pageNo,
    pageSize: params.pageSize === undefined ? 10 : params.pageSize,
  }, undefined)
}

export function getBattles(shopOrOptions, maybeOptions) {
  return shopRequest('/battles', shopOrOptions, maybeOptions)
}

export function claimSeatWithTicket(data) {
  return request('/tables/seats/claim-with-ticket', { method: 'POST', data, requireAuth: true })
}

// 座位码批次 2：微信「扫一扫」小程序码（scene=s{shopId}c{tableCode}n{seatNo}）进 scan 页后，
// 以桌编码+座位号换一份现签 R1 token，后续走 claim-with-ticket 既有入座链（只读签发，无幂等键）。
export function getAdmissionToken(data) {
  return request('/tables/admission-token', { method: 'POST', data, requireAuth: true })
}

// ---------------- 工作台（/bar/dealer 路径为 wire 契约保留，MEMBER 会话 + 服务端鉴权链） ----------------

export function claimDealerDuty({ shopId, token }) {
  return request('/dealer/duty/claim', { method: 'POST', data: { shopId, token }, requireAuth: true })
}

export function releaseDealerDuty() {
  return request('/dealer/duty/release', { method: 'POST', requireAuth: true })
}

export function getDealerDuty() {
  return request('/dealer/duty/current', { requireAuth: true })
}

// formatCode 为空串时不传，由后端按默认 ENTERTAINMENT 兜底。
export function startDealerRound({ tableId, formatCode }) {
  const data = { tableId }
  const code = typeof formatCode === 'string' ? formatCode.trim() : ''
  if (code) data.formatCode = code
  return request('/dealer/round/start', { method: 'POST', data, requireAuth: true })
}

export function getDealerRoundCurrent(tableId) {
  return request('/dealer/round/current', { params: { tableId }, requireAuth: true })
}

export function kickDealerSeat({ tournamentId, userId }) {
  return request('/dealer/seat/kick', { method: 'POST', data: { tournamentId, userId }, requireAuth: true })
}

export function settleDealerRound({ tournamentId, ranks }) {
  return request('/dealer/round/settle', { method: 'POST', data: { tournamentId, ranks }, requireAuth: true })
}

// 门店开局赛制列表；后端并行开发中，404/未上线按普通错误返回，调用方自行降级。
// 店内活动公告（2026-11-10）：上架内容排序大者在前；接口未上线/为空时调用方回退静态海报。
export function getNotices(shopOrOptions, maybeOptions) {
  const params = optionsForShop(shopOrOptions, maybeOptions)
  return shopRequest('/notice/list', params, undefined)
}

export function getDealerFormats(shopOrOptions, maybeOptions) {
  return shopRequest('/dealer/formats', shopOrOptions, maybeOptions)
}

export function getAssetRecords(shopOrOptions, maybeOptions) {
  const params = optionsForShop(shopOrOptions, maybeOptions)
  return shopRequest('/asset-records', {
    ...params,
    pageNo: params.pageNo === undefined ? 1 : params.pageNo,
    pageSize: params.pageSize === undefined ? 10 : params.pageSize,
  }, undefined, { requireAuth: true })
}

export function getScoreRecords(shopOrOptions, maybeOptions) {
  const params = optionsForShop(shopOrOptions, maybeOptions)
  return shopRequest('/score-records', {
    ...params,
    pageNo: params.pageNo === undefined ? 1 : params.pageNo,
    pageSize: params.pageSize === undefined ? 10 : params.pageSize,
  }, undefined, { requireAuth: true })
}

export function getJourney(shopOrOptions, maybeOptions) {
  const params = optionsForShop(shopOrOptions, maybeOptions)
  const paged = params.pageNo !== undefined || params.pageSize !== undefined
  const path = paged ? '/journey/page' : '/journey'
  const query = paged
    ? {
        ...params,
        pageNo: params.pageNo === undefined ? 1 : params.pageNo,
        pageSize: params.pageSize === undefined ? 10 : params.pageSize,
      }
    : params
  return shopRequest(path, query, undefined, { requireAuth: true })
}

export { BAR_API_BASE, request as barRequest }

export function getMyCoupons({ page = 1, pagesize = 10, type = 0 } = {}) {
  return request('/coupon/my', { params: { page, pagesize, type }, requireAuth: true, appRoot: true }).then(value => {
    if (!Array.isArray(value)) throw new BarApiError('优惠券接口返回格式错误', {kind:'protocol'})
    return value
  })
}
export function getMenu(shopId) {
  return request('/product/products', { params: { shopId }, appRoot: true }).then(value => {
    if (!Array.isArray(value)) throw new BarApiError('菜单接口返回格式错误', {kind:'protocol'})
    return value
  })
}
