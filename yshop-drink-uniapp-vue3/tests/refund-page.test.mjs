import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import test from 'node:test'
import { computed, ref } from 'vue'

async function createRefundPage({ detail = null, detailError = null } = {}) {
  const source = await readFile(new URL('../pages-order/orders/refund.vue', import.meta.url), 'utf8')
  const script = source.match(/<script setup>([\s\S]*?)<\/script>/)?.[1] || ''
  const start = script.indexOf("const title = ref('申请退款')")
  assert.notEqual(start, -1, 'refund page state block exists')
  const calls = { detail: [], refund: [], toasts: [] }
  let loadOptions
  const run = new Function('ref', 'computed', 'onLoad', 'orderDetail', 'orderRefund', 'uni',
    `${script.slice(start)}\nreturn { onLoad: options => loadOptions(options), get routeOptions() { return routeOptions.value }, get orderId() { return orderId.value }, get payPrice() { return payPrice.value }, get totalPrice() { return totalPrice.value }, get contextLoading() { return contextLoading.value }, get contextError() { return contextError.value }, get canSubmitRefund() { return canSubmitRefund.value }, refund }`)(
    ref,
    computed,
    callback => { loadOptions = callback },
    async id => { calls.detail.push(id); if (detailError) throw detailError; return detail },
    async payload => { calls.refund.push(payload); return true },
    { showToast: options => calls.toasts.push(options) },
  )
  return { page: run, calls, load: options => loadOptions(options) }
}

test('refund page refuses missing or ineligible order context without calling refund API', async () => {
  const missing = await createRefundPage({ detail: null })
  await missing.load({ payPrice: '10.00', totalPrice: '12.00' })
  assert.equal(missing.page.canSubmitRefund, false)
  assert.equal(missing.page.payPrice, '—')
  assert.equal(missing.page.totalPrice, '—')
  await missing.page.refund()
  assert.deepEqual(missing.calls.detail, [])
  assert.deepEqual(missing.calls.refund, [])

  const ineligible = await createRefundPage({ detail: { orderId: 'O-2', paid: 0, refundStatus: 0, payPrice: 3, totalPrice: 3 } })
  await ineligible.load({ orderId: 'O-2', payPrice: '3', totalPrice: '3' })
  assert.equal(ineligible.page.canSubmitRefund, false)
  assert.deepEqual(ineligible.calls.detail, ['O-2'])
  assert.deepEqual(ineligible.calls.refund, [])
})

test('refund page uses server order values and submits only verified context', async () => {
  const page = await createRefundPage({ detail: {
    orderId: 'O-3', paid: 1, refundStatus: 0, payAsset: 'CASH', payPrice: 12.5, totalPrice: 15,
  } })
  await page.load({ orderId: 'O-3', payPrice: '999999', totalPrice: '999999' })
  assert.equal(page.page.canSubmitRefund, true)
  assert.equal(page.page.payPrice, '12.50')
  assert.equal(page.page.totalPrice, '15.00')
  await page.page.refund()
  assert.deepEqual(page.calls.refund, [{ refundReasonWapExplain: '', uni: 'O-3', text: '协商一致' }])
  assert.equal(page.calls.toasts.at(-1)?.title, '提交成功')
})

