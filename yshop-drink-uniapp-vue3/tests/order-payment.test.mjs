import test from 'node:test'
import assert from 'node:assert/strict'
import {
  confirmDrinkCardPayment,
  confirmOrderPayment,
  buildWechatV3PaymentRequest,
  exactDrinkCardAmount,
  exactOrderAmount,
  verifiedWechatV3PaymentStatus,
} from '../pages-checkout/utils/order-payment.js'
const expected = { orderId: 'server-order', shopId: 2, uid: 7 }
const WECHAT_APP_ID = 'wx834927bdc3a49fac'
const order = (props = {}) => ({ ...expected, paymentConfirmationVersion: 1, paid: 0, payPrice: '12.50', ...props })
const v3Response = (overrides = {}) => ({ payment_version: 3, trade_type: 'JSAPI',
  data: { appId: WECHAT_APP_ID, timeStamp: '1793290010', nonceStr: 'nonce',
    packageValue: 'prepay_id=prepay_1', signType: 'RSA', paySign: 'signature', total_fee: 1, provider: 'bad' },
  ...overrides })
test('V3 requestPayment requires the version marker and matching AppID, then maps only fixed RSA JSAPI fields', () => {
  const response = v3Response({ amount: 1, provider: 'bad' })
  assert.deepEqual(buildWechatV3PaymentRequest(response, WECHAT_APP_ID), {
    provider: 'wxpay', timeStamp: response.data.timeStamp, nonceStr: response.data.nonceStr,
    package: response.data.packageValue, signType: 'RSA', paySign: response.data.paySign,
  })
  for (const [responseValue, expectedAppId] of [
    [{ ...response, payment_version: undefined }, WECHAT_APP_ID],
    [{ ...response, payment_version: '3' }, WECHAT_APP_ID],
    [{ ...response, payment_version: 2 }, WECHAT_APP_ID],
    [{ ...response, trade_type: 'JSAPI_V3' }, WECHAT_APP_ID],
    [{ ...response, trade_type: 'MWEB' }, WECHAT_APP_ID],
    [{ ...response, data: null }, WECHAT_APP_ID],
    [{ ...response, data: { ...response.data, signType: 'MD5' } }, WECHAT_APP_ID],
    [{ ...response, data: { ...response.data, packageValue: 'bad' } }, WECHAT_APP_ID],
    [{ ...response, data: { ...response.data, appId: 'wx1111111111111111' } }, WECHAT_APP_ID],
    [response, ''],
    [response, 'wx1111111111111111'],
  ]) assert.throws(() => buildWechatV3PaymentRequest(responseValue, expectedAppId))
})
test('server amount uses exact cents; unknown asset, negative, fractional cents and foreign order fail closed', () => {
  assert.equal(exactOrderAmount(order({ payPrice: 0 }), expected), '0.00')
  assert.equal(exactOrderAmount(order({ payPrice: '0.5' }), expected), '0.50')
  for (const asset of [undefined, null, '', 'CASH']) {
    assert.equal(exactOrderAmount(order({ payAsset: asset }), expected), '12.50')
  }
  for (const props of [{ paymentConfirmationVersion: undefined }, { payPrice: null }, { payPrice: '-1' }, { payPrice: '1.234' }, { payPrice: '900719925474099.99' }, { uid: 8 }, { shopId: 3 }, { orderId: 'other' }, { paid: null }, { payAsset: 'DRINK_CARD', payPrice: '0.00' }, { payAsset: 'UNKNOWN_ASSET' }]) {
    assert.throws(() => exactOrderAmount(order(props), expected))
  }
  assert.throws(() => exactOrderAmount(order(), { ...expected, payAsset: 'UNKNOWN_ASSET' }), /资产/)
  assert.throws(() => exactOrderAmount(order(), { ...expected, payAsset: 'drink_card' }), /资产/)
})

test('an explicitly unknown expected asset blocks payment before invoking the provider', async () => {
  let payments = 0
  await assert.rejects(confirmOrderPayment({ ...expected, payAsset: 'UNKNOWN_ASSET' }, {
    readOrder: async () => order(), confirm: async () => true,
    invokePayment: async () => { payments++ }, isCurrent: () => true,
  }), /资产/)
  assert.equal(payments, 0)
})

test('WeChat V3 status accepts only the matching versioned CASH order identity and terminal vocabulary', () => {
  const expectedStatus = { paymentStatusVersion: 1, orderId: 'server-order', uid: 7, shopId: 2,
    payAsset: 'CASH', state: 'CLOSED' }
  const expectedAttempt = { orderId: 'server-order', uid: '7', shopId: 2, payAsset: 'CASH' }
  assert.equal(verifiedWechatV3PaymentStatus(expectedStatus, expectedAttempt), 'CLOSED')
  assert.equal(verifiedWechatV3PaymentStatus({ ...expectedStatus, payAsset: null }, { ...expectedAttempt, payAsset: undefined }), 'CLOSED')
  for (const invalid of [
    { ...expectedStatus, paymentStatusVersion: '1' },
    { ...expectedStatus, orderId: 9 },
    { ...expectedStatus, uid: '7' },
    { ...expectedStatus, uid: 8 },
    { ...expectedStatus, shopId: 3 },
    { ...expectedStatus, payAsset: 'DRINK_CARD' },
    { ...expectedStatus, state: 'NOTPAY' },
    { ...expectedStatus, state: 'UNKNOWN' },
  ]) assert.equal(verifiedWechatV3PaymentStatus(invalid, expectedAttempt), null)
  assert.equal(verifiedWechatV3PaymentStatus(expectedStatus, { ...expectedAttempt, payAsset: 'DRINK_CARD' }), null)
})
test('shows server precise amount before payment; SDK success with unpaid server remains pending', async () => {
  const calls = []; let reads = 0
  const result = await confirmOrderPayment(expected, {
    readOrder: async () => { calls.push('read'); reads++; return order() },
    confirm: async price => { calls.push(['confirm', price]); return true },
    invokePayment: async request => calls.push(['pay', request]), isCurrent: () => true,
  })
  assert.equal(result.status, 'PENDING'); assert.equal(reads, 2)
  assert.deepEqual(calls, ['read', ['confirm', '12.50'], ['pay', { orderId: expected.orderId, confirmedPayPrice: '12.50' }], 'read'])
})
test('cancel, detail failure and context change do not initiate payment', async () => {
  let payments = 0
  const adapters = { readOrder: async () => order(), confirm: async () => false, invokePayment: async () => payments++, isCurrent: () => true }
  assert.equal((await confirmOrderPayment(expected, adapters)).status, 'CANCELLED')
  await assert.rejects(confirmOrderPayment(expected, { ...adapters, readOrder: async () => { throw new Error('offline') } }), /offline/)
  let current = true
  await assert.rejects(confirmOrderPayment(expected, { ...adapters, isCurrent: () => current, confirm: async () => { current = false; return true } }), /未发起支付/)
  assert.equal(payments, 0)
})
test('SDK timeout still reads backend paid; failed query never claims success', async () => {
  let reads = 0
  const adapters = { readOrder: async () => order({ paid: reads++ ? 1 : 0 }), confirm: async () => true, invokePayment: async () => { throw new Error('SDK timeout') }, isCurrent: () => true }
  assert.equal((await confirmOrderPayment(expected, adapters)).status, 'PAID')
  reads = 0
  await assert.rejects(confirmOrderPayment(expected, { ...adapters, readOrder: async () => { if (reads++) throw new Error('query offline'); return order() } }), /query offline/)
})

test('cash payment rejects a card order and does not accept a changed amount after payment', async () => {
  let payments = 0
  await assert.rejects(confirmOrderPayment(expected, {
    readOrder: async () => cardOrder({ payPrice: '0.00' }), confirm: async () => true,
    invokePayment: async () => { payments++ }, isCurrent: () => true,
  }), /资产/)
  let reads = 0
  await assert.rejects(confirmOrderPayment(expected, {
    readOrder: async () => order({ payPrice: reads++ ? '11.50' : '12.50', paid: reads > 1 ? 1 : 0 }),
    confirm: async () => true, invokePayment: async () => { payments++ }, isCurrent: () => true,
  }), /资产或金额已变化/)
  reads = 0
  await assert.rejects(confirmOrderPayment(expected, {
    readOrder: async () => reads++ === 0 ? order() : cardOrder({ payPrice: '12.50', paid: 1 }),
    confirm: async () => true, invokePayment: async () => { payments++ }, isCurrent: () => true,
  }), /资产/)
  assert.equal(payments, 2)
})

test('an order with a previous payment attempt only queries; it cannot invoke payment again', async () => {
  let confirms = 0, payments = 0
  const result = await confirmOrderPayment({ ...expected, paymentAttempted: true }, {
    readOrder: async () => order(), isCurrent: () => true,
    confirm: async () => { confirms++; return true }, invokePayment: async () => payments++,
  })
  assert.equal(result.status, 'PENDING'); assert.equal(confirms, 0); assert.equal(payments, 0)
})

const cardOrder = (props = {}) => ({ ...expected, paymentConfirmationVersion: 1, payPrice: '0.00', paid: 0,
  payAsset: 'DRINK_CARD', drinkCardPaymentVersion: 1, drinkCardTenthsPayable: 7, ...props })
const cardExpected = { ...expected, payAsset: 'DRINK_CARD' }
const insufficientCardError = (props = {}) => ({ code: 1090000001, data: { code: 1090000001 },
  res: { statusCode: 200 }, ...props })

test('drink-card order requires its own asset, capability, zero cash amount, and safe frozen tenths', () => {
  assert.equal(exactDrinkCardAmount(cardOrder(), cardExpected), 7)
  assert.throws(() => exactDrinkCardAmount(cardOrder(), expected), /资产/)
  for (const props of [
    { payAsset: 'CASH' }, { drinkCardPaymentVersion: undefined }, { payPrice: '0.01' },
    { drinkCardTenthsPayable: -1 }, { drinkCardTenthsPayable: 1.5 },
    { drinkCardTenthsPayable: Number.MAX_SAFE_INTEGER + 1 }, { uid: 8 },
  ]) assert.throws(() => exactDrinkCardAmount(cardOrder(props), cardExpected))
})

test('drink-card payment confirms the frozen server quantity and sends that exact integer once', async () => {
  const calls = []; let reads = 0
  const result = await confirmDrinkCardPayment(cardExpected, {
    readOrder: async () => { reads++; return cardOrder({ paid: reads > 1 ? 1 : 0 }) },
    confirm: async value => { calls.push(['confirm', value]); return true },
    invokePayment: async request => calls.push(['pay', request]),
    isCurrent: () => true,
  })
  assert.equal(result.status, 'PAID')
  assert.equal(result.tenths, 7)
  assert.equal(reads, 2)
  assert.deepEqual(calls, [
    ['confirm', 7],
    ['pay', { orderId: expected.orderId, confirmedDrinkCardTenths: 7 }],
  ])
})

test('drink-card payment rejects cash assets and changed card tenths after debit', async () => {
  let payments = 0
  await assert.rejects(confirmDrinkCardPayment(cardExpected, {
    readOrder: async () => order({ payPrice: '0.00' }), confirm: async () => true,
    invokePayment: async () => { payments++ }, isCurrent: () => true,
  }), /资产/)
  let reads = 0
  await assert.rejects(confirmDrinkCardPayment(cardExpected, {
    readOrder: async () => cardOrder({ drinkCardTenthsPayable: reads++ ? 8 : 7, paid: reads > 1 ? 1 : 0 }),
    confirm: async () => true, invokePayment: async () => { payments++ }, isCurrent: () => true,
  }), /资产或用量已变化/)
  reads = 0
  await assert.rejects(confirmDrinkCardPayment(cardExpected, {
    readOrder: async () => reads++ === 0 ? cardOrder() : order({ payPrice: '0.00', paid: 1 }),
    confirm: async () => true, invokePayment: async () => { payments++ }, isCurrent: () => true,
  }), /资产/)
  assert.equal(payments, 2)
})

test('only a matching HTTP-200 insufficient-card response plus the same unpaid frozen order is declined', async () => {
  const result = await confirmDrinkCardPayment(cardExpected, {
    readOrder: async () => cardOrder(), confirm: async () => true,
    invokePayment: async () => { throw insufficientCardError() }, isCurrent: () => true,
  })
  assert.deepEqual(result, {
    status: 'DECLINED', code: 1090000001, orderId: 'server-order', uid: '7', shopId: '2',
    payAsset: 'DRINK_CARD', paymentConfirmationVersion: 1, drinkCardPaymentVersion: 1,
    payPrice: '0.00', paid: 0, tenths: 7,
  })

  for (const error of [
    insufficientCardError({ res: { statusCode: 503 } }),
    { ...insufficientCardError(), code: 1090000002 },
    { ...insufficientCardError(), data: { code: 1090000002 } },
    { code: 1090000001, data: { code: 1090000001 }, statusCode: 200 },
  ]) {
    const pending = await confirmDrinkCardPayment(cardExpected, {
      readOrder: async () => cardOrder(), confirm: async () => true,
      invokePayment: async () => { throw error }, isCurrent: () => true,
    })
    assert.equal(pending.status, 'PENDING')
  }

  let reads = 0
  await assert.rejects(confirmDrinkCardPayment(cardExpected, {
    readOrder: async () => cardOrder({ drinkCardTenthsPayable: reads++ ? 8 : 7 }),
    confirm: async () => true, invokePayment: async () => { throw insufficientCardError() }, isCurrent: () => true,
  }), /资产或用量已变化/)

  const paid = await confirmDrinkCardPayment(cardExpected, {
    readOrder: async () => cardOrder({ paid: 1 }), confirm: async () => true,
    invokePayment: async () => { throw insufficientCardError() }, isCurrent: () => true,
  })
  assert.equal(paid.status, 'PAID', 'the authoritative paid order must never be released for retry')

  let current = true
  reads = 0
  await assert.rejects(confirmDrinkCardPayment(cardExpected, {
    readOrder: async () => {
      reads++
      if (reads === 2) current = false
      return cardOrder()
    }, confirm: async () => true, invokePayment: async () => { throw insufficientCardError() }, isCurrent: () => current,
  }), /账号或订单内容已变化/)
})

test('canceling or restoring an attempted drink-card payment never calls debit', async () => {
  let payments = 0
  const adapters = {
    readOrder: async () => cardOrder(), confirm: async () => false,
    invokePayment: async () => { payments++ }, isCurrent: () => true,
  }
  assert.equal((await confirmDrinkCardPayment(cardExpected, adapters)).status, 'CANCELLED')
  assert.equal((await confirmDrinkCardPayment({ ...cardExpected, paymentAttempted: true }, {
    ...adapters, confirm: async () => { throw new Error('must not confirm') },
  })).status, 'PENDING')
  assert.equal(payments, 0)
})
