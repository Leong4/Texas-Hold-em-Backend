import assert from 'node:assert/strict'
import test from 'node:test'

import {
  errorMessage,
  formatFen,
  formatTenths,
  formatTimestamp,
} from '../utils/bar-format.js'

test('bar formatters preserve zero and show an em dash for absent values', () => {
  assert.equal(formatFen(null), '—')
  assert.equal(formatFen(0), '¥0.00')
  assert.equal(formatFen(12345), '¥123.45')
  assert.equal(formatTenths(undefined), '—')
  assert.equal(formatTenths(0), '0张')
  assert.equal(formatTenths(15), '1.5张')
  assert.match(formatTimestamp(0), /^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}$/)
  assert.equal(errorMessage(null), '—')
  assert.equal(errorMessage({ kind: 'auth', code: 401 }), '请先登录后查看会员数据')
})

test('bar request checks body.code and keeps public token forwarding explicit', async () => {
  let token = ''
  let response = { statusCode: 200, data: { code: 0, data: [{ id: 7, name: 'Test' }] } }
  const calls = []
  const removed = []

  globalThis.uni = {
    getStorageSync(key) {
      return key === 'accessToken' ? token : null
    },
    removeStorageSync(key) {
      removed.push(key)
    },
    request(options) {
      calls.push(options)
      queueMicrotask(() => options.success(response))
      return { abort() {} }
    },
  }

  const api = await import('../api/bar.js')
  const shops = await api.getShops()
  assert.deepEqual(shops, [{ id: 7, name: 'Test' }])
  assert.equal(calls.at(-1).url.endsWith('/app-api/bar/shops'), true)
  assert.equal(calls.at(-1).header.Authorization, undefined)

  token = 'secret-token'
  await api.getRankCenter(7)
  assert.equal(calls.at(-1).header.Authorization, 'Bearer secret-token')

  response = { statusCode: 200, data: { code: 401, msg: 'expired' } }
  await assert.rejects(api.getRankCenter(7), error => {
    assert.equal(error.kind, 'auth')
    assert.equal(error.code, 401)
    assert.equal(error.message.includes('secret-token'), false)
    return true
  })
  assert.deepEqual(removed, ['accessToken', 'userinfo'])
})

test('bar request rejects non-2xx responses even when body.code is zero', async () => {
  let response = { statusCode: 503, data: { code: 0, data: { stale: true } } }
  globalThis.uni = {
    getStorageSync() {
      return ''
    },
    request(options) {
      queueMicrotask(() => options.success(response))
    },
  }

  const api = await import('../api/bar.js')
  await assert.rejects(api.getShops(), error => {
    assert.equal(error.kind, 'http')
    assert.equal(error.statusCode, 503)
    assert.equal(error.code, null)
    return true
  })
})

test('bar request rejects null, missing, blank, and non-numeric body codes', async () => {
  let body = {}
  globalThis.uni = {
    getStorageSync() {
      return ''
    },
    request(options) {
      queueMicrotask(() => options.success({ statusCode: 200, data: body }))
    },
  }

  const api = await import('../api/bar.js')
  for (const nextBody of [{}, { code: null }, { code: '' }, { code: false }, { code: 'NaN' }]) {
    body = nextBody
    await assert.rejects(api.getShops(), error => {
      assert.equal(error.kind, 'protocol')
      assert.equal(error.code, null)
      return true
    })
  }
})

test('private body 401 is surfaced as an auth error', async () => {
  globalThis.uni = {
    getStorageSync() {
      return 'existing-token'
    },
    request(options) {
      queueMicrotask(() => options.success({ statusCode: 200, data: { code: 401, msg: 'expired' } }))
    },
  }

  const api = await import('../api/bar.js')
  await assert.rejects(api.getWallet(7), error => {
    assert.equal(error.kind, 'auth')
    assert.equal(error.code, 401)
    assert.equal(error.message, '请先登录后查看会员数据')
    return true
  })
})

test('private bar helpers refuse to call uni.request without the existing cookie token', async () => {
  let requests = 0
  globalThis.uni = {
    getStorageSync() {
      return ''
    },
    request() {
      requests += 1
    },
  }

  const api = await import('../api/bar.js')
  await assert.rejects(api.getWallet(7), error => error.code === 401 && error.kind === 'auth')
  assert.equal(requests, 0)
})

test('late bar responses cannot clear or publish data into a replacement session', async () => {
  let token = 'session-a'
  const removed = []
  const requests = []
  globalThis.uni = {
    getStorageSync(key) { return key === 'accessToken' ? token : null },
    removeStorageSync(key) { removed.push(key) },
    request(options) { requests.push(options) },
  }
  const api = await import('../api/bar.js')

  const lateAuth = api.getWallet(7)
  token = 'session-b'
  requests.at(-1).success({ statusCode: 401, data: { code: 401, msg: 'expired' } })
  await assert.rejects(lateAuth, error => error.kind === 'stale-session')
  assert.equal(token, 'session-b')
  assert.deepEqual(removed, [])

  token = 'session-c'
  const lateSuccess = api.getWallet(7)
  token = 'session-d'
  requests.at(-1).success({ statusCode: 200, data: { code: 0, data: { owner: 'old-session' } } })
  await assert.rejects(lateSuccess, error => error.kind === 'stale-session')
  assert.equal(token, 'session-d')
  assert.deepEqual(removed, [])
})

test('ranking and journey helpers pass board, period, and pagination to the documented routes', async () => {
  const calls = []
  globalThis.uni = {
    getStorageSync() {
      return 'token'
    },
    request(options) {
      calls.push(options)
      queueMicrotask(() => options.success({ statusCode: 200, data: { code: 0, data: {} } }))
    },
  }

  const api = await import('../api/bar.js')
  await api.getRankings({ shopId: 7, board: 'card', period: 'total', pageNo: 2, pageSize: 20 })
  assert.equal(calls.at(-1).url.endsWith('/app-api/bar/rankings'), true)
  assert.deepEqual(calls.at(-1).data, {
    shopId: 7,
    board: 'card',
    period: 'total',
    pageNo: 2,
    pageSize: 20,
  })

  await api.getJourney(7, { pageNo: 2, pageSize: 5 })
  assert.equal(calls.at(-1).url.endsWith('/app-api/bar/journey/page'), true)
  assert.deepEqual(calls.at(-1).data, { shopId: 7, pageNo: 2, pageSize: 5 })
})

test('production bar client refuses the unconfigured upstream destination', async () => {
  const { spawnSync } = await import('node:child_process')
  const result = spawnSync(process.execPath, ['--input-type=module', '-e', `
    globalThis.uni={getStorageSync:()=> 'private-token',request:()=>{throw Error('must not send')}};
    const {getShops}=await import('./yshop-drink-uniapp-vue3/api/bar.js');
    try { await getShops(); process.exit(1) } catch(e) { if(e.kind!=='configuration') process.exit(2) }
  `], { cwd: new URL('../../', import.meta.url), env: { ...process.env, NODE_ENV: 'production' } })
  assert.equal(result.status, 0, result.stderr.toString())
})

test('warehouse coupons and menu reuse actual app routes and units',async()=>{
 const calls=[]
 globalThis.uni={getStorageSync:()=> 'fixture',request:options=>{calls.push(options);queueMicrotask(()=>options.success({statusCode:200,data:{code:0,data:[]}}))}}
 const api=await import('../api/bar.js')
 await api.getMyCoupons({page:2,pagesize:10,type:0});await api.getMenu(1001)
 assert.match(calls[0].url,/\/app-api\/coupon\/my$/)
 assert.deepEqual(calls[0].data,{page:2,pagesize:10,type:0})
 assert.match(calls[1].url,/\/app-api\/product\/products$/)
 assert.deepEqual(calls[1].data,{shopId:1001})
})
