import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { riverTheme } from '../config/brand-theme.js'

test('native window and every enabled page pre-render with the same dark brand surface', () => {
  const pages = JSON.parse(readFileSync(new URL('../pages.json', import.meta.url), 'utf8'))
  const styles = [pages.globalStyle, ...pages.pages.map(page => page.style), ...pages.subPackages.flatMap(pack => pack.pages.map(page => page.style))]
  for (const style of styles) {
    for (const key of ['backgroundColor', 'backgroundColorTop', 'backgroundColorBottom', 'navigationBarBackgroundColor']) {
      assert.equal(style[key], riverTheme.colors.ink, key)
    }
    assert.equal(style.navigationBarTextStyle, 'white')
  }
  const globalStyle = readFileSync(new URL('../static/style/app.scss', import.meta.url), 'utf8')
  const nativePageStyle = globalStyle.match(/\bpage\s*\{([^}]+)\}/)[1]
  assert.match(nativePageStyle, new RegExp(`background-color:\\s*${riverTheme.colors.ink}`))
})
