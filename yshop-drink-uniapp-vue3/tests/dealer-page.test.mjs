import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import test from 'node:test'
import { compileScript, parse } from '@vue/compiler-sfc'
import * as Vue from 'vue'
import { parseScanEntry } from '../pages-bar/utils/scan-entry.js'
import * as dealerState from '../pages-bar/dealer/state.js'

const sourceUrl = new URL('../pages-bar/dealer/index.vue', import.meta.url)
const duty = { id: 11, shopId: 1001, tableId: 7, tableCode: 'D1', tableName: '河岸一号桌' }
const currentRound = {
  round: { tournamentId: 901, shopId: 1001, tableId: 7, status: 1, name: '夜赛' },
  players: [
    { userId: 31, nickname: '甲', seatNo: 1, status: 0 },
    { userId: 32, nickname: '乙', seatNo: 2, status: 0 },
    { userId: 33, nickname: '丙', seatNo: 3, status: 0 },
  ],
  table: { id: 7 },
  approvalState: 'NONE',
  revision: 'opaque-r1',
  approvalRanks: [],
}

async function loadDealerPage({ token = 'session-a', storage = new Map(), onDuty = duty, getDuty = async () => onDuty, claimError = null } = {}) {
  const lifecycle = {}
  const calls = { duty: 0, formats: [], round: [], claim: [], kick: [], release: 0 }
  const apiState = { roundCurrent: currentRound, formats: [{ formatCode: 'SWISS', formatName: '瑞士制' }], claimError }
  const session = { token }
  const uni = {
    getStorageSync: key => storage.get(key),
    setStorageSync: (key, value) => storage.set(key, value),
    removeStorageSync: key => storage.delete(key),
    navigateTo: options => { lifecycle.navigation = options },
    switchTab() {},
    showModal() {},
    scanCode() {},
  }
  globalThis.uni = uni
  const modules = {
    vue: Vue,
    '@dcloudio/uni-app': {
      onHide: callback => { lifecycle.onHide = callback },
      onShow: callback => { lifecycle.onShow = callback },
      onUnload: callback => { lifecycle.onUnload = callback },
    },
    '../../config/brand-theme.js': { riverTheme: {}, brandStyle: () => ({}) },
    '../../composables/useBrandNavigation.js': { useBrandNavigation() {} },
    '../../utils/cookie.js': { default: { get: key => key === 'accessToken' ? session.token : '' } },
    '../../utils/index.js': { rememberLoginRedirect: () => { lifecycle.rememberedLogin = true } },
    '../../utils/bar-format.js': { formatTimestamp: () => '—' },
    '../utils/scan-entry.js': { parseScanEntry },
    '../../config/index.js': { BAR_API_URL: 'https://bar.test/app-api' },
    '../../api/bar.js': {
      claimDealerDuty: async request => {
        calls.claim.push(request)
        if (apiState.claimError) throw apiState.claimError
        if (apiState.claim) return apiState.claim()
        return onDuty
      },
      getDealerDuty: async () => { calls.duty += 1; return getDuty() },
      getDealerFormats: async shopId => { calls.formats.push(shopId); return apiState.formats },
      getDealerRoundCurrent: async tableId => {
        calls.round.push(tableId)
        return apiState.getRound ? apiState.getRound(tableId) : apiState.roundCurrent
      },
      kickDealerSeat: async request => { calls.kick.push(request); return true },
      releaseDealerDuty: async () => { calls.release += 1; return true },
      settleDealerRound: async () => apiState.settle ? apiState.settle() : ({ playerCount: 3, totalPoints: 10 }),
      startDealerRound: async () => true,
    },
    './state.js': dealerState,
  }
  const descriptor = parse(await readFile(sourceUrl, 'utf8')).descriptor
  let script = compileScript(descriptor, { id: 'dealer-page-regression' }).content
  script = script.replace(/^import\s+([\s\S]*?)\s+from\s+(['"])([^'"]+)\2\s*;?\s*$/gm,
    (_statement, bindings, _quote, specifier) => {
      const clause = bindings.trim()
      if (clause.startsWith('{')) return `const ${clause} = modules[${JSON.stringify(specifier)}]`
      return `const ${clause} = modules[${JSON.stringify(specifier)}].default`
    })
  script = script.replace(/^export default\s*/m, 'return ')
  const component = new Function('modules', script)(modules)
  const bindings = component.setup({}, { expose() {} })
  return { bindings, calls, lifecycle, storage, apiState, session, uni }
}

test('on-duty reload restores formats for the active shop', async () => {
  const page = await loadDealerPage()
  page.bindings.visible.value = true
  await page.bindings.reload()
  assert.equal(page.calls.duty, 1)
  assert.deepEqual(page.calls.formats, [1001])
  assert.deepEqual(page.calls.round, [7])
})

test('successful settlement clears the local draft and reloads the server without a removed variable error', async () => {
  const page = await loadDealerPage()
  page.bindings.visible.value = true
  page.bindings.duty.value = duty
  page.bindings.applyRound(currentRound)
  page.bindings.pickedUserId.value = [31, 32, 33]
  page.apiState.roundCurrent = null
  await page.bindings.settle()
  assert.equal(page.bindings.message.value, '')
  assert.deepEqual(page.bindings.settleSummary.value, { playerCount: 3, totalPoints: 10 })
  assert.deepEqual(page.bindings.pickedUserId.value, [null, null, null])
  assert.equal(page.bindings.round.value, null)
  assert.deepEqual(page.calls.round, [7])
})

test('a late poll cannot restore a released duty round', async () => {
  const page = await loadDealerPage()
  page.bindings.visible.value = true
  page.bindings.duty.value = duty
  page.bindings.applyRound(currentRound)
  let resolveRound
  page.apiState.getRound = () => new Promise(resolve => { resolveRound = resolve })
  const pendingPoll = page.bindings.pollRound()
  await page.bindings.doRelease()
  resolveRound(currentRound)
  await pendingPoll
  assert.equal(page.bindings.duty.value, null)
  assert.equal(page.bindings.round.value, null)
  assert.equal(page.bindings.message.value, '已下岗')
})

test('a late poll cannot overwrite a newer manual reload for the same duty', async () => {
  const page = await loadDealerPage()
  page.bindings.visible.value = true
  page.bindings.duty.value = duty
  page.bindings.applyRound(currentRound)
  let resolveRound
  page.apiState.getRound = () => new Promise(resolve => { resolveRound = resolve })
  const pendingPoll = page.bindings.pollRound()
  page.apiState.getRound = null
  page.apiState.roundCurrent = { ...currentRound, approvalState: 'PENDING', revision: 'newer' }
  await page.bindings.reload()
  resolveRound(currentRound)
  await pendingPoll
  assert.equal(page.bindings.approvalState.value, 'PENDING')
  assert.equal(page.bindings.approvalRevision.value, 'newer')
})

test('a poll started before settlement cannot revive the ended round and polls do not overlap', async () => {
  const page = await loadDealerPage()
  page.bindings.visible.value = true
  page.bindings.duty.value = duty
  page.bindings.applyRound(currentRound)
  page.bindings.pickedUserId.value = [31, 32, 33]
  let resolveRound
  page.apiState.getRound = () => new Promise(resolve => { resolveRound = resolve })
  const pendingPoll = page.bindings.pollRound()
  await page.bindings.pollRound()
  assert.deepEqual(page.calls.round, [7], 'only one poll may be in flight')
  page.apiState.getRound = null
  page.apiState.roundCurrent = null
  await page.bindings.settle()
  resolveRound(currentRound)
  await pendingPoll
  assert.equal(page.bindings.round.value, null)
  assert.equal(page.bindings.view.value, 'standby')
  assert.equal(page.bindings.roundPollInFlight, false)
})

test('late settlement success and failure cannot change a new visible session', async () => {
  for (const failure of [false, true]) {
    const page = await loadDealerPage()
    page.bindings.visible.value = true
    page.bindings.duty.value = duty
    page.bindings.applyRound(currentRound)
    page.bindings.pickedUserId.value = [31, 32, 33]
    let resolveSettlement, rejectSettlement
    page.apiState.settle = () => new Promise((resolve, reject) => {
      resolveSettlement = resolve
      rejectSettlement = reject
    })
    const settling = page.bindings.settle()
    page.lifecycle.onHide()
    page.session.token = 'session-b'
    page.apiState.roundCurrent = { ...currentRound, round: { ...currentRound.round, tournamentId: 902 } }
    const originalSetInterval = globalThis.setInterval
    const originalClearInterval = globalThis.clearInterval
    globalThis.setInterval = () => 1
    globalThis.clearInterval = () => {}
    try {
      page.lifecycle.onShow()
      await new Promise(resolve => setImmediate(resolve))
      page.bindings.message.value = '当前新会话'
      page.bindings.pickedUserId.value = [33, 32, 31]
      if (failure) rejectSettlement({ code: 510, message: '旧稿待审批' })
      else resolveSettlement({ playerCount: 3, totalPoints: 10 })
      await settling
      assert.equal(page.bindings.message.value, '当前新会话')
      assert.equal(page.bindings.settleSummary.value, null)
      assert.deepEqual(page.bindings.pickedUserId.value, [33, 32, 31])
      assert.equal(page.bindings.approvalState.value, 'NONE')
      assert.equal(page.bindings.liveRound.value.tournamentId, 902)
    } finally {
      page.lifecycle.onHide()
      globalThis.setInterval = originalSetInterval
      globalThis.clearInterval = originalClearInterval
    }
  }
})

test('kick and release confirmations are discarded after a context reload', async () => {
  for (const action of ['kick', 'release']) {
    const page = await loadDealerPage()
    page.bindings.visible.value = true
    page.bindings.duty.value = duty
    page.bindings.applyRound(currentRound)
    let dialog
    page.uni.showModal = options => { dialog = options }
    if (action === 'kick') page.bindings.kick(currentRound.players[0])
    else page.bindings.requestRelease()
    assert.ok(dialog)
    await page.bindings.reload()
    dialog.success({ confirm: true })
    await new Promise(resolve => setImmediate(resolve))
    assert.deepEqual(page.calls.kick, [])
    assert.equal(page.calls.release, 0)
  }
})

test('a late claim cannot replace a newer server duty read', async () => {
  const newerDuty = { ...duty, id: 22, tableId: 8 }
  const page = await loadDealerPage({ getDuty: async () => newerDuty })
  page.bindings.visible.value = true
  page.bindings.entry.value = parseScanEntry(`R2.1001.7.${'b'.repeat(64)}`)
  let resolveClaim
  page.apiState.claim = () => new Promise(resolve => { resolveClaim = resolve })
  const claiming = page.bindings.claim()
  page.apiState.roundCurrent = null
  await page.bindings.reload()
  resolveClaim(duty)
  await claiming
  assert.equal(page.bindings.duty.value.id, 22)
  assert.equal(page.bindings.duty.value.tableId, 8)
})

test('late on-show duty reload cannot clear a duty after pending scan claim succeeds', async () => {
  let resolveDuty
  const delayedDuty = new Promise(resolve => { resolveDuty = resolve })
  const storage = new Map()
  const page = await loadDealerPage({ storage, getDuty: () => delayedDuty })
  const raw = `R2.1001.7.${'b'.repeat(64)}`
  storage.set(page.bindings.DEALER_SCAN_KEY, raw)
  const originalSetInterval = globalThis.setInterval
  const originalClearInterval = globalThis.clearInterval
  globalThis.setInterval = () => 1
  globalThis.clearInterval = () => {}
  try {
    page.lifecycle.onShow()
    await new Promise(resolve => setImmediate(resolve))
    await new Promise(resolve => setImmediate(resolve))
    assert.equal(page.calls.claim.length, 1)
    assert.equal(page.bindings.duty.value.id, duty.id)

    resolveDuty(null)
    await new Promise(resolve => setImmediate(resolve))
    await new Promise(resolve => setImmediate(resolve))
    assert.equal(page.bindings.duty.value.id, duty.id, 'a stale null read must not overwrite the completed claim')
  } finally {
    page.lifecycle.onHide()
    globalThis.setInterval = originalSetInterval
    globalThis.clearInterval = originalClearInterval
  }
})

test('current server approval restores rejected ranks only for a new rejection revision', async () => {
  const page = await loadDealerPage()
  page.bindings.duty.value = duty
  const pending = {
    ...currentRound,
    approvalState: 'PENDING',
    revision: 'opaque-pending-2',
    approvalRanks: [{ userId: 31, rank: 1 }, { userId: 32, rank: 2 }, { userId: 33, rank: 3 }],
  }
  page.bindings.applyRound(pending)
  assert.equal(page.bindings.view.value, 'settling')
  assert.equal(page.bindings.approvalRevision.value, 'opaque-pending-2')

  const rejected = { ...pending, approvalState: 'REJECTED', revision: 'opaque-rejected-3' }
  page.bindings.applyRound(rejected)
  assert.equal(page.bindings.view.value, 'rejected')
  assert.deepEqual(page.bindings.pickedUserId.value, [31, 32, 33])
  assert.match(page.bindings.message.value, /驳回/)

  page.bindings.pickedUserId.value = [33, 32, 31]
  page.bindings.applyRound({ ...rejected, approvalRanks: [{ userId: 31, rank: 1 }, { userId: 32, rank: 2 }, { userId: 33, rank: 3 }] })
  assert.deepEqual(page.bindings.pickedUserId.value, [33, 32, 31], 'same-revision refresh preserves the dealer edits')

  page.bindings.applyRound({
    ...rejected,
    revision: 'opaque-rejected-4',
    approvalRanks: [{ userId: 32, rank: 1 }, { userId: 31, rank: 2 }, { userId: 33, rank: 3 }],
  })
  assert.deepEqual(page.bindings.pickedUserId.value, [32, 31, 33], 'a new rejection revision restores its server ranks')

  page.bindings.visible.value = true
  await page.bindings.pollRound()
  assert.deepEqual(page.calls.round, [], 'rejected rounds remain editable and do not poll over edits')

  page.bindings.applyRound({ ...pending, round: null, approvalState: 'NONE', revision: 'opaque-none-4' })
  assert.equal(page.bindings.view.value, 'standby')
  assert.equal(page.bindings.approvalRevision.value, null)
})

test('pending approval resolves to the server active-round state without inferring approval from null', async () => {
  const page = await loadDealerPage()
  page.bindings.visible.value = true
  page.bindings.duty.value = duty
  page.bindings.applyRound({ ...currentRound, approvalState: 'PENDING' })
  assert.equal(page.bindings.view.value, 'settling')
  page.apiState.roundCurrent = { ...currentRound, round: null, approvalState: 'NONE', revision: 'opaque-none-5' }
  await page.bindings.pollRound()
  assert.deepEqual(page.calls.round, [7])
  assert.equal(page.bindings.view.value, 'standby')
  assert.match(page.bindings.message.value, /服务端当前没有进行中的牌局/)
  assert.doesNotMatch(page.bindings.message.value, /批准|结算完成/)
})

test('pending approval resolution handles ended and changed rounds without claiming approval', async () => {
  const page = await loadDealerPage()
  page.bindings.duty.value = duty
  page.bindings.applyRound({ ...currentRound, approvalState: 'PENDING' })
  page.bindings.applyRound({ ...currentRound, round: { ...currentRound.round, status: 2 }, approvalState: 'NONE' })
  assert.equal(page.bindings.view.value, 'standby')
  assert.match(page.bindings.message.value, /服务端当前没有进行中的牌局/)
  assert.doesNotMatch(page.bindings.message.value, /批准|结算完成/)

  page.bindings.applyRound({ ...currentRound, approvalState: 'PENDING' })
  page.bindings.pickedUserId.value = [31, 32, 33]
  page.bindings.applyRound({
    ...currentRound,
    round: { ...currentRound.round, tournamentId: 902 },
    approvalState: 'NONE',
    revision: 'opaque-new-round',
  })
  assert.equal(page.bindings.view.value, 'live')
  assert.deepEqual(page.bindings.pickedUserId.value, [null, null, null])
  assert.match(page.bindings.message.value, /牌局已变化/)
  assert.doesNotMatch(page.bindings.message.value, /批准|结算完成/)
})

test('R2 intent survives the logged-out return and is removed only after successful claim', async () => {
  const storage = new Map()
  const raw = `R2.1001.7.${'b'.repeat(64)}`
  const page = await loadDealerPage({ token: '', storage })
  const key = page.bindings.DEALER_SCAN_KEY
  storage.set(key, raw)
  page.bindings.consumePendingScan()
  assert.equal(storage.get(key), raw)
  assert.equal(page.calls.claim.length, 0)

  // A failed authorized claim must retain the same intent for a later retry.
  page.session.token = 'session-b'
  assert.equal(page.bindings.currentToken(), 'session-b')
  assert.equal(page.bindings.authLostFor.value, '')
  assert.equal(parseScanEntry(raw).kind, 'dealer')
  page.apiState.claimError = Object.assign(new Error('暂不可用'), { code: 503 })
  const originalSetInterval = globalThis.setInterval
  const originalClearInterval = globalThis.clearInterval
  globalThis.setInterval = () => 1
  globalThis.clearInterval = () => {}
  try {
    page.lifecycle.onShow()
    await new Promise(resolve => setImmediate(resolve))
    assert.equal(page.bindings.loggedIn.value, true)
    assert.equal(storage.get(key), raw)
    assert.deepEqual(page.calls.claim, [{ shopId: 1001, token: raw }])

    page.apiState.claimError = null
    page.bindings.consumePendingScan()
    await new Promise(resolve => setImmediate(resolve))
    assert.equal(storage.has(key), false)
    assert.deepEqual(page.calls.claim, [{ shopId: 1001, token: raw }, { shopId: 1001, token: raw }])
  } finally {
    page.lifecycle.onHide()
    globalThis.setInterval = originalSetInterval
    globalThis.clearInterval = originalClearInterval
  }
})

