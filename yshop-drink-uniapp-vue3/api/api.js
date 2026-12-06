import { handleLoginFailure } from '@/utils'
import { isWeixin } from '@/utils/util'
import { VUE_APP_API_URL } from '@/config'
import cookie from '@/utils/cookie'
import { logger } from '@/utils/logger'
import { buildRequestUrl, requestWithUni } from './uni-request-transport.js'

const defaultOpt = { login: true }

function mergeHeaders(headers, header) {
  const result = {}
  for (const source of [headers, header]) {
    if (!source || typeof source !== 'object') continue
    for (const [name, value] of Object.entries(source)) {
      const previousName = Object.keys(result).find(key => key.toLowerCase() === name.toLowerCase())
      if (previousName) delete result[previousName]
      result[name] = value
    }
  }
  return result
}

function baseRequest(options) {
  if (!VUE_APP_API_URL) {
    return Promise.reject({
      kind: 'configuration',
      msg: '未配置API服务地址',
    })
  }

  const token = cookie.get('accessToken')
  const sessionStillCurrent = () => {
    try {
      return cookie.get('accessToken') === token
    } catch (_error) {
      return false
    }
  }
  const staleSessionError = () => ({
    msg: '会话已更新，本次响应已忽略',
    kind: 'stale-session',
    staleSession: true,
  })
  const rejectAuthFailure = (msg, code, res, data, notify = false) => {
    if (!sessionStillCurrent()) return Promise.reject(staleSessionError())
    if (notify) {
      uni.showToast({ title: msg || '未登录', icon: 'none', duration: 2000 })
    }
    handleLoginFailure()
    return Promise.reject({ msg: msg || '未登录', code: code || 401, res, data, toLogin: true })
  }
  logger.debug('[api] request token present:', !!token)

  // 结构请求需要的参数
  const { url, params, data, login, headers, header, withCredentials, ...option } = options
  const requestHeaders = mergeHeaders(headers, header)
  if (!Object.keys(requestHeaders).some(name => name.toLowerCase() === 'content-type')) {
    requestHeaders['Content-Type'] = 'application/json'
  }

  // 尊重 login 选项；有 token 时才附带 Authorization，避免空 Bearer。
  if (login !== false && token) {
    for (const name of Object.keys(requestHeaders)) {
      if (name.toLowerCase() === 'authorization') delete requestHeaders[name]
    }
    requestHeaders.Authorization = 'Bearer ' + token
  }

  const timeout = typeof option.timeout === 'number' && Number.isFinite(option.timeout) && option.timeout > 0
    ? option.timeout
    : 60000

  // 发起请求。uni.request 要求完整 URL 和大写 method；相对路径仍保留配置中的 API 前缀。
  const requestOptions = {
    ...option,
    url: buildRequestUrl(VUE_APP_API_URL, url),
    method: String(option.method || 'GET').toUpperCase(),
    data: params || data,
    header: requestHeaders,
    dataType: option.dataType ?? 'json',
    timeout,
  }
  // #ifdef H5
  requestOptions.withCredentials = withCredentials === undefined ? false : withCredentials
  // #endif

  return requestWithUni(requestOptions)
    .then(res => {
      if (!sessionStillCurrent()) return Promise.reject(staleSessionError())
      const data = res && res.data && typeof res.data === 'object' ? res.data : null
	 // #ifdef H5
	 if (data && Number(data.code) === 1004004002 && isWeixin()) {
		 const configuredUrl = cookie.get('index_url')
		 const fallbackUrl = `${location.origin}/h5/#/pages/index/index`
		 let redirectUrl = fallbackUrl
		 try {
			 const parsed = new URL(configuredUrl || fallbackUrl, location.origin)
			 if (parsed.origin === location.origin) redirectUrl = parsed.href
		 } catch (_error) {
			 // Keep the same-origin fallback for malformed stored redirects.
		 }
		 logger.debug('[api] redirect_uri:', redirectUrl)
		 location.href = redirectUrl
		 return
	 }
	  // #endif

      const responseStatus = res && (res.status ?? res.statusCode)
      const responseCode = data && Number(data.code)
      if (Number(responseStatus) === 401 || responseCode === 401 || responseCode === 1004003004) {
        uni.hideLoading()
        const authCode = Number(responseStatus) === 401 ? 401 : responseCode
        return rejectAuthFailure((data && data.msg) || '未登录', authCode, res, data, true)
      }
      if (responseCode === 5109) {
        uni.showToast({
          title: data.msg || '请求失败',
          icon: 'none',
          duration: 2000,
        })
      }
      if (responseStatus !== undefined && Number(responseStatus) !== 200) {
        return Promise.reject({ msg: '请求失败', code: data && data.code, statusCode: responseStatus, res, data })
      }

      if (!data || data.code === undefined || data.code === null || data.code === '') {
        return Promise.reject({ msg: '接口返回格式错误', code: null, res, data })
      }

      if (responseCode !== 0) {
        if (responseCode !== 5109) {
          uni.showToast({
            title: data.msg || '请求失败',
            icon: 'none',
            duration: 2000,
          })
        }
        return Promise.reject({ msg: data.msg || '请求失败', code: responseCode, res, data })
      }

      return Promise.resolve(data.data)
    })
    .catch(error => {
      if (error && error.toLogin === true) return Promise.reject(error)
      if (!sessionStillCurrent()) return Promise.reject(staleSessionError())
      const errData = error && error.response && error.response.data
      const status = Number(error && (error.status ?? error.statusCode ?? (error.response && error.response.status)))
      const code = Number(errData && (errData.code ?? errData.status))
      if (status === 401 || code === 401 || code === 1004003004) {
        uni.hideLoading()
        return rejectAuthFailure((errData && errData.msg) || (error && error.message), code || 401, error, errData)
      }
      return Promise.reject(error)
    })
}

/**
 * http 请求基础类
 * 参考文档 https://www.kancloud.cn/yunye/axios/234845
 *
 */
const request = ['post', 'put', 'patch'].reduce((request, method) => {
  /**
   *
   * @param url string 接口地址
   * @param data object get参数
   * @param options object axios 配置项
   * @returns {AxiosPromise}
   */
  request[method] = (url, data = {}, options = {}) => {
    logger.debug('[api]', method.toUpperCase(), url)
    return baseRequest(Object.assign({ url, data, method }, defaultOpt, options))
  }
  return request
}, {})

;['get', 'delete', 'head'].forEach(method => {
  /**
   *
   * @param url string 接口地址
   * @param params object get参数
   * @param options object axios 配置项
   * @returns {AxiosPromise}
   */
  request[method] = (url, params = {}, options = {}) => {
    return baseRequest(Object.assign({ url, params, method }, defaultOpt, options))
  }
})

export default request
