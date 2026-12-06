// #021 待支付订单的两个出口：去支付 / 取消订单（订单列表行与详情页共用）。
// 支付终态以服务端订单读取为准（paid=1），客户端支付成功回调只用于推进流程；
// 取消带二次确认，取消后由服务端释放库存并保留「已取消」状态行。
import { orderCancel, orderDetail, payUnify } from '@/api/order'
import { buildWechatV3PaymentRequest, confirmDrinkCardPayment, confirmOrderPayment } from '@/utils/order-payment'
import { formatTenths } from '@/utils/bar-format'
import { canPayOrder } from '@/utils/customer-order-display'

/**
 * 对已存在的待支付订单发起支付。
 * 返回支付状态机的结果（PAID/PENDING/CANCELLED/DECLINED），调用方据此刷新界面。
 */
export async function payPendingOrder(orderId) {
  const order = await orderDetail(orderId)
  if (!canPayOrder(order)) throw new Error('订单当前不可支付，请刷新后查看')
  const isDrinkCard = order.payAsset === 'DRINK_CARD'
  const machine = isDrinkCard ? confirmDrinkCardPayment : confirmOrderPayment
  return machine({
    orderId: String(order.orderId), uid: String(order.uid), shopId: String(order.shopId),
    payAsset: order.payAsset || 'CASH', paymentAttempted: false,
  }, {
    readOrder: async () => await orderDetail(orderId),
    isCurrent: () => true,
    confirm: value => new Promise(resolve => uni.showModal({
      title: isDrinkCard ? '确认水卡用量' : '确认支付金额',
      content: isDrinkCard
        ? `服务端订单应付水卡：${formatTenths(value)}。确认后拉起支付。`
        : `服务端订单应付：￥${value}。确认后拉起微信支付。`,
      confirmText: '去支付',
      success: r => resolve(r.confirm === true), fail: () => resolve(false),
    })),
    invokePayment: async request => {
      if (isDrinkCard) {
        const data = await payUnify({
          uni: request.orderId, paytype: 'drink_card',
          confirmedDrinkCardTenths: request.confirmedDrinkCardTenths,
        })
        if (!data) throw new Error('水卡扣账请求结果未确认')
        return
      }
      const data = await payUnify({
        uni: request.orderId, confirmedPayPrice: request.confirmedPayPrice,
        from: 'routine', paytype: 'weixin',
      })
      if (!data) throw new Error('支付请求结果未确认')
      if (!(data.payment_version === 3 && data.trade_type === 'JSAPI')) {
        throw new Error('当前客户端仅支持微信小程序支付')
      }
      let appId = ''
      try { appId = uni.getAccountInfoSync()?.miniProgram?.appId || '' } catch (_error) {}
      const requestParams = buildWechatV3PaymentRequest(data, appId)
      await new Promise((resolve, reject) => uni.requestPayment({
        ...requestParams,
        success: resolve,
        fail: e => reject(new Error(e?.errMsg || '微信支付未完成')),
      }))
    },
  })
}

/** 取消待支付订单：二次确认 → 服务端取消（释放库存）→ 返回是否已执行取消。 */
export async function cancelPendingOrderWithConfirm(orderId) {
  const confirmed = await new Promise(resolve => uni.showModal({
    title: '取消订单',
    content: '取消后本单将释放库存且不可恢复，确定取消吗？',
    confirmText: '取消订单',
    confirmColor: '#8f2024',
    success: r => resolve(r.confirm === true), fail: () => resolve(false),
  }))
  if (!confirmed) return false
  await orderCancel({ id: orderId })
  return true
}
