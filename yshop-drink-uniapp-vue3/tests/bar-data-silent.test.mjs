import assert from 'node:assert/strict'
import test from 'node:test'

const flush = () => new Promise(resolve => setImmediate(resolve))

const SHOPS_OK = { statusCode: 200, data: { code: 0, data: [{ id: 7, name: '旗舰馆' }] } }
const rankingsOk = value => ({ statusCode: 200, data: { code: 0, data: { list: [{ userId: 1, rank: 1, nickname: '甲', value }], total: 1 } } })

function uniForRanks({ holdShopsWhen = null, shopsFailWhen = null } = {}) {
  let rankingsCount = 0
  globalThis.uni = {
    getStorageSync(key) {
      return key === 'accessToken' ? 'token' : null
    },
    setStorageSync() {},
    request(options) {
      if (options.url.endsWith('/shops')) {
        if (holdShopsWhen && holdShopsWhen()) return
        if (shopsFailWhen && shopsFailWhen()) {
          queueMicrotask(() => options.success({ statusCode: 503, data: { code: 0, data: null } }))
          return
        }
        queueMicrotask(() => options.success(SHOPS_OK))
        return
      }
      if (options.url.endsWith('/rankings')) {
        const value = ++rankingsCount
        queueMicrotask(() => options.success(rankingsOk(value)))
      }
    },
  }
}

test('silent rankings refresh keeps previous data visible and never flips loading', async () => {
  let holdNext = false
  let heldShops = null
  uniForRanks({
    holdShopsWhen: () => {
      if (!holdNext) return false
      holdNext = false
      return true
    },
  })
  // The hold flag must gate the synchronous /shops request inside refresh().
  const baseRequest = globalThis.uni.request
  globalThis.uni.request = options => {
    if (holdNext) {
      holdNext = false
      heldShops = options
      return
    }
    baseRequest(options)
  }

  const { useBarData } = await import('../composables/useBarData.js')
  const ctx = useBarData('ranks')

  await ctx.refresh()
  assert.equal(ctx.data.value.rankings.list[0].value, 1)
  assert.equal(ctx.loading.value, false)
  const before = ctx.data.value.rankings

  holdNext = true
  const inFlight = ctx.refresh({ silent: true })
  await flush()
  assert.equal(ctx.loading.value, false, '静默轮询不得把页面打进 loading 态')
  assert.equal(ctx.data.value.rankings, before, '旧榜单必须保留到新数据到达')

  heldShops.success(SHOPS_OK)
  await inFlight
  assert.equal(ctx.data.value.rankings.list[0].value, 2)
  assert.equal(ctx.loading.value, false)
})

test('a failed silent refresh surfaces the error without wiping the shown rankings', async () => {
  let failing = false
  uniForRanks({ shopsFailWhen: () => failing })
  const { useBarData } = await import('../composables/useBarData.js')
  const ctx = useBarData('ranks')

  await ctx.refresh()
  assert.equal(ctx.data.value.rankings.list[0].value, 1)
  const before = ctx.data.value.rankings

  failing = true
  await ctx.refresh({ silent: true })
  assert.equal(ctx.data.value.rankings, before, '轮询失败不得清空榜单')
  assert.equal(ctx.error.value && ctx.error.value.kind, 'http')

  failing = false
  await ctx.refresh({ silent: true })
  assert.equal(ctx.data.value.rankings.list[0].value, 2)
  assert.equal(ctx.error.value, null, '静默刷新恢复后清掉滞留错误')
})

test('plain refresh keeps its wipe-and-loading behavior for existing callers', async () => {
  let holdNext = false
  let heldShops = null
  uniForRanks()
  const baseRequest = globalThis.uni.request
  globalThis.uni.request = options => {
    if (holdNext) {
      holdNext = false
      heldShops = options
      return
    }
    baseRequest(options)
  }
  const { useBarData } = await import('../composables/useBarData.js')
  const ctx = useBarData('ranks')

  holdNext = true
  const inFlight = ctx.refresh()
  await flush()
  assert.equal(ctx.loading.value, true)
  assert.equal(ctx.data.value.rankings, null, '普通刷新依旧先清空旧数据')
  heldShops.success(SHOPS_OK)
  await inFlight
  assert.equal(ctx.loading.value, false)
  assert.equal(ctx.data.value.rankings.list[0].value, 1)
})
