import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { runInNewContext } from 'node:vm'
import test from 'node:test'

function loadGoodsInfo() {
  const source = readFileSync(new URL('../components/bar/BarMenu.vue', import.meta.url), 'utf8')
  const script = source.match(/<script setup>([\s\S]*?)<\/script>/)?.[1]
  assert.ok(script, 'BarMenu script setup is present')
  const plainSummary = script.match(/function plainSummary\(value\)\s*\{[\s\S]*?\n\}/)?.[0]
  const goodsInfo = script.match(/function goodsInfo\(goods\)\s*\{[\s\S]*?\n\}/)?.[0]
  assert.ok(plainSummary, 'plainSummary is defined in BarMenu')
  assert.ok(goodsInfo, 'goodsInfo is defined in BarMenu')

  const context = {}
  runInNewContext(`${plainSummary}\n${goodsInfo}\nglobalThis.goodsInfo = goodsInfo`, context)
  return context.goodsInfo
}

const goodsInfo = loadGoodsInfo()

test('goodsInfo renders backend paragraph markup as plain text', () => {
  assert.equal(goodsInfo({ storeInfo: '<p>11</p>' }), '11')
})

test('goodsInfo preserves paragraph and explicit line breaks', () => {
  assert.equal(goodsInfo({ storeInfo: '<p>第一段</p><p>第二段<br>第三行</p>' }), '第一段\n第二段\n第三行')
  assert.equal(goodsInfo({ storeInfo: '第一行<br><br>第二行' }), '第一行\n\n第二行')
})

test('goodsInfo decodes common named and numeric HTML entities', () => {
  assert.equal(goodsInfo({ description: '<p>A&amp;B&nbsp;&lt;3 &#39;ok&#39; &#x1F37A;</p>' }), "A&B <3 'ok' 🍺")
})

test('goodsInfo keeps ordinary text and falls back from empty markup to unit or dash', () => {
  assert.equal(goodsInfo({ storeInfo: '柑橘香，收口清爽' }), '柑橘香，收口清爽')
  assert.equal(goodsInfo({ storeInfo: '<p></p>', description: '<strong>备用摘要</strong>', unitName: '罐' }), '备用摘要')
  assert.equal(goodsInfo({ storeInfo: '<p><br></p>', description: '  ', unitName: '罐' }), '罐')
  assert.equal(goodsInfo({ storeInfo: '<p></p>', unitName: '  ' }), '—')
})
