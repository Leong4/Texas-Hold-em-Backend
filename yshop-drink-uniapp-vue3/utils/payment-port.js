/**
 * Provider-independent payment boundary for HTML and future mini-program hosts.
 * The host supplies server API calls and a platform SDK adapter. No provider
 * keys, amounts or entitlement writes belong in the browser.
 * Not wired into the existing checkout until the chosen provider is accepted.
 */
export async function payOrder(orderId, { createPayment, invokePayment, queryPayment } = {}) {
  if ((typeof orderId !== 'string' && typeof orderId !== 'number') || !String(orderId).trim()) {
    throw new Error('缺少订单编号')
  }
  for (const adapter of [createPayment, invokePayment, queryPayment]) {
    if (typeof adapter !== 'function') throw new Error('收款服务尚未配置')
  }
  // Reuse the merchant order ID on retries; the server owns payment idempotency.
  const session = await createPayment({ orderId: String(orderId) })
  if (!session || !session.paymentId || !session.channel || !session.params) {
    throw new Error('支付参数不完整')
  }
  await invokePayment(session) // SDK completion alone never marks an order paid.
  const result = await queryPayment({ orderId: String(orderId), paymentId: session.paymentId })
  if (!result || !['PAID', 'PENDING', 'CLOSED', 'FAILED'].includes(result.status)) {
    throw new Error('支付状态无法确认，请查看订单')
  }
  return result
}
