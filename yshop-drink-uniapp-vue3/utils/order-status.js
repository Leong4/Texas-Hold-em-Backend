// Shared order status mapping for both order list views (main tab page and
// pages-order subpackage). Labels mirror the backend StatusDto titles
// (AppStoreOrderServiceImpl) including the takeout/takein wording split;
// unknown orders degrade to a visible placeholder instead of an empty cell.
export function orderPaymentLabel(order) {
  if (order?.payAsset === 'DRINK_CARD') {
    const tenths = order.drinkCardTenthsPayable
    return Number.isSafeInteger(tenths) && tenths >= 0 ? `${(tenths / 10).toFixed(1).replace(/\.0$/, '')}张水卡` : '水卡用量待确认'
  }
  return order?.payPrice === null || order?.payPrice === undefined ? '金额待确认' : `￥${order.payPrice}`
}

export function orderStatusLabel(order) {
  if (!order || typeof order !== 'object') return '未知状态'
  if (Number(order.refundStatus) === 1) return '申请退款中'
  if (Number(order.refundStatus) === 2) return '已退款'
  if (Number(order.paid) !== 1) return '未支付'
  const status = Number(order.status)
  const takeout = order.orderType === 'takeout'
  if (status === 0) return '制作中'
  if (status === 1) return takeout ? '配送中' : '待取餐'
  if (status === 2) return takeout ? '已收货' : '已取餐'
  if (status === 3) return '交易完成'
  return '未知状态'
}

// "确认收到餐" action gate, shared verbatim by both list views. The legacy
// numeric condition stays authoritative — this helper must not change it.
export function canReceiveOrder(order) {
  if (!order || typeof order !== 'object') return false
  return Number(order.paid) > 0 && Number(order.status) < 2 && Number(order.refundStatus) === 0
}
