// #033 酒馆余额充值：金额全链路分；支付以服务端查单/回调终态为准（接口 success 不作入账依据）。
import api from './api.js'
import { VUE_APP_API_URL } from '../config/index.js'
import cookie from '../utils/cookie.js'

function base() {
  return `${String(VUE_APP_API_URL || '').replace(/\/+$/, '')}/app-api`
}

function request(path, { method = 'GET', data = null, params = {} } = {}) {
  const token = cookie.get('accessToken')
  const query = Object.keys(params || {})
    .filter((key) => params[key] !== undefined && params[key] !== null && params[key] !== '')
    .map((key) => `${encodeURIComponent(key)}=${encodeURIComponent(params[key])}`)
    .join('&')
  const url = `${base()}${path}${query ? `?${query}` : ''}`
  return new Promise((resolve, reject) => {
    uni.request({
      url,
      method,
      data: data || undefined,
      header: token ? { Authorization: `Bearer ${token}` } : {},
      success: (res) => {
        const body = res.data || {}
        if (res.statusCode === 401) {
          reject({ msg: '登录状态已失效，请重新登录', code: 401 })
          return
        }
        if (body.code === 0) resolve(body.data)
        else reject({ msg: body.msg || '充值服务暂不可用', code: body.code })
      },
      fail: (err) => reject({ msg: (err && err.errMsg) || '网络异常，请稍后重试', code: 0 }),
    })
  })
}

export function getRechargePresets() {
  return request('/member/recharge/presets')
}

export function createRecharge(amountFen) {
  return request('/member/recharge/create', { method: 'POST', data: { amountFen } })
}

export function getRechargeStatus(rechargeId) {
  return request('/member/recharge/status', { params: { rechargeId } })
}

/** 拉起微信支付（payment 为 create 返回的 jsapi 参数对象）。 */
export function requestRechargePayment(payment) {
  return new Promise((resolve, reject) => {
    uni.requestPayment({
      provider: 'wxpay',
      timeStamp: payment.timeStamp,
      nonceStr: payment.nonceStr,
      package: payment.packageValue || payment.package,
      signType: payment.signType || 'RSA',
      paySign: payment.paySign,
      success: resolve,
      fail: (err) => reject({ cancelled: err && /cancel/i.test(err.errMsg || ''), msg: (err && err.errMsg) || '支付未完成' }),
    })
  })
}

/** 轮询充值单状态（服务端查单兜底入账）；成功/失败终态返回，超时返回 'TIMEOUT'。 */
export function waitForRecharge(rechargeId, { attempts = 8, intervalMs = 1500 } = {}) {
  return new Promise((resolve) => {
    let n = 0
    const tick = () => {
      n += 1
      getRechargeStatus(rechargeId)
        .then((state) => {
          if (state.status === 'PAID') { resolve('PAID'); return }
          if (state.status === 'CLOSED') { resolve('CLOSED'); return }
          if (n >= attempts) { resolve('TIMEOUT'); return }
          setTimeout(tick, intervalMs)
        })
        .catch(() => {
          if (n >= attempts) { resolve('TIMEOUT'); return }
          setTimeout(tick, intervalMs)
        })
    }
    tick()
  })
}
