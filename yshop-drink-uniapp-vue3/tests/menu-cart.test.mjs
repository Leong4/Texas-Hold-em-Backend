import test from 'node:test'
import assert from 'node:assert/strict'
import { estimateCart, productEstimate, singleSku, specOptionsOf, matchSku, skuEstimate } from '../utils/menu-cart.js'

const product = price => ({ price: '999.99', productValue: { default: { unique: 'sku-1', price } } })
const item = (price, quantity = 1) => ({ productId: 1, quantity, price: productEstimate(product(price)) })

test('preview totals use integer fen, including zero, without decimal drift', () => {
  const total = estimateCart([item('0.10'), item('0.20'), item('12.34', 3), item(0)])
  assert.equal(total.yuanFen, 3732)
  assert.equal(total.count, 6)
  assert.equal(total.complete, true)
  assert.equal(estimateCart([]).yuanFen, 0)
})

test('card tenths and fen stay separate; no conversion rate is inferred', () => {
  const result = estimateCart([item('12.50', 2), { quantity: 3, price: { unit: 'card', amountMinor: 5 } }])
  assert.equal(result.yuanFen, 2500)
  assert.equal(result.cardTenths, 15)
  assert.equal(productEstimate(product(1)).unit, 'yuan')
})

test('missing, invalid or multi-spec prices cannot become free items', () => {
  for (const price of [null, undefined, '', ' ', -1, '0.001', '1e2', Infinity, true, Number.MAX_SAFE_INTEGER]) {
    assert.equal(productEstimate(product(price)), null)
    const result = estimateCart([item(price, 2)])
    assert.equal(result.complete, false)
    assert.equal(result.unknownCount, 2)
  }
  assert.equal(productEstimate({ price: '9.99', productValue: { a: {unique:'a',price:1}, b:{unique:'b',price:2} } }), null)
  assert.equal(productEstimate({ price: '9.99' }), null)
  assert.equal(singleSku({ productValue: { a: { price: 1 } } }), null)
})

test('quantity boundaries and overflow cannot produce a payable result', () => {
  for (const quantity of [0, -1, 1.2, 100, '1', NaN]) assert.throws(() => estimateCart([item(1, quantity)]), RangeError)
  const result = estimateCart([{ quantity: 99, price: { unit: 'card', amountMinor: Number.MAX_SAFE_INTEGER } }])
  assert.equal(result.complete, false)
})

// ---- multi-spec helpers (A2 选规格) ----

const multiSpecGoods = () => ({
  id: 16,
  storeName: '土豆炒肉',
  productAttr: [
    { attrName: '份量', attrValue: [{ attr: '1人' }, { attr: '3人' }] },
    { attrName: '口味', attrValue: [{ attr: '微辣' }, { attr: '特辣' }] },
  ],
  productValue: {
    '1人,微辣': { sku: '1人,微辣', unique: 'u-a', price: '0.03', stock: 996 },
    '1人,特辣': { sku: '1人,特辣', unique: 'u-b', price: '0.04', stock: 666 },
    '3人,特辣': { sku: '3人,特辣', unique: 'u-c', price: '0.01', stock: 775 },
  },
})

test('specOptionsOf returns attribute rows and null for single-SKU goods', () => {
  const options = specOptionsOf(multiSpecGoods())
  assert.deepEqual(options, [
    { name: '份量', values: ['1人', '3人'] },
    { name: '口味', values: ['微辣', '特辣'] },
  ])
  // 单值属性也如实返回结构；单SKU商品由 requiresSpec 走数量控制，不会进选规格。
  assert.deepEqual(specOptionsOf({ id: 1, productAttr: [{ attrName: '规格', attrValue: [{ attr: '默认' }] }], productValue: { '默认': { unique: 'u' } } }),
    [{ name: '规格', values: ['默认'] }])
  assert.equal(specOptionsOf({ id: 1, productAttr: [{ attrName: '份量', attrValue: [] }], productValue: {} }), null)
  assert.equal(specOptionsOf(null), null)
  assert.ok(singleSku(multiSpecGoods()) === null)
})

test('matchSku mirrors the legacy order-then-sorted key lookup', () => {
  const goods = multiSpecGoods()
  assert.equal(matchSku(goods, ['1人', '微辣']).sku, '1人,微辣')
  assert.equal(matchSku(goods, ['3人', '特辣']).sku, '3人,特辣')
  // sorted fallback: user picks in reverse order, key stored in sorted order
  assert.equal(matchSku(goods, ['特辣', '1人']).unique, 'u-b')
  // incomplete / unknown selections never resolve
  assert.equal(matchSku(goods, ['1人']), null)
  assert.equal(matchSku(goods, ['1人', '不辣']), null)
  assert.equal(matchSku(goods, []), null)
  assert.equal(matchSku(goods, null), null)
})

test('skuEstimate prices a selected multi-spec SKU in integer fen', () => {
  const goods = multiSpecGoods()
  assert.deepEqual(skuEstimate(matchSku(goods, ['1人', '微辣'])), { unit: 'yuan', amountMinor: 3 })
  assert.deepEqual(skuEstimate(matchSku(goods, ['1人', '特辣'])), { unit: 'yuan', amountMinor: 4 })
  assert.equal(skuEstimate(null), null)
  assert.equal(skuEstimate({ price: 'abc' }), null)
})
