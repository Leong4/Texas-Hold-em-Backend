import assert from 'node:assert/strict'
import test from 'node:test'

const ok = data => ({ statusCode: 200, data: { code: 0, data } })

function harness(respond) {
  const calls = []
  globalThis.uni = {
    getStorageSync() {
      return 'dealer-token'
    },
    setStorageSync() {},
    request(options) {
      calls.push(options)
      queueMicrotask(() => respond(options))
    },
  }
  return calls
}

test('dealer endpoints hit the documented /bar/dealer routes with auth and exact bodies', async () => {
  const calls = harness(options => options.success(ok(true)))
  const api = await import('../api/bar.js')

  await api.claimDealerDuty({ shopId: 1001, token: 'R2.1001.7.' + 'b'.repeat(64) })
  let last = calls.at(-1)
  assert.equal(last.url.endsWith('/app-api/bar/dealer/duty/claim'), true)
  assert.equal(last.method, 'POST')
  assert.deepEqual(last.data, { shopId: 1001, token: 'R2.1001.7.' + 'b'.repeat(64) })
  assert.equal(last.header.Authorization, 'Bearer dealer-token')

  await api.releaseDealerDuty()
  assert.equal(calls.at(-1).url.endsWith('/app-api/bar/dealer/duty/release'), true)
  assert.equal(calls.at(-1).method, 'POST')

  await api.getDealerDuty()
  last = calls.at(-1)
  assert.equal(last.url.endsWith('/app-api/bar/dealer/duty/current'), true)
  assert.equal(last.method, 'GET')

  await api.startDealerRound({ tableId: 7 })
  last = calls.at(-1)
  assert.equal(last.url.endsWith('/app-api/bar/dealer/round/start'), true)
  assert.deepEqual(last.data, { tableId: 7 }, 'formatCode 为空时不传，由后端按默认赛制兜底')

  await api.startDealerRound({ tableId: 7, formatCode: '  SWISS  ' })
  assert.deepEqual(calls.at(-1).data, { tableId: 7, formatCode: 'SWISS' })

  await api.getDealerRoundCurrent(7)
  last = calls.at(-1)
  assert.equal(last.url.endsWith('/app-api/bar/dealer/round/current'), true)
  assert.equal(last.method, 'GET')
  assert.deepEqual(last.data, { tableId: 7 })

  await api.kickDealerSeat({ tournamentId: 901, userId: 3 })
  last = calls.at(-1)
  assert.equal(last.url.endsWith('/app-api/bar/dealer/seat/kick'), true)
  assert.deepEqual(last.data, { tournamentId: 901, userId: 3 })

  const ranks = [{ userId: 1, rank: 1 }, { userId: 2, rank: 2 }, { userId: 3, rank: 3 }]
  await api.settleDealerRound({ tournamentId: 901, ranks })
  last = calls.at(-1)
  assert.equal(last.url.endsWith('/app-api/bar/dealer/round/settle'), true)
  assert.deepEqual(last.data, { tournamentId: 901, ranks })

  await api.getDealerFormats(1001)
  last = calls.at(-1)
  assert.equal(last.url.endsWith('/app-api/bar/dealer/formats'), true)
  assert.deepEqual(last.data, { shopId: 1001 })
})

test('settle code 510 reaches callers as a BarApiError with the numeric pending code', async () => {
  harness(options => options.success({
    statusCode: 200,
    data: { code: 1090000510, msg: '工作人员本人出现在名次中，已提交店长审批，请等待处理' },
  }))
  const api = await import('../api/bar.js')
  await assert.rejects(
    api.settleDealerRound({ tournamentId: 901, ranks: [{ userId: 1, rank: 1 }] }),
    error => {
      assert.equal(error.name, 'BarApiError')
      assert.equal(Number(error.code), 1090000510)
      assert.equal(error.kind, 'api')
      return true
    },
  )
})

test('a not-yet-live formats endpoint surfaces as an ordinary http error for graceful fallback', async () => {
  harness(options => options.success({ statusCode: 404, data: null }))
  const api = await import('../api/bar.js')
  await assert.rejects(api.getDealerFormats(1001), error => {
    assert.equal(error.kind, 'http')
    assert.equal(error.statusCode, 404)
    return true
  })
})
