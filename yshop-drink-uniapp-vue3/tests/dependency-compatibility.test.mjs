import assert from 'node:assert/strict'
import { createRequire } from 'node:module'
import { pathToFileURL } from 'node:url'
import test from 'node:test'
import { execFileSync } from 'node:child_process'
import { copyFileSync, mkdirSync, mkdtempSync, rmSync, symlinkSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { dirname, join, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const require = createRequire(import.meta.url)

test('Vue runtime and server renderer retain Chinese text and escaping', async () => {
  const { createSSRApp, h } = require('vue')
  const { renderToString } = require('@vue/server-renderer')
  const html = await renderToString(createSSRApp({
    render: () => h('div', { title: '中文 & "safe"' }, '<b>literal</b>'),
  }))
  assert.equal(html, '<div title="中文 &amp; &quot;safe&quot;">&lt;b&gt;literal&lt;/b&gt;</div>')
})

test('project i18n preserves named and list escaping', async () => {
  const resolved = require.resolve('vue-i18n/dist/vue-i18n.esm-bundler.js')
  const { createI18n } = await import(pathToFileURL(resolved))
  const i18n = createI18n({ legacy: false, locale: 'zh', escapeParameter: true,
    messages: { zh: { named: '你好 {name}', mixed: '{0} {name}' } },
  })
  assert.equal(i18n.global.t('named', { name: '上水' }), '你好 上水')
  const named = { name: '<b>literal</b>' }
  assert.equal(i18n.global.t('mixed', ['中文'], { named }), '中文 &lt;b&gt;literal&lt;&#x2F;b&gt;')
  assert.deepEqual(named, { name: '<b>literal</b>' })
})

test('patched ZIP and JPEG readers retain a small synthetic round trip', () => {
  const AdmZip = require('adm-zip')
  const zip = new AdmZip()
  zip.addFile('资料/hello.txt', Buffer.from('上水RIVER'))
  const read = new AdmZip(zip.toBuffer())
  assert.equal(read.readAsText('资料/hello.txt'), '上水RIVER')
  const jpeg = require('jpeg-js')
  const pixels = Buffer.from([255, 0, 0, 255, 0, 255, 0, 255, 0, 0, 255, 255, 255, 255, 255, 255])
  const decoded = jpeg.decode(jpeg.encode({ data: pixels, width: 2, height: 2 }, 90).data)
  assert.equal(decoded.width, 2)
  assert.equal(decoded.height, 2)
  assert.equal(decoded.data.length, 16)
})

test('real WeChat compiler preserves project i18n imports through platform aliases', { timeout: 100_000 }, () => {
  const client = resolve(dirname(fileURLToPath(import.meta.url)), '..')
  const fixture = mkdtempSync(join(tmpdir(), 'river-i18n-compiler-'))
  try {
    symlinkSync(join(client, 'node_modules'), join(fixture, 'node_modules'), 'dir')
    copyFileSync(join(client, 'package.json'), join(fixture, 'package.json'))
    copyFileSync(join(client, 'vite.config.js'), join(fixture, 'vite.config.js'))
    writeFileSync(join(fixture, 'manifest.json'), JSON.stringify({
      name: 'Local dependency fixture', appid: '__UNI__LOCAL_ONLY',
      versionName: '0.0.0', versionCode: 1,
      'mp-weixin': { appid: 'touristappid', usingComponents: true },
    }))
    writeFileSync(join(fixture, 'pages.json'), JSON.stringify({
      pages: [{ path: 'pages/index/index' }],
    }))
    writeFileSync(join(fixture, 'App.vue'), '<script>export default {}</script>')
    writeFileSync(join(fixture, 'main.js'), `
      import { createSSRApp } from 'vue'
      import App from './App.vue'
      import { createI18n } from 'vue-i18n'
      export function createApp() {
        const app = createSSRApp(App)
        app.use(createI18n({ legacy: false, locale: 'zh', messages: { zh: { greeting: '你好 {name}' } } }))
        return { app }
      }
    `)
    mkdirSync(join(fixture, 'pages/index'), { recursive: true })
    writeFileSync(join(fixture, 'pages/index/index.vue'), `
      <template><view>{{ t('greeting', {name: '上水'}) }}</view></template>
      <script setup>import {useI18n} from 'vue-i18n'; const {t} = useI18n()</script>
    `)
    const output = execFileSync(process.execPath, [
      join(client, 'node_modules/@dcloudio/vite-plugin-uni/bin/uni.js'), 'build', '-p', 'mp-weixin',
    ], {
      cwd: fixture, encoding: 'utf8', timeout: 90_000, maxBuffer: 2 * 1024 * 1024,
      // No caller API, credentials, dotenv files or real app initialization.
      env: {
        HOME: fixture, PATH: `${dirname(process.execPath)}:/usr/bin:/bin`,
        LANG: 'en_US.UTF-8', NODE_ENV: 'production', UNI_INPUT_DIR: fixture,
      },
    })
    assert.match(output, /Build complete/)
  } finally {
    rmSync(fixture, { recursive: true, force: true })
  }
})
