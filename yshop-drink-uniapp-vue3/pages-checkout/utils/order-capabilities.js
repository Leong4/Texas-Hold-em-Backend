// Customer checkout currently supports only the in-store compatibility value.
// Legacy and unknown values must be rejected instead of being coerced to it.
export const CUSTOMER_ORDER_TYPE_CAPABILITIES = Object.freeze({
  takein: Object.freeze({ enabled: true }),
  takeout: Object.freeze({ enabled: false }),
  desk: Object.freeze({ enabled: false }),
})

export const ORDER_TYPE_DISABLED_MESSAGE = '该订单类型当前未启用，请返回菜单按店内订单重新核对购物车。'

export function isCustomerOrderTypeEnabled(orderType) {
  if (typeof orderType !== 'string' || !Object.prototype.hasOwnProperty.call(CUSTOMER_ORDER_TYPE_CAPABILITIES, orderType)) {
    return false
  }
  return CUSTOMER_ORDER_TYPE_CAPABILITIES[orderType].enabled === true
}
