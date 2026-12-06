const { test } = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const vm = require('node:vm')
const ts = require('typescript')
const vue = require('vue')
const formatterExports = {}
vm.runInNewContext(ts.transpileModule(fs.readFileSync(path.join(__dirname, '../src/views/bar/format.ts'), 'utf8'), {
  compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2020 }
}).outputText, { exports: formatterExports, Intl, Date, BigInt })

const componentSource = (file) => fs.readFileSync(path.join(__dirname, '../src', file), 'utf8')
  .match(/<script setup lang="ts">([\s\S]*?)<\/script>/)[1]

function executeComponent(file, exposed, globals = {}) {
  const source = componentSource(file).replace(/^import .*$/gm, '')
  const code = ts.transpileModule(source + `\nthis.subject = { ${exposed.join(', ')} }`, {
    compilerOptions: { target: ts.ScriptTarget.ES2020 }
  }).outputText
  const context = vm.createContext({
    ...vue,
    tavernFeatures: {nonCardManualAdjustment:false}, canManuallyGrantAsset: type => ['DRINK_CARD','TICKET'].includes(type),
    useConsoleNavigation: () => ({visibleGroups:vue.ref([])}),
    formatBarDateTime: formatterExports.formatBarDateTime,
    defineExpose: () => {},
    ElMessage: { success: () => {}, error: () => {}, warning: () => {} },
    ElMessageBox: { confirm: async () => true },
    ...globals
  })
  vm.runInContext(code, context)
  return context.subject
}

const deferred = () => {
  let resolve, reject
  const promise = new Promise((yes, no) => { resolve = yes; reject = no })
  return { promise, resolve, reject }
}

const waitForVue = async () => {
  await vue.nextTick()
  await Promise.resolve()
  await vue.nextTick()
  await Promise.resolve()
}

function barContext(initialPermissions = ['bar:asset:read', 'bar:asset:write', 'bar:score:read', 'bar:wine:read', 'bar:wine:write']) {
  const shopId = vue.ref(41)
  const permissions = vue.ref(initialPermissions)
  return {
    shopId,
    permissions,
    loadContext: async () => {},
    hasPermission: (permission) => permissions.value.includes(permission)
  }
}

function memberApi(overrides = {}) {
  return {
    searchMembers: async () => [],
    getMemberWallet: async () => ({ balanceFen: 0, drinkCardTenths: 0, chip: 0, fragment: 0, tickets: [] }),
    getMemberAssetRecords: async () => ({ list: [], total: 0 }),
    getMemberScoreRecords: async () => ({ list: [], total: 0 }),
    listBarTicketItems: async () => [{ id: 8, name: '测试入场券' }],
    grantMemberAsset: async () => 0,
    ...overrides
  }
}

function memberPage(overrides = {}, permissions) {
  const api = memberApi(overrides)
  const context = barContext(permissions)
  const ids = []
  let nextId = 1
  const confirmCalls = []
  const s = executeComponent('views/bar/members/index.vue', [
    'parseGrantUnits', 'formatFen', 'formatTenths', 'formatAssetQty', 'buildGrantPayload', 'submitGrant',
    'loadMemberData', 'loadAssetRecords', 'loadScoreRecords', 'refreshMemberData', 'changeAssetPage',
    'selectedMember', 'wallet', 'walletState', 'assetRows', 'assetRecordsState', 'assetPage',
    'scoreRows', 'scoreRecordsState', 'grantForm', 'grantAttempt', 'grantError', 'canSubmitGrant',
    'ticketItemsState', 'memberGeneration', 'formatTime', 'selectGrantAsset'
  ], {
    MemberApi: api,
    useBarContext: () => context,
    onMounted: () => {},
    ElMessage: { success: () => {}, error: (value) => ids.push(['error', value]), warning: () => {} },
    ElMessageBox: { confirm: async (...args) => { confirmCalls.push(args); return true } },
    crypto: { randomUUID: () => `request-${nextId++}` }
  })
  return { s, api, context, confirmCalls, ids }
}

function winePage(overrides = {}, permissions) {
  const api = memberApi(overrides.member)
  const wineCalls = []
  const wineApi = {
    getStoredWineList: async () => ({ list: [], total: 0 }),
    storeWineIn: async (data) => { wineCalls.push(['in', data]); return 1 },
    storeWineOut: async (id) => { wineCalls.push(['out', id]); return true },
    ...overrides.wine
  }
  const context = barContext(permissions)
  const confirms = []
  const s = executeComponent('views/bar/wine/index.vue', [
    'parseWineQuantity', 'validWineForm', 'loadWineRecords', 'submitWineIn', 'submitWineOut', 'acknowledgeWriteReview',
    'selectedMember', 'wineRows', 'wineTotal', 'winePage', 'wineState', 'wineError', 'wineWriteError',
    'wineUncertain', 'wineWriting', 'wineForm', 'canWriteWine', 'memberGeneration', 'formatTime'
  ], {
    MemberApi: api,
    WineApi: wineApi,
    useBarContext: () => context,
    onMounted: () => {},
    ElMessage: { success: () => {}, error: () => {}, warning: () => {} },
    ElMessageBox: { confirm: async (...args) => { confirms.push(args); return true } }
  })
  return { s, api, wineApi, wineCalls, context, confirms }
}

const member = (id, nickname = `会员${id}`) => ({ id, nickname, status: 0 })

test('member and wine timestamps match backend millisecond LocalDateTime contract', () => {
  const time = Date.parse('2026-10-17T04:30:00Z')
  assert.match(memberPage().s.formatTime(time), /12:30:00/)
  assert.match(winePage().s.formatTime(time), /12:30:00/)
  assert.equal(memberPage().s.formatTime([2026, 10, 17]), '2026-10-17')
})

test('member-picker validates nickname and only selects returned members; no results and failures are explicit', async () => {
  const calls = [], selected = []
  const props = vue.reactive({ shopId: 41, disabled: false, modelValue: null })
  const s = executeComponent('views/bar/members/MemberPicker.vue', [
    'search', 'selectMember', 'validNickname', 'results', 'searchState', 'searchError', 'nickname', 'searching'
  ], {
    props,
    defineProps: () => props,
    defineEmits: () => (_event, value) => selected.push(value),
    MemberApi: { searchMembers: async (shopId, nickname) => { calls.push([shopId, nickname]); return [] } },
    watch: vue.watch
  })
  assert.equal(s.validNickname(' A '), null)
  assert.equal(s.validNickname(' AB '), 'AB')
  s.nickname.value = '  AB  '
  await s.search()
  assert.deepEqual(calls, [[41, 'AB']])
  assert.equal(s.searchState.value, 'empty')
  assert.deepEqual(s.results.value, [])

  const failingProps = vue.reactive({ shopId: 41, disabled: false, modelValue: null })
  const failed = executeComponent('views/bar/members/MemberPicker.vue', [
    'search', 'selectMember', 'results', 'searchState', 'searchError', 'nickname'
  ], {
    props: failingProps,
    defineProps: () => failingProps,
    defineEmits: () => () => {},
    MemberApi: { searchMembers: async () => { throw Error('offline') } },
    watch: vue.watch
  })
  failed.nickname.value = 'AB'
  await failed.search()
  assert.equal(failed.searchState.value, 'error')
  assert.match(failed.searchError.value, /会员查询失败/)
  assert.doesNotMatch(failed.searchError.value, /offline/)
  failed.selectMember(member(12))
  assert.deepEqual(selected, [])

  const returned = member(22, '真实返回会员')
  s.results.value = [returned]
  s.searchState.value = 'success'
  s.selectMember(member(99))
  assert.equal(selected.length, 0)
  s.selectMember(member(22, '伪造昵称'))
  assert.equal(selected.length, 1)
  assert.equal(selected[0].nickname, '真实返回会员')
})

test('malformed wallet data cannot enable a monetary adjustment', async () => {
  const h = memberPage({ getMemberWallet: async () => ({ balanceFen: 0 }) })
  h.s.selectedMember.value = member(32)
  await waitForVue()
  Object.assign(h.s.grantForm, { quantity: '1', remark: '调整' })
  assert.equal(h.s.walletState.value, 'error')
  assert.equal(h.s.canSubmitGrant.value, false)
})

test('asset amount conversion preserves backend units and rejects unsafe precision', () => {
  const { s } = memberPage()
  assert.equal(s.parseGrantUnits('BALANCE', '12.35'), 1235)
  assert.equal(s.formatFen(1235), '12.35')
  assert.equal(s.parseGrantUnits('BALANCE', '12.001'), null)
  assert.equal(s.parseGrantUnits('BALANCE', '1e3'), null)
  assert.equal(s.parseGrantUnits('BALANCE', '9007199254740992'), null)
  assert.equal(s.parseGrantUnits('DRINK_CARD', '1.5'), 15)
  assert.equal(s.formatTenths(15), '1.5')
  assert.equal(s.parseGrantUnits('DRINK_CARD', '0.3'), null)
  assert.equal(s.parseGrantUnits('DRINK_CARD', '1.25'), null)
  assert.equal(s.parseGrantUnits('TICKET', '2'), 2)
  for (const input of ['0', '-1', '1.5', 'NaN', '1e3', '9007199254740992']) {
    assert.equal(s.parseGrantUnits('CHIP', input), null)
  }
})

test('asset grant requires successful reads and preserves one request id through failure retry', async () => {
  const calls = []
  const h = memberPage({ grantMemberAsset: async (payload) => {
    calls.push({ ...payload })
    if (calls.length === 1) throw Error('timeout')
    return 99
  } })
  h.s.selectedMember.value = member(7)
  await waitForVue()
  Object.assign(h.s.grantForm, { assetType: 'DRINK_CARD', direction: 'deduct', quantity: '1.5', remark: '顾客确认补录' })
  await h.s.submitGrant()
  assert.equal(calls.length, 1)
  assert.equal(calls[0].qty, -15)
  assert.equal(calls[0].bizType, 'ADJUST')
  assert.equal(calls[0].userId, 7)
  assert.equal(h.s.grantAttempt.value.payload.requestId, calls[0].requestId)
  await h.s.submitGrant()
  assert.equal(calls.length, 2)
  assert.equal(calls[1].requestId, calls[0].requestId)
  assert.equal(calls[1].qty, calls[0].qty)
  assert.equal(h.s.grantAttempt.value, null)
  assert.equal(h.s.grantForm.quantity, '')

  h.s.grantForm.quantity = '2.0'
  h.s.grantForm.remark = '新的独立调整原因'
  await h.s.submitGrant()
  assert.equal(calls.length, 3)
  assert.notEqual(calls[2].requestId, calls[0].requestId)

  const denied = memberPage({ grantMemberAsset: async () => { throw Error('must not write') } }, ['bar:asset:write'])
  denied.s.selectedMember.value = member(8)
  await waitForVue()
  Object.assign(denied.s.grantForm, { quantity: '1.00', remark: '原因' })
  await denied.s.submitGrant()
  assert.equal(denied.s.walletState.value, 'idle')
  assert.equal(denied.s.canSubmitGrant.value, false)
  assert.equal(denied.s.grantAttempt.value, null)
})

test('wallet and ledger read failures never become zero and disable adjustment', async () => {
  const h = memberPage({
    getMemberWallet: async () => { throw Error('offline wallet') },
    getMemberAssetRecords: async () => { throw Error('offline ledger') },
    grantMemberAsset: async () => { throw Error('must not write') }
  })
  h.s.selectedMember.value = member(10)
  await waitForVue()
  assert.equal(h.s.wallet.value, null)
  assert.equal(h.s.walletState.value, 'error')
  assert.equal(h.s.assetRecordsState.value, 'error')
  assert.equal(h.s.canSubmitGrant.value, false)
  await h.s.submitGrant()
  assert.equal(h.s.grantAttempt.value, null)
})

test('late member reads cannot update a changed shop context; score query omits unverified season id', async () => {
  const oldWallet = deferred(), scoreParams = []
  const h = memberPage({
    getMemberWallet: ({ userId }) => userId === 1 ? oldWallet.promise : Promise.resolve({ balanceFen: 300, drinkCardTenths: 0, chip: 0, fragment: 0, tickets: [] }),
    getMemberScoreRecords: async (params) => { scoreParams.push(params); return { list: [], total: 0 } }
  })
  h.s.selectedMember.value = member(1)
  await waitForVue()
  h.context.shopId.value = 42
  oldWallet.resolve({ balanceFen: 999, drinkCardTenths: 0, chip: 0, fragment: 0, tickets: [] })
  await waitForVue()
  assert.equal(h.s.selectedMember.value, null)
  assert.equal(h.s.wallet.value, null)
  assert.equal(h.s.walletState.value, 'idle')
  assert.ok(scoreParams.every(params => !Object.hasOwn(params, 'seasonId')))
})

test('wine quantities must be safe positive backend integers', () => {
  const { s } = winePage()
  assert.equal(s.parseWineQuantity('1'), 1)
  assert.equal(s.parseWineQuantity('2147483647'), 2147483647)
  for (const input of ['0', '-1', '1.5', '1e3', '2147483648', '9007199254740992']) {
    assert.equal(s.parseWineQuantity(input), null)
  }
})

test('failed wine reads block writes; uncertain failed writes require readback and explicit review', async () => {
  let writeCount = 0
  let listFails = true
  const h = winePage({
    wine: {
      getStoredWineList: async () => {
        if (listFails) throw Error('offline list')
        return { list: [], total: 0 }
      },
      storeWineIn: async (data) => {
        writeCount++
        assert.equal(data.userId, 21)
        if (writeCount === 1) throw Error('connection reset')
        return 2
      }
    }
  })
  h.s.selectedMember.value = member(21)
  await waitForVue()
  assert.equal(h.s.wineState.value, 'error')
  Object.assign(h.s.wineForm, { productName: '精酿啤酒', quantity: '2', remark: '预留' })
  await h.s.submitWineIn()
  assert.equal(writeCount, 0)

  listFails = false
  await h.s.loadWineRecords()
  assert.equal(h.s.wineState.value, 'success')
  await h.s.submitWineIn()
  assert.equal(writeCount, 1)
  assert.equal(h.s.wineUncertain.value, true)
  assert.equal(h.s.wineForm.quantity, '2')
  await h.s.submitWineIn()
  assert.equal(writeCount, 1)

  await h.s.loadWineRecords()
  assert.equal(h.s.wineState.value, 'success')
  await h.s.acknowledgeWriteReview()
  assert.equal(h.s.wineUncertain.value, false)
  await h.s.submitWineIn()
  assert.equal(writeCount, 2)
})

test('late wine list response cannot repopulate records after changing shop', async () => {
  const pending = deferred()
  const h = winePage({ wine: { getStoredWineList: () => pending.promise } })
  h.s.selectedMember.value = member(31)
  await waitForVue()
  h.context.shopId.value = 42
  pending.resolve({ list: [{ id: 77, shopId: 41, userId: 31, productName: '过期结果', quantity: 1, status: 0 }], total: 1 })
  await waitForVue()
  assert.equal(h.s.selectedMember.value, null)
  assert.deepEqual(Array.from(h.s.wineRows.value), [])
  assert.equal(h.s.wineState.value, 'idle')
})

test('submitted wine writes retain original member review gate across context changes', async () => {
  for (const fail of [false, true]) {
    const pending = deferred()
    const h = winePage({ wine: { storeWineIn: () => pending.promise } })
    h.s.selectedMember.value = member(31)
    await waitForVue()
    Object.assign(h.s.wineForm, { productName: '测试存酒', quantity: '1', remark: '' })
    const write = h.s.submitWineIn()
    await waitForVue()
    assert.equal(h.s.wineWriting.value, true)
    h.context.shopId.value = 42
    h.s.selectedMember.value = member(32)
    await waitForVue()
    assert.equal(h.s.canWriteWine.value, false)
    if (fail) pending.reject(Error('timeout')); else pending.resolve(99)
    await write
    assert.equal(h.s.wineUncertain.value, true)
    assert.match(h.s.wineWriteError.value, /41:31/)
    await h.s.loadWineRecords()
    await h.s.acknowledgeWriteReview()
    assert.equal(h.s.wineUncertain.value, true, 'another member cannot acknowledge the old write')
    h.context.shopId.value = 41
    h.s.selectedMember.value = member(31)
    await waitForVue()
    await h.s.acknowledgeWriteReview()
    assert.equal(h.s.wineUncertain.value, false)
  }
})

test('asset adjustment retains its request id and writing guard across member and shop changes', async () => {
  for (const fail of [false, true]) {
    const pending = deferred(), calls = []
    const h = memberPage({ grantMemberAsset: payload => {
      calls.push({ ...payload }); return calls.length === 1 ? pending.promise : Promise.resolve(1)
    } })
    h.s.selectedMember.value = member(7)
    await waitForVue()
    Object.assign(h.s.grantForm, { quantity: '1', remark: '原调整' })
    const write = h.s.submitGrant(); await waitForVue()
    const requestId = calls[0].requestId
    h.context.shopId.value = 42; h.s.selectedMember.value = member(8)
    await waitForVue()
    assert.equal(h.s.canSubmitGrant.value, false)
    await h.s.submitGrant(); assert.equal(calls.length, 1)
    if (fail) pending.reject(Error('timeout')); else pending.resolve(1)
    await write
    assert.equal(h.s.grantAttempt.value.payload.requestId, requestId)
    assert.equal(h.s.canSubmitGrant.value, false)
    h.context.shopId.value = 41; h.s.selectedMember.value = member(7)
    await waitForVue()
    await h.s.submitGrant()
    assert.equal(calls.length, 2); assert.equal(calls[1].requestId, requestId)
    assert.equal(calls[1].userId, 7); assert.equal(h.s.grantAttempt.value, null)
  }
})

test('issuance shortcuts select an add operation and cannot replace an uncertain request', async () => {
  const h = memberPage({ grantMemberAsset: async () => { throw Error('timeout') } })
  assert.equal(h.s.grantForm.assetType, 'DRINK_CARD')
  h.s.selectedMember.value = member(7); await waitForVue()
  h.s.selectGrantAsset('TICKET')
  assert.equal(h.s.grantForm.assetType, 'TICKET')
  assert.equal(h.s.grantForm.direction, 'add')
  Object.assign(h.s.grantForm, {itemId:8,quantity:'1',remark:'指定会员发放'})
  await h.s.submitGrant()
  assert.ok(h.s.grantAttempt.value)
  h.s.selectGrantAsset('DRINK_CARD')
  assert.equal(h.s.grantForm.assetType, 'TICKET')
  assert.equal(h.s.grantAttempt.value.payload.assetType, 'TICKET')
  const denied = memberPage({}, ['bar:asset:read'])
  denied.s.selectGrantAsset('TICKET')
  assert.equal(denied.s.grantForm.assetType,'DRINK_CARD')
})
