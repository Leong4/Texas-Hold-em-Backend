import test from 'node:test'
import assert from 'node:assert/strict'
import { riverTheme, resolveBrandTheme, brandStyle } from '../config/brand-theme.js'

test('customer themes merge nested component overrides without changing shared defaults', () => {
  const original = structuredClone(riverTheme)
  const custom = { name: '客户样例', colors: { accent: '#123456' }, components: { table: { textureOpacity: 0 } } }
  const resolved = resolveBrandTheme(custom)
  assert.equal(resolved.colors.accent, '#123456')
  assert.equal(resolved.colors.gold, riverTheme.colors.gold)
  assert.equal(resolved.components.table.seatRadius, '10px')
  assert.equal(brandStyle(resolved)['--brand-texture-opacity'], 0)
  resolved.assets.logo = '/another.png'
  resolved.components.table.seatRadius = '4px'
  assert.deepEqual(riverTheme, original)
  assert.deepEqual(custom, { name: '客户样例', colors: { accent: '#123456' }, components: { table: { textureOpacity: 0 } } })
})

test('decoration can be disabled and malformed opacity cannot hide business content', () => {
  assert.equal(resolveBrandTheme({ assets: { felt: '' } }).assets.felt, '')
  for (const [value, expected] of [[-1,0],[2,1],['bad',0],[0.35,0.35]]) {
    assert.equal(brandStyle({ components: { table: { textureOpacity: value } } })['--brand-texture-opacity'], expected)
  }
  assert.deepEqual(resolveBrandTheme(null), riverTheme)
  assert.equal(brandStyle({ colors: { feltLine: '#abcdef' } })['--felt-line'], '#abcdef')
})

test('one customer hero override reaches both platforms unless H5 is explicitly supplied', () => {
  assert.equal(resolveBrandTheme({ assets: { hero: '/client.jpg' } }).assets.heroH5, '/client.jpg')
  assert.equal(resolveBrandTheme({ assets: { hero: '/client.jpg', heroH5: '/client-hd.png' } }).assets.heroH5, '/client-hd.png')
})
