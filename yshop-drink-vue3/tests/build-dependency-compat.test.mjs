import assert from 'node:assert/strict'
import { createRequire } from 'node:module'
import { runInNewContext } from 'node:vm'
import test from 'node:test'
import { ssrRenderAttrs } from 'vue/server-renderer'

const require = createRequire(import.meta.url)

test('SSR attribute rendering drops a carriage return in an attribute name', () => {
  assert.equal(ssrRenderAttrs({ 'data\rinvalid': 'inert' }), '')
  assert.equal(ssrRenderAttrs({ title: '中文 & "quote"' }), ' title="中文 &amp; &quot;quote&quot;"')
})

test('actual SVG icon baker retains style scoping with updated PostCSS', async () => {
  const iconRequire = createRequire(require.resolve('vite-plugin-svg-icons'))
  const SpriteSymbol = iconRequire('svg-baker/lib/symbol')
  const symbol = await SpriteSymbol.create({
    id: 'river-test', request: 'synthetic.svg',
    content: '<svg viewBox="0 0 8 8"><style>.mark { fill: #800020 }</style><path class="mark" d="M0 0h8v8H0z"/></svg>',
  })
  assert.equal(symbol.viewBox, '0 0 8 8')
  const svg = symbol.render()
  assert.match(svg, /<symbol[^>]*id="river-test"/)
  assert.match(svg, /#river-test \.mark/)
  assert.match(svg, /fill: #800020/)
  assert.match(svg, /class="mark"/)
})

test('legacy build SystemJS transform preserves a quoted module identifier and exports', () => {
  const legacyRequire = createRequire(require.resolve('@vitejs/plugin-legacy'))
  const babel = legacyRequire('@babel/core')
  const presetRequire = createRequire(legacyRequire.resolve('@babel/preset-env'))
  const systemPlugin = presetRequire('@babel/plugin-transform-modules-systemjs')
  const dependency = './fixture"name.js'
  const source = `import { value } from ${JSON.stringify(dependency)}; export const result = value + 1`
  const { code } = babel.transformSync(source, {
    babelrc: false, configFile: false, plugins: [systemPlugin],
  })
  const exported = {}
  const sandbox = { System: { register(dependencies, declare) {
    assert.deepEqual(Array.from(dependencies), [dependency])
    const module = declare((name, value) => { exported[name] = value })
    module.setters[0]({ value: 2 })
    module.execute()
  } } }
  runInNewContext(code, sandbox, { timeout: 1000 })
  assert.equal(exported.result, 3)
})
