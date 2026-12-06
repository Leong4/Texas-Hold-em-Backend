import api from './api'

/**
 * 订单列表  
 */
export function orderTakeFoods(data) {
  return api.get('/order/list', data, { login: true })
}

/**
 * 订单创建  
 */
export function orderSubmit(data) {
  return api.post(`/order/create`, data, { login: true })
}

/** 查询同一用户下单请求的持久化创建结果。 */
export function orderCreateStatus(requestId) {
  return api.get(`/order/create-status`, { requestId }, { login: true })
}

/** Read the authenticated owner's WeChat V3 payment state when a canceled order detail is unavailable. */
export function orderWechatV3Status(orderId) {
  return api.get(`/order/wechat-v3/status`, { orderId }, { login: true })
}



/**
 * 订单列表  
 */
export function orderGetOrders(data) {
  return api.get(`/order/list`, data, { login: true })
}


/**
 * 计算详情 
 */
export function orderDetail(data) {
  return api.get(`/order/detail/${data}`, data, { login: true })
}



/**
 * 订单收货 
 */
export function orderReceive(data) {
  return api.post(`/order/take`, data, { login: true })
}

/**
 * 订单退款
 */
export function orderRefund(data) {
  return api.post(`/order/refund`, data, { login: true })
}

/**
 * #021 取消待支付订单（服务端释放库存；data: { id: 订单号 }）
 */
export function orderCancel(data) {
  return api.post(`/order/cancel`, data, { login: true })
}


/**
 * 订单支付：confirmedPayPrice 为用户确认的服务端订单应付元值，仅用于一致性校验。
 */
export function payUnify(data) {
  return api.post(`/order/pay`, data, { login: true })
}

/**
 * getWechatConfig 	
 */
export function getWechatConfig() {
  return api.get(`/member/wx-mp/create-jsapi-signature`, { url: location.href }, { login: true })
}
