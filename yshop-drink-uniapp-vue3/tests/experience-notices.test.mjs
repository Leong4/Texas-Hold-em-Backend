import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import test from 'node:test'
import { compileScript, parse } from '@vue/compiler-sfc'
import { createSSRApp } from 'vue'
import * as Vue from 'vue'
import { renderToString } from '@vue/server-renderer'
import * as brand from '../config/brand-theme.js'
import * as format from '../utils/bar-format.js'
import * as seats from '../utils/table-seats.js'
import * as identity from '../utils/identity.js'

async function renderExperience(props) {
  const source = await readFile(new URL('../components/bar/BarExperience.vue', import.meta.url), 'utf8')
  const descriptor = parse(source).descriptor
  const modules = {
    vue: Vue,
    '../../utils/bar-format.js': format,
    '../../utils/table-seats.js': seats,
    '../../utils/identity.js': identity,
    '../../config/brand-theme.js': brand,
    './BarMenu.vue': { default: { render: () => null } },
    './BarStaffEntry.vue': { default: { render: () => null } },
    './BarTables.vue': { default: { render: () => null } },
  }
  let code = compileScript(descriptor, {
    id: 'experience-notice-test', inlineTemplate: true,
    templateOptions: { compilerOptions: { isCustomElement: tag => ['view', 'text', 'image'].includes(tag) } },
  }).content
  code = code.replace(/^import\s+([\s\S]*?)\s+from\s+(['"])([^'"]+)\2\s*;?\s*$/gm,
    (_statement, bindings, _quote, specifier) => {
      const clause = bindings.trim()
      return clause.startsWith('{')
        ? `const ${clause.replace(/\bas\b/g, ':')} = modules[${JSON.stringify(specifier)}]`
        : `const ${clause} = modules[${JSON.stringify(specifier)}].default`
    })
  code = code.replace(/^export default\s*/m, 'return ')
  const component = new Function('modules', code)(modules)
  return renderToString(createSSRApp(component, props))
}

test('home hides internal service failures while preserving unavailable data and the refresh action', async () => {
  const html = await renderExperience({
    page: 'home', data: {}, error: { kind: 'http', statusCode: 503, message: 'No real backend fallback; route is not mocked' },
  })
  assert.doesNotMatch(html, /No real backend|not mocked|重新加载/)
  assert.match(html, /刷新首页/)
  assert.match(html, /上水有约/)
  assert.doesNotMatch(html, /0 张桌|当前暂无进行中的赛季/)
})

test('home still explains an expired authenticated session', async () => {
  const html = await renderExperience({ page: 'home', data: { authRequired: true }, error: { kind: 'auth', code: 401 } })
  assert.match(html, /登录已失效，请重新登录/)
  assert.match(html, /去登录/)
})

test('data pages use a localized retry state without rendering internal server messages', async () => {
  const html = await renderExperience({ page: 'ranks', data: {}, error: { kind: 'http', statusCode: 503, message: 'private implementation error' } })
  assert.doesNotMatch(html, /private implementation error/)
  assert.match(html, /数据暂时无法加载，请稍后重试/)
  assert.match(html, /重新加载/)
})

test('unclassified errors never expose their diagnostic string in the customer page', async () => {
  for (const error of [new Error('No real backend fallback'), { message: 'private implementation error' },
    { msg: 'private implementation error' }, 'private implementation error',
    { kind: 'api', code: 1090000999, message: 'private implementation error' }]) {
    const html = await renderExperience({ page: 'ranks', data: {}, error })
    assert.doesNotMatch(html, /No real backend|private implementation/)
    assert.match(html, /数据暂时无法加载，请稍后重试/)
  }
})

test('classified customer business instructions remain actionable while technical details stay hidden', () => {
  assert.equal(format.errorMessage({ kind: 'api', code: 1090000307, message: 'internal ticket trace' }), '请先核验入场券后入座')
  assert.equal(format.errorMessage({ kind: 'api', code: 1090000999, message: '数据库错误 java.lang.IllegalStateException' }), '数据暂时无法加载，请稍后重试')
  assert.equal(format.errorMessage({ kind: 'auth', message: 'internal auth trace' }), '请先登录后查看会员数据')
  for (const message of ['订单处理失败 at co.example.Service.run(Service.java:42)', '连接失败: Connection refused', '中文内部诊断']) {
    assert.equal(format.errorMessage({ kind: 'api', code: 1090000999, message }), '数据暂时无法加载，请稍后重试')
  }
})
