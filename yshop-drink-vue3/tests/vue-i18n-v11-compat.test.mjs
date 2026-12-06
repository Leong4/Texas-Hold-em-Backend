import assert from 'node:assert/strict'
import test from 'node:test'
import { createSSRApp, h, version as vueVersion } from 'vue'
import { renderToString } from 'vue/server-renderer'
import { createI18n } from 'vue-i18n'

test('Vue I18n 11 keeps the app Composer locale and message contract', async () => {
  assert.equal(vueVersion, '3.5.44')

  const i18n = createI18n({
    legacy: false,
    locale: 'zh-CN',
    fallbackLocale: 'zh-CN',
    messages: {
      'zh-CN': { greeting: '你好' },
      en: { greeting: 'Hello' }
    },
    availableLocales: ['zh-CN', 'en'],
    sync: true,
    silentTranslationWarn: true,
    missingWarn: false,
    silentFallbackWarn: true
  })

  assert.equal(i18n.mode, 'composition')
  assert.equal(i18n.global.locale.value, 'zh-CN')
  assert.equal(i18n.global.t('greeting'), '你好')

  i18n.global.setLocaleMessage('en', { greeting: 'Hello from loaded locale' })
  i18n.global.locale.value = 'en'
  assert.equal(i18n.global.locale.value, 'en')
  assert.equal(i18n.global.t('greeting'), 'Hello from loaded locale')

  const app = createSSRApp({ render: function () { return h('p', this.$t('greeting')) } })
  app.use(i18n)
  assert.equal(await renderToString(app), '<p>Hello from loaded locale</p>')
})
