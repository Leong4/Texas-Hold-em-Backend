import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import test from 'node:test'

test('WeChat login button declares a dark text override for the gold background', async () => {
  const source = await readFile(new URL('../pages-user/login/login.vue', import.meta.url), 'utf8')
  const button = source.match(/<button[^>]*class="login-page__wechat-btn"[^>]*>([\s\S]*?)<\/button>/)
  assert.ok(button, 'WeChat phone login button exists')
  const style = source.slice(source.indexOf('&__wechat-btn {'), source.indexOf('\n\t}', source.indexOf('&__wechat-btn {')))
  assert.match(style, /color:\s*var\(--ink,\s*#19090d\)\s*!important;/)
})

