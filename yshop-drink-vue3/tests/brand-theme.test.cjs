const { test } = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const vm = require('node:vm')
const ts = require('typescript')

function loadNormalizeBrandTheme() {
  const filename = path.join(__dirname, '../src/store/modules/app.ts')
  const source = fs.readFileSync(filename, 'utf8').replace(
    'import.meta.env.VITE_APP_TITLE',
    "'上水RIVER · 运营后台'"
  )
  const code = ts.transpileModule(source, {
    compilerOptions: {
      target: ts.ScriptTarget.ES2020,
      module: ts.ModuleKind.CommonJS
    }
  }).outputText

  const fakeRequire = (specifier) => {
    if (specifier === 'pinia') {
      return { defineStore: () => () => ({}) }
    }
    if (specifier === '../index') {
      return { store: {} }
    }
    if (specifier === '@/utils') {
      return { setCssVar() {}, humpToUnderline: (value) => value }
    }
    if (specifier === 'element-plus') {
      return { ElMessage: { warning() {} } }
    }
    if (specifier === '@/hooks/web/useCache') {
      return {
        CACHE_KEY: { THEME: 'theme', LAYOUT: 'layout', IS_DARK: 'isDark' },
        useCache: () => ({ wsCache: { get() {}, set() {} } })
      }
    }
    return {}
  }

  const context = vm.createContext({ exports: {}, require: fakeRequire })
  vm.runInContext(code, context)
  return context.exports.normalizeBrandTheme
}

const normalizeBrandTheme = loadNormalizeBrandTheme()

test('legacy default theme values migrate to River colors without mutating cached data', () => {
  const cachedTheme = {
    elColorPrimary: '#409eff',
    leftMenuBorderColor: 'inherit',
    leftMenuBgColor: '#001529',
    leftMenuTextColor: '#bfcbd9',
    logoBorderColor: 'inherit',
    topHeaderBgColor: '#fff',
    topHeaderTextColor: 'inherit'
  }

  const theme = normalizeBrandTheme(cachedTheme)

  assert.equal(theme.elColorPrimary, '#4B101E')
  assert.equal(theme.leftMenuBorderColor, 'rgba(241, 217, 154, 0.16)')
  assert.equal(theme.leftMenuBgColor, '#2A0B13')
  assert.equal(theme.leftMenuTextColor, '#F1D99A')
  assert.equal(theme.logoBorderColor, 'rgba(241, 217, 154, 0.16)')
  assert.equal(theme.topHeaderBgColor, '#FFFDF8')
  assert.equal(theme.topHeaderTextColor, '#4B101E')
  assert.equal(theme.topToolBorderColor, '#E5DCCF')
  assert.equal(cachedTheme.elColorPrimary, '#409eff')
})

test('custom cached theme values survive while missing values receive brand defaults', () => {
  const theme = normalizeBrandTheme({
    elColorPrimary: '#684052',
    leftMenuBorderColor: '#ff00aa',
    leftMenuBgColor: '#201018',
    logoBorderColor: '#00bb88',
    topHeaderBgColor: '#faf7f2'
  })

  assert.equal(theme.elColorPrimary, '#684052')
  assert.equal(theme.leftMenuBorderColor, '#ff00aa')
  assert.equal(theme.leftMenuBgColor, '#201018')
  assert.equal(theme.logoBorderColor, '#00bb88')
  assert.equal(theme.topHeaderBgColor, '#faf7f2')
  assert.equal(theme.leftMenuTextColor, '#F1D99A')
  assert.equal(theme.topHeaderTextColor, '#4B101E')
})
