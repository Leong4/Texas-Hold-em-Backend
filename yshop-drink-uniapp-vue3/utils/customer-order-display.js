export function customerOrderTypeLabel(orderType) {
  if (orderType === 'takein') return '店内订单'
  if (orderType === 'takeout' || orderType === 'desk') return '历史类型待核对'
  return '订单类型待核对'
}

// Keep the backend status model untouched while removing restaurant workflow
// language from the customer-facing order pages.
export function customerOrderStatusLabel(order) {
  if (!order || typeof order !== 'object') return '未知状态'
  // #021：已取消（软取消保留行）优先展示
  if (isOrderCancelled(order)) return '已取消'
  const refundStatus = order.refundStatus
  if (refundStatus === 1 || refundStatus === '1') return '申请退款中'
  if (refundStatus === 2 || refundStatus === '2') return '已退款'
  if (refundStatus === 3 || refundStatus === '3') return '部分退款'
  if (refundStatus !== 0 && refundStatus !== '0') return '未知状态'
  if (order.paid === 0 || order.paid === '0') return '待支付'
  if (order.paid !== 1 && order.paid !== '1') return '未知状态'
  if (order.status === null || order.status === undefined || order.status === '') return '未知状态'
  const status = Number(order.status)
  if (status === 0) return '待履约'
  if (status === 1) return '履约中'
  if (status === 2) return '已收货'
  if (status === 3) return '已完成'
  return '未知状态'
}

/** #021：订单是否已被取消（软取消标记）。 */
export function isOrderCancelled(order) {
  if (!order || typeof order !== 'object') return false
  const cancelled = order.cancelStatus
  return cancelled === 1 || cancelled === '1'
}

/** #021：未支付且未取消的订单可「去支付」。 */
export function canPayOrder(order) {
  if (!order || typeof order !== 'object') return false
  const paid = Number(order.paid)
  const refundStatus = Number(order.refundStatus)
  return paid === 0 && refundStatus === 0 && !isOrderCancelled(order)
}

export function couponScopeLabel(type) {
  if (type === 0 || type === '0' || type === 1 || type === '1') return '店内消费'
  if (type === 2 || type === '2') return '历史范围未启用'
  return '适用范围待核对'
}

/** 半价券批次三：折扣券（discountType=1）的优惠描述；非折扣券返回 ''。 */
export function couponDiscountLabel(item) {
  if (!item || Number(item.discountType) !== 1) return ''
  const percent = Number(item.discountPercent)
  if (!Number.isSafeInteger(percent) || percent < 1 || percent > 99) return '折扣'
  const zhe = percent % 10 === 0 ? String(percent / 10) : (percent / 10).toFixed(1)
  const cap = Number(item.maxDiscountFen)
  const capText = Number.isSafeInteger(cap) && cap > 0 ? `·封顶¥${(cap / 100).toFixed(2).replace(/\.00$/, '')}` : ''
  return `${zhe}折${capText}`
}

/** 半价券批次三：适用范围描述（scopeType=1 指定商品 N 款；整单/旧券=整单通用）。 */
export function couponScopeTargetLabel(item) {
  if (!item || Number(item.scopeType) !== 1) return '整单通用'
  const ids = item.scopeProductIds
  const n = Array.isArray(ids) ? ids.length : 0
  return n > 0 ? `指定商品${n}款` : '指定商品'
}
