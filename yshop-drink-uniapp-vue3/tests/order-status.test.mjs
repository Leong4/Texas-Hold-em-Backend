import test from 'node:test'
import assert from 'node:assert/strict'

import { orderStatusLabel, canReceiveOrder } from '../utils/order-status.js'

test('orderStatusLabel mirrors the backend StatusDto titles including takeout wording', () => {
  const base = { paid: 1, status: 0, refundStatus: 0, orderType: 'takein' }
  assert.equal(orderStatusLabel(base), '制作中')
  assert.equal(orderStatusLabel({ ...base, status: 1 }), '待取餐')
  assert.equal(orderStatusLabel({ ...base, status: 1, orderType: 'takeout' }), '配送中')
  assert.equal(orderStatusLabel({ ...base, status: 2 }), '已取餐')
  assert.equal(orderStatusLabel({ ...base, status: 2, orderType: 'takeout' }), '已收货')
  assert.equal(orderStatusLabel({ ...base, status: 3 }), '交易完成')
  assert.equal(orderStatusLabel({ ...base, paid: 0 }), '未支付')
  assert.equal(orderStatusLabel({ ...base, refundStatus: 1 }), '申请退款中')
  assert.equal(orderStatusLabel({ ...base, status: 1, refundStatus: 2 }), '已退款')
  assert.equal(orderStatusLabel({ ...base, status: 9 }), '未知状态')
  assert.equal(orderStatusLabel(null), '未知状态')
})

test('canReceiveOrder keeps the legacy numeric gate without weakening it', () => {
  const base = { paid: 1, status: 0, refundStatus: 0 }
  assert.equal(canReceiveOrder(base), true)
  assert.equal(canReceiveOrder({ ...base, status: 1 }), true)
  assert.equal(canReceiveOrder({ ...base, status: 2 }), false)
  assert.equal(canReceiveOrder({ ...base, paid: 0 }), false)
  assert.equal(canReceiveOrder({ ...base, refundStatus: 1 }), false)
  assert.equal(canReceiveOrder(null), false)
  assert.equal(canReceiveOrder({ paid: '1', status: '0', refundStatus: '0' }), true)
})

test('refund takes priority over paid/status exactly like the backend StatusDto', () => {
  assert.equal(orderStatusLabel({ paid: 1, status: 1, refundStatus: 1, orderType: 'takein' }), '申请退款中')
  assert.equal(orderStatusLabel({ paid: 0, status: 0, refundStatus: 2, orderType: 'takein' }), '已退款')
})
