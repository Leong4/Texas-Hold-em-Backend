import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import test from 'node:test'

async function loadTransport() {
  const source = await readFile(new URL('../api/uni-request-transport.js', import.meta.url), 'utf8')
  const encoded = Buffer.from(source, 'utf8').toString('base64')
  return import(`data:text/javascript;base64,${encoded}`)
}

async function withUni(value, callback) {
  const previous = globalThis.uni
  globalThis.uni = value
  try {
    return await callback()
  } finally {
    if (previous === undefined) delete globalThis.uni
    else globalThis.uni = previous
  }
}

test('uni transport passes callback response and preserves the RequestTask options', async () => {
  const { requestWithUni } = await loadTransport()
  const response = { statusCode: 200, data: { code: 0 } }
  let requestOptions

  await withUni({
    request(options) {
      requestOptions = options
      options.success(response)
      return { abort() {} }
    },
  }, async () => {
    const result = await requestWithUni({ url: 'https://api.example.test/app-api/ping', method: 'GET' })
    assert.equal(result, response)
    assert.equal(requestOptions.url, 'https://api.example.test/app-api/ping')
    assert.equal(requestOptions.method, 'GET')
    assert.equal(typeof requestOptions.success, 'function')
    assert.equal(typeof requestOptions.fail, 'function')
  })
})

test('uni transport rejects callback failures and synchronous adapter exceptions', async () => {
  const { requestWithUni } = await loadTransport()
  const callbackError = { errMsg: 'network unavailable' }
  await withUni({ request(options) { options.fail(callbackError) } }, async () => {
    await assert.rejects(requestWithUni({ url: '/offline' }), error => error === callbackError)
  })

  const thrown = new Error('adapter exception')
  await withUni({ request() { throw thrown } }, async () => {
    await assert.rejects(requestWithUni({ url: '/throws' }), error => error === thrown)
  })
})

test('uni transport settles once when callbacks and a Promise adapter both respond', async () => {
  const { requestWithUni } = await loadTransport()
  const callbackResponse = { statusCode: 200, data: 'callback-first' }
  const promiseResponse = { statusCode: 200, data: 'promise-later' }

  await withUni({
    request(options) {
      options.success(callbackResponse)
      return Promise.resolve(promiseResponse)
    },
  }, async () => {
    assert.equal(await requestWithUni({ url: '/callback-first' }), callbackResponse)
  })

  let promiseFirstOptions
  await withUni({
    request(options) {
      promiseFirstOptions = options
      return Promise.resolve(promiseResponse)
    },
  }, async () => {
    const pending = requestWithUni({ url: '/promise-first' })
    assert.equal(await pending, promiseResponse)
    promiseFirstOptions.success(callbackResponse)
    assert.equal(await pending, promiseResponse)
  })
})

test('request URL joining preserves base path and leaves absolute request URLs intact', async () => {
  const { buildRequestUrl } = await loadTransport()
  assert.equal(
    buildRequestUrl('https://api.example.test/app-api/', '/member/profile'),
    'https://api.example.test/app-api/member/profile',
  )
  assert.equal(
    buildRequestUrl('https://api.example.test/app-api', 'member/profile'),
    'https://api.example.test/app-api/member/profile',
  )
  assert.equal(
    buildRequestUrl('https://api.example.test/app-api', 'https://upload.example.test/file'),
    'https://upload.example.test/file',
  )
})
