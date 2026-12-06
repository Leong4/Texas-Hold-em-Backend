// Existing mall orders are priced in yuan. Never accept the cart estimate as a debit amount.
const DRINK_CARD_INSUFFICIENT_CODE = 1090000001

function isDrinkCardInsufficientRejection(error) {
  const responseStatuses = [error?.res?.status, error?.res?.statusCode]
    .filter(status => status !== undefined && status !== null)
  return responseStatuses.length > 0 && responseStatuses.every(status => Number(status) === 200) &&
    error?.code === DRINK_CARD_INSUFFICIENT_CODE && error?.data?.code === DRINK_CARD_INSUFFICIENT_CODE
}

export function exactOrderAmount(order, expected) {
  if (order?.paymentConfirmationVersion !== 1) throw new Error('服务端尚未支持金额确认，暂停支付')
  if (!order || String(order.orderId) !== String(expected.orderId) ||
      String(order.shopId) !== String(expected.shopId) || String(order.uid) !== String(expected.uid) ||
      ![0, 1].includes(order.paid)) throw new Error('订单归属或状态无法确认，请查看订单')
  const orderAsset = order.payAsset === undefined || order.payAsset === null || order.payAsset === ''
    ? 'CASH' : order.payAsset
  const expectedAsset = expected.payAsset === undefined || expected.payAsset === null || expected.payAsset === ''
    ? 'CASH' : expected.payAsset
  if (!['CASH', 'DRINK_CARD'].includes(orderAsset) || !['CASH', 'DRINK_CARD'].includes(expectedAsset) ||
      orderAsset !== expectedAsset) {
    throw new Error('订单支付资产与当前操作不一致，请查看订单')
  }
  const value = String(order.payPrice ?? '')
  if (!/^\d+(?:\.\d{1,2})?$/.test(value)) throw new Error('精确金额无法确认，暂停支付')
  const [whole, decimal = ''] = value.split('.')
  const fen = Number(whole + decimal.padEnd(2, '0'))
  if (!Number.isSafeInteger(fen)) throw new Error('金额超出范围，暂停支付')
  return `${Math.floor(fen / 100)}.${String(fen % 100).padStart(2, '0')}`
}

/** Accept a versioned V3 status only when it is bound to the same cash order and owner. */
export function verifiedWechatV3PaymentStatus(status, expected) {
  if (!status || typeof status !== 'object' || Array.isArray(status) ||
      status.paymentStatusVersion !== 1 || typeof status.orderId !== 'string' || !status.orderId ||
      !Number.isSafeInteger(status.uid) || !Number.isSafeInteger(status.shopId)) return null
  const asset = value => value === undefined || value === null || value === '' ? 'CASH' : value
  const expectedAsset = asset(expected?.payAsset)
  const actualAsset = asset(status.payAsset)
  if (expectedAsset !== 'CASH' || actualAsset !== expectedAsset ||
      String(status.orderId) !== String(expected?.orderId) ||
      String(status.uid) !== String(expected?.uid) ||
      String(status.shopId) !== String(expected?.shopId) ||
      !['CLOSED', 'PAID', 'PENDING'].includes(status.state)) return null
  return status.state
}

/** Accept only the marked V3 response, bind it to this mini program, and map a fixed SDK whitelist. */
export function buildWechatV3PaymentRequest(response, expectedAppId) {
  if (!response || typeof response !== 'object' || Array.isArray(response) ||
      response.payment_version !== 3 || response.trade_type !== 'JSAPI' ||
      !response.data || typeof response.data !== 'object' || Array.isArray(response.data)) {
    throw new Error('微信支付响应协议无法确认，请查询订单状态')
  }
  const parameters = response.data
  const appId = parameters.appId
  const timeStamp = parameters.timeStamp
  const nonceStr = parameters.nonceStr
  const packageValue = parameters.packageValue
  const signType = parameters.signType
  const paySign = parameters.paySign
  if (typeof expectedAppId !== 'string' || !/^wx[0-9a-f]{16}$/.test(expectedAppId) ||
      typeof appId !== 'string' || appId !== expectedAppId ||
      typeof timeStamp !== 'string' || !/^\d{1,16}$/.test(timeStamp) ||
      typeof nonceStr !== 'string' || !/^[\x21-\x7e]{1,128}$/.test(nonceStr) ||
      typeof packageValue !== 'string' || !/^prepay_id=[\x21-\x7e]{1,256}$/.test(packageValue) ||
      signType !== 'RSA' || typeof paySign !== 'string' || paySign.length < 1 || paySign.length > 1024) {
    throw new Error('微信支付参数无法确认，请查询订单状态')
  }
  return {
    provider: 'wxpay', timeStamp, nonceStr, package: packageValue, signType: 'RSA', paySign,
  }
}

export function exactDrinkCardAmount(order, expected) {
  const cashAmount = exactOrderAmount(order, expected)
  if (order?.payAsset !== 'DRINK_CARD' || order?.drinkCardPaymentVersion !== 1) {
    throw new Error('服务端尚未确认水卡订单，暂停支付')
  }
  if (cashAmount !== '0.00') throw new Error('水卡订单包含人民币金额，已暂停支付')
  if (!Number.isSafeInteger(order.drinkCardTenthsPayable) || order.drinkCardTenthsPayable < 0) {
    throw new Error('服务端水卡用量无法确认，暂停支付')
  }
  return order.drinkCardTenthsPayable
}

export async function confirmOrderPayment(expected, { readOrder, confirm, invokePayment, isCurrent }) {
  const order = await readOrder(expected.orderId)
  const price = exactOrderAmount(order, expected)
  if (!isCurrent()) throw new Error('账号或订单内容已变化，请重新核对订单')
  if (order.paid === 1) return { status: 'PAID', price }
  if (expected.paymentAttempted) return { status: 'PENDING', price }
  if (!await confirm(price)) return { status: 'CANCELLED', price }
  if (!isCurrent()) throw new Error('账号或订单内容已变化，未发起支付')
  let paymentError
  try {
    await invokePayment({ orderId: expected.orderId, confirmedPayPrice: price })
  } catch (error) {
    paymentError = error
  }
  // Cancellation/timeout can race a successful callback; always read the server order.
  const result = await readOrder(expected.orderId)
  const resultPrice = exactOrderAmount(result, expected)
  if (resultPrice !== price || (result.payAsset === 'DRINK_CARD') !== (order.payAsset === 'DRINK_CARD')) {
    throw new Error('支付订单资产或金额已变化，请查询订单状态')
  }
  if (!isCurrent()) throw new Error('账号或订单内容已变化，请在原账号查看支付结果')
  return { status: result.paid === 1 ? 'PAID' : 'PENDING', price, paymentError }
}

export async function confirmDrinkCardPayment(expected, { readOrder, confirm, invokePayment, isCurrent }) {
  if (expected?.payAsset !== 'DRINK_CARD') throw new Error('当前操作未确认使用水卡，暂停支付')
  const order = await readOrder(expected.orderId)
  const price = exactOrderAmount(order, expected)
  const tenths = exactDrinkCardAmount(order, expected)
  if (!isCurrent()) throw new Error('账号或订单内容已变化，请重新核对订单')
  if (order.paid === 1) return { status: 'PAID', tenths }
  if (expected.paymentAttempted) return { status: 'PENDING', tenths }
  if (!await confirm(tenths)) return { status: 'CANCELLED', tenths }
  if (!isCurrent()) throw new Error('账号或订单内容已变化，未发起水卡支付')
  let paymentError
  try {
    await invokePayment({ orderId: expected.orderId, confirmedDrinkCardTenths: tenths })
  } catch (error) {
    paymentError = error
  }
  // A timeout can race a successful debit; always read the frozen server order.
  const result = await readOrder(expected.orderId)
  const resultPrice = exactOrderAmount(result, expected)
  const resultTenths = exactDrinkCardAmount(result, expected)
  if (resultTenths !== tenths || resultPrice !== price || result.payAsset !== order.payAsset) {
    throw new Error('水卡订单资产或用量已变化，请查询订单状态')
  }
  if (!isCurrent()) throw new Error('账号或订单内容已变化，请在原账号查看水卡订单')
  if (paymentError && result.paid === 0 && isDrinkCardInsufficientRejection(paymentError)) {
    return {
      status: 'DECLINED',
      code: DRINK_CARD_INSUFFICIENT_CODE,
      orderId: String(result.orderId),
      uid: String(result.uid),
      shopId: String(result.shopId),
      payAsset: result.payAsset,
      paymentConfirmationVersion: result.paymentConfirmationVersion,
      drinkCardPaymentVersion: result.drinkCardPaymentVersion,
      payPrice: resultPrice,
      paid: result.paid,
      tenths: resultTenths,
    }
  }
  return { status: result.paid === 1 ? 'PAID' : 'PENDING', tenths, paymentError }
}
