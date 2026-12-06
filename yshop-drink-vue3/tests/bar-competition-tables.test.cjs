const { test } = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const vm = require('node:vm')
const ts = require('typescript')
const vue = require('vue')
const read = file => fs.readFileSync(path.join(__dirname, '../src/', file), 'utf8')
function moduleFrom(file) {
  const exports = {}
  vm.runInNewContext(ts.transpileModule(read(file), { compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2020 } }).outputText, { exports, Intl, Date, BigInt })
  return exports
}
const validation = moduleFrom('views/bar/competition/validation.ts')
const format = moduleFrom('views/bar/format.ts')
function deferred() { let resolve, reject; const promise = new Promise((yes, no) => { resolve = yes; reject = no }); return { promise, resolve, reject } }
function nextTurn() { return new Promise(resolve => setImmediate(resolve)) }
function page(file, exposed, api = {}) {
  const shopId = vue.ref(1), allowed = vue.ref(true), permissions = vue.ref(null), adminId = vue.ref(10), confirm = { run: async () => true }
  const source = read(file).match(/<script setup lang="ts">([\s\S]*?)<\/script>/)[1].replace(/^import .*$/gm, '')
  const context = vm.createContext({ ...vue, ...validation, ...format, api,
    membersApi: { getMemberScoreRecords: async () => ({ list: [], total: 0 }) },
    onMounted: () => {}, onBeforeUnmount: () => {},
    useBarContext: () => ({ shopId, hasPermission: permission => allowed.value && (permissions.value === null || permissions.value.includes(permission)), loadContext: async () => {} }),
    useUserStore: () => ({ getUser: { get id() { return adminId.value } } }),
    ElMessageBox: { confirm: (...args) => confirm.run(...args) },
    ElMessage: { warning() {} }
  })
  vm.runInContext(ts.transpileModule(source + `\nthis.subject = {${exposed}}`, { compilerOptions: { target: ts.ScriptTarget.ES2020 } }).outputText, context)
  return { s: context.subject, shopId, allowed, permissions, adminId, confirm }
}
const competitionApi = () => ({ listSeasons: async () => [], listRules: async () => [], listTournaments: async () => ({ list: [], total: 0 }) })
const participant = (id, rank = null) => ({ userId: id, nickname: '测试会员', participated: true, rebuyCount: 0, rank })

test('season boundaries use Shanghai noon and settlement payload contains only verified unique participants', () => {
  assert.equal(validation.seasonNoon('2026-10-17'), Date.UTC(2026, 9, 17, 4))
  assert.equal(validation.seasonNoon('2026-02-30'), null)
  assert.equal(validation.settlementItems([]), null)
  assert.equal(validation.settlementItems([{ ...participant(1), participated: false }]), null)
  assert.equal(validation.settlementItems([participant(1), participant(1)]), null)
  assert.equal(validation.settlementItems([participant(1, 1), participant(2, 1)]), null)
  assert.equal(validation.settlementItems([{ ...participant(1), rebuyCount: 1001 }]), null)
  const result = validation.settlementItems([participant(1, 1), participant(2)])
  assert.deepEqual(JSON.parse(JSON.stringify(result)), [{ userId: 1, seatCount: 1, rebuyCount: 0, rank: 1 }, { userId: 2, seatCount: 1, rebuyCount: 0, rank: null }])
})

test('competition confirmation rechecks context and permission; failures block implicit retry until reviewed', async () => {
  const h = page('views/bar/competition/index.vue', 'performWrite, uncertain, reviewReady, loadAll, acknowledge', competitionApi())
  let writes = 0
  const confirmation = deferred()
  h.confirm.run = () => confirmation.promise
  const pending = h.s.performWrite('bar:season:write', '创建测试', () => true, async () => { writes++; return 1 })
  h.shopId.value = 2
  confirmation.resolve(true)
  await pending
  assert.equal(writes, 0)
  h.confirm.run = async () => true
  await h.s.performWrite('bar:season:write', '写入失败', () => true, async () => { writes++; throw Error('lost response') })
  assert.equal(writes, 1)
  assert.equal(h.s.uncertain.value, true)
  await h.s.performWrite('bar:season:write', '禁止直接重试', () => true, async () => { writes++; return 1 })
  assert.equal(writes, 1)
  await h.s.loadAll()
  assert.equal(h.s.reviewReady.value, true)
  await h.s.acknowledge()
  assert.equal(h.s.uncertain.value, false)
  h.allowed.value = false
  await h.s.performWrite('bar:season:write', '无权限', () => true, async () => { writes++; return 1 })
  assert.equal(writes, 1)
})

test('a late competition write remains tied to its original shop until that shop is reread and reviewed', async () => {
  const action = deferred()
  const h = page('views/bar/competition/index.vue', 'performWrite, uncertain, uncertainShopId, reviewReady, loadAll, acknowledge', competitionApi())
  let writes = 0
  const pending = h.s.performWrite('bar:season:write', '创建测试', () => true, async () => { writes++; return action.promise })
  await nextTurn()
  assert.equal(writes, 1)
  h.shopId.value = 2
  action.resolve(1)
  await pending
  assert.equal(h.s.uncertain.value, true)
  assert.equal(h.s.uncertainShopId.value, 1)
  assert.equal(h.s.reviewReady.value, false)
  await h.s.loadAll()
  assert.equal(h.s.reviewReady.value, false)
  await h.s.performWrite('bar:season:write', '不能在新门店重发', () => true, async () => { writes++; return 1 })
  assert.equal(writes, 1)
  h.shopId.value = 1
  await vue.nextTick()
  await h.s.loadAll()
  assert.equal(h.s.reviewReady.value, true)
  await h.s.acknowledge()
  assert.equal(h.s.uncertain.value, false)
})

test('a late competition write failure survives account-context reset and requires authorized source-shop reads', async () => {
  const action = deferred()
  const h = page('views/bar/competition/index.vue', 'performWrite, uncertain, uncertainShopId, reviewReady, loadAll, acknowledge', competitionApi())
  let writes = 0
  const pending = h.s.performWrite('bar:season:write', '创建测试', () => true, async () => { writes++; return action.promise })
  await nextTurn()
  assert.equal(writes, 1)
  h.allowed.value = false
  h.shopId.value = undefined
  action.reject(Error('lost response after account switch'))
  await pending
  assert.equal(h.s.uncertain.value, true)
  assert.equal(h.s.uncertainShopId.value, 1)
  assert.equal(h.s.reviewReady.value, false)
  h.shopId.value = 1
  await vue.nextTick()
  await h.s.loadAll()
  assert.equal(h.s.reviewReady.value, false)
  h.allowed.value = true
  await h.s.loadAll()
  assert.equal(h.s.reviewReady.value, true)
  await h.s.acknowledge()
  assert.equal(h.s.uncertain.value, false)
})

test('a pre-response read from a returned-to shop cannot acknowledge a late competition write', async () => {
  const action = deferred()
  const h = page('views/bar/competition/index.vue', 'performWrite, uncertain, reviewReady, loadAll, acknowledge', competitionApi())
  const pending = h.s.performWrite('bar:season:write', '创建测试', () => true, async () => action.promise)
  await nextTurn()
  h.shopId.value = 2
  h.shopId.value = 1
  await vue.nextTick()
  await h.s.loadAll()
  action.resolve(1)
  await pending
  assert.equal(h.s.uncertain.value, true)
  assert.equal(h.s.reviewReady.value, false)
  await h.s.acknowledge()
  assert.equal(h.s.uncertain.value, true)
  await h.s.loadAll()
  assert.equal(h.s.reviewReady.value, true)
  await h.s.acknowledge()
  assert.equal(h.s.uncertain.value, false)
})

test('uncertain score adjustment requires a fresh ledger read for the original member', async () => {
  const action = deferred()
  const h = page('views/bar/competition/index.vue', 'performWrite, scoreMember, scoreReady, uncertain, uncertainOperation, uncertainUserId, reviewReady, acknowledge', competitionApi())
  h.s.scoreMember.value = { id: 11, nickname: '会员甲' }
  const pending = h.s.performWrite('bar:score:write', '确认调分', () => true, async () => action.promise, '人工调分', 11)
  await nextTurn()
  h.shopId.value = 2
  action.resolve(1)
  await pending
  assert.equal(h.s.uncertain.value, true)
  assert.equal(h.s.uncertainOperation.value, '人工调分')
  assert.equal(h.s.uncertainUserId.value, 11)
  h.shopId.value = 1
  await vue.nextTick()
  h.s.scoreMember.value = { id: 22, nickname: '会员乙' }
  await nextTurn()
  assert.equal(h.s.scoreReady.value, true)
  assert.equal(h.s.reviewReady.value, false)
  await h.s.acknowledge()
  assert.equal(h.s.uncertain.value, true)
  h.s.scoreMember.value = { id: 11, nickname: '会员甲' }
  await nextTurn()
  assert.equal(h.s.reviewReady.value, true)
  await h.s.acknowledge()
  assert.equal(h.s.uncertain.value, false)
})

test('uncertain operation details stay hidden outside the original admin and authorized read scope', async () => {
  const action = deferred()
  const h = page('views/bar/competition/index.vue', 'performWrite, scoreMember, uncertain, uncertainOperation, uncertainUserId, canShowUncertainDetails, reviewReady, loadAll, acknowledge', competitionApi())
  h.s.scoreMember.value = { id: 11, nickname: '会员甲' }
  const pending = h.s.performWrite('bar:score:write', '确认调分', () => true, async () => action.promise, '敏感原因：人工调分', 11)
  await nextTurn()
  h.adminId.value = 20
  h.shopId.value = undefined
  action.resolve(1)
  await pending
  assert.equal(h.s.uncertainOperation.value, '敏感原因：人工调分')
  assert.equal(h.s.uncertainUserId.value, 11)
  assert.equal(h.s.canShowUncertainDetails.value, false)

  h.shopId.value = 1
  await vue.nextTick()
  await h.s.loadAll()
  assert.equal(h.s.reviewReady.value, false)
  let confirmations = 0
  h.confirm.run = async () => { confirmations++; return true }
  await h.s.acknowledge()
  assert.equal(confirmations, 0)

  h.adminId.value = 10
  h.allowed.value = false
  await h.s.loadAll()
  assert.equal(h.s.canShowUncertainDetails.value, false)
  assert.equal(h.s.reviewReady.value, false)
  h.allowed.value = true
  h.s.scoreMember.value = { id: 11, nickname: '会员甲' }
  await nextTurn()
  await h.s.loadAll()
  assert.equal(h.s.canShowUncertainDetails.value, true)
  assert.equal(h.s.reviewReady.value, true)
  await h.s.acknowledge()
  assert.equal(h.s.uncertain.value, false)
})

test('uncertain read permission updates when a later write has a different permission family', async () => {
  const seasonAction = deferred()
  const h = page('views/bar/competition/index.vue', 'performWrite, uncertain, uncertainReadPermission, reviewReady, loadAll, acknowledge, scoreMember', competitionApi())
  h.permissions.value = ['bar:season:read', 'bar:season:write']
  const seasonWrite = h.s.performWrite('bar:season:write', '赛季操作', () => true, async () => seasonAction.promise, '结束赛季')
  await nextTurn()
  h.shopId.value = 2
  seasonAction.resolve(1)
  await seasonWrite
  h.shopId.value = 1
  await vue.nextTick()
  await h.s.loadAll()
  assert.equal(h.s.uncertainReadPermission.value, 'bar:season:read')
  assert.equal(h.s.reviewReady.value, true)
  await h.s.acknowledge()
  assert.equal(h.s.uncertain.value, false)

  h.permissions.value = ['bar:score:read', 'bar:score:write']
  h.s.scoreMember.value = { id: 11, nickname: '会员甲' }
  await nextTurn()
  const scoreAction = deferred()
  const scoreWrite = h.s.performWrite('bar:score:write', '积分操作', () => true, async () => scoreAction.promise, '人工调分', 11)
  await nextTurn()
  h.shopId.value = 2
  scoreAction.resolve(1)
  await scoreWrite
  h.shopId.value = 1
  await vue.nextTick()
  h.s.scoreMember.value = { id: 11, nickname: '会员甲' }
  await nextTurn()
  await h.s.loadAll()
  assert.equal(h.s.uncertainReadPermission.value, 'bar:score:read')
  assert.equal(h.s.reviewReady.value, true)
  await h.s.acknowledge()
  assert.equal(h.s.uncertain.value, false)
})

test('rule choice follows the event season and season overrides do not leak from other seasons', () => {
  const h = page('views/bar/competition/index.vue', 'seasons, rules, gameForm, formats', competitionApi())
  h.s.seasons.value = [{ id: 10, shopId: 1, startTime: 1000, endTime: 3000 }]
  h.s.rules.value = [
    { seasonId: 0, status: 0, formatCode: 'A', formatName: '默认A' },
    { seasonId: 10, status: 0, formatCode: 'A', formatName: '本季A' },
    { seasonId: 9, status: 0, formatCode: 'B', formatName: '旧季B' }
  ]
  h.s.gameForm.startTime = '2000'
  assert.deepEqual(Array.from(h.s.formats.value, r => r.formatName), ['本季A'])
  h.s.gameForm.startTime = '4000'
  assert.equal(h.s.formats.value.length, 0)
})

test('switching tournament discards the prior roster and a late detail cannot replace the new event', async () => {
  const old = deferred()
  const h = page('views/bar/competition/index.vue', 'openTournament, detail, participants', {
    ...competitionApi(), getTournament: async id => id === 1 ? old.promise : ({ id, shopId: 1, status: 1 })
  })
  h.s.participants.value = [participant(8)]
  const pending = h.s.openTournament({ id: 1, shopId: 1 })
  await h.s.openTournament({ id: 2, shopId: 1 })
  old.resolve({ id: 1, shopId: 1, status: 1 })
  await pending
  assert.equal(h.s.detail.value.id, 2)
  assert.equal(h.s.participants.value.length, 0)
})

const table = (id, tableCode, seatCount = 9, { tableStatus = 0, occupied = [] } = {}) => ({
  id, tableCode, name: tableCode, status: tableStatus,
  seats: Array.from({ length: seatCount }, (_, i) => ({ seatNo: i + 1, status: occupied.includes(i + 1) ? 1 : 0 }))
})
test('table management reads all valid API tables and duplicate identifiers fail closed', async () => {
  let failMode = ''
  const calls = []
  const apiTables = [table(3, 'T3'), table(77, 'T1'), table(88, 'T2'), table(110, 'T10', 6, { tableStatus: 1 }), table(111, 'LOUNGE-1', 9)]
  const h = page('views/bar/tables/index.vue', 'loadTables, tables, ready, generateQr, qrVisible, qrToken, expiresAt, now, expired', {
    getTables: async () => {
      if (failMode === 'offline') throw Error('offline')
      if (failMode === 'duplicate-id') return [table(1, 'T1'), table(1, 'T2')]
      if (failMode === 'duplicate-code') return [table(1, 'T1'), table(2, 'T1')]
      if (failMode === 'too-many-seats') return [table(1, 'T1', 10)]
      return apiTables
    },
    createTableQr: async (shop, id) => { calls.push([shop, id]); return { token: `T${id}.${Math.floor(Date.now()/1000) + 600}.${'a'.repeat(64)}` } }
  })
  await h.s.loadTables()
  assert.deepEqual(Array.from(h.s.tables.value, t => t.tableCode), ['T3', 'T1', 'T2', 'T10', 'LOUNGE-1'])
  assert.equal(h.s.ready.value, true, 'table.status is not an enable/disable filter')
  await h.s.generateQr(h.s.tables.value[0])
  assert.deepEqual(calls, [[1, 3]])
  assert.equal(h.s.qrVisible.value, true)
  h.s.now.value = h.s.expiresAt.value
  assert.equal(h.s.expired.value, true)
  failMode = 'duplicate-id'
  await h.s.loadTables()
  assert.equal(h.s.ready.value, false)
  assert.equal(h.s.tables.value.length, 0)
  failMode = 'duplicate-code'
  await h.s.loadTables()
  assert.equal(h.s.ready.value, false)
  assert.equal(h.s.tables.value.length, 0)
  failMode = 'too-many-seats'
  await h.s.loadTables()
  assert.equal(h.s.ready.value, false, 'the current guest capacity is nine, not ten')
  assert.equal(h.s.tables.value.length, 0)
  await h.s.generateQr(table(1, 'T1', 10))
  assert.equal(calls.length, 1)
  failMode = 'offline'
  await h.s.loadTables()
  await h.s.generateQr(table(77, 'T1'))
  assert.equal(calls.length, 1)
})

test('table create and occupied-table rename omit status; table codes are valid and unique', async () => {
  let rows = [table(1, 'T1', 9, { tableStatus: 1, occupied: [2] })]
  const writes = []
  const h = page('views/bar/tables/index.vue', 'loadTables, tables, ready, upsert, editTable, mgmt, editingTableId, editingOccupied, error, notice, canSaveTable', {
    getTables: async () => rows,
    upsertTable: async payload => {
      writes.push({ ...payload })
      const id = payload.tableId ?? 2
      const seats = Array.from({ length: payload.seatCount }, (_, i) => ({ seatNo: i + 1,
        status: payload.tableId === 1 && i === 1 ? 1 : 0 }))
      const next = { id, tableCode: payload.tableCode, name: payload.name, status: 1, seats }
      rows = payload.tableId ? rows.map(item => item.id === id ? next : item) : [...rows, next]
      return id
    }
  })
  await h.s.loadTables()
  h.s.mgmt.value = { code: 'T3', name: '三号桌', seats: 6 }
  assert.equal(h.s.canSaveTable.value, true)
  await h.s.upsert()
  assert.deepEqual(Object.keys(writes[0]).sort(), ['name', 'seatCount', 'shopId', 'tableCode'])
  assert.equal(writes[0].seatCount, 6)
  assert.equal(h.s.tables.value.some(item => item.id === 2 && item.tableCode === 'T3' && item.name === '三号桌' && item.seats.length === 6), true)
  assert.match(h.s.notice.value, /接口回读确认/)

  h.s.editTable(h.s.tables.value.find(item => item.id === 1))
  assert.equal(h.s.editingOccupied.value, true)
  h.s.mgmt.value.name = '一号桌新名'
  await h.s.upsert()
  assert.deepEqual(Object.keys(writes[1]).sort(), ['name', 'seatCount', 'shopId', 'tableCode', 'tableId'])
  assert.equal(writes[1].tableId, 1)
  assert.equal(writes[1].seatCount, 9)
  assert.equal(Object.hasOwn(writes[1], 'status'), false)
  assert.equal(h.s.tables.value.find(item => item.id === 1).seats[1].status, 1)

  h.s.mgmt.value = { code: 'LOUNGE-1', name: '休息桌', seats: 9 }
  assert.equal(h.s.canSaveTable.value, true, 'custom codes that match the QR pattern are accepted')
  h.s.mgmt.value.seats = 10
  assert.equal(h.s.canSaveTable.value, false)
  await h.s.upsert()
  assert.equal(writes.length, 2, 'a tenth guest seat must not be submitted')
  h.s.mgmt.value = { code: 'T3', name: '重复桌号', seats: 9 }
  await h.s.upsert()
  assert.equal(writes.length, 2)
  assert.match(h.s.error.value, /唯一桌号/)
  h.s.mgmt.value.code = 't-4'
  await h.s.upsert()
  assert.equal(writes.length, 2)
  assert.match(h.s.error.value, /大写字母/)
  h.s.mgmt.value.code = 'T12345678901234567'
  await h.s.upsert()
  assert.equal(writes.length, 2)
  assert.match(h.s.error.value, /1到16位/)
})

test('a lost table-save response blocks retry until the current list is reread', async () => {
  let rows = [table(1, 'T1')], writes = 0
  const h = page('views/bar/tables/index.vue', 'loadTables, tables, ready, upsert, mgmt, notice, canSaveTable', {
    getTables: async () => rows,
    upsertTable: async payload => {
      writes++
      rows = [...rows, { ...table(2, payload.tableCode), name: payload.name }]
      throw Error('response lost after commit')
    }
  })
  await h.s.loadTables()
  h.s.mgmt.value = { code: 'T3', name: 'third', seats: 9 }
  await h.s.upsert()
  assert.equal(writes, 1)
  assert.equal(h.s.ready.value, false)
  assert.equal(h.s.canSaveTable.value, false)
  await h.s.upsert()
  assert.equal(writes, 1, 'an uncertain write must not be implicitly repeated')
  await h.s.loadTables()
  assert.equal(h.s.tables.value.some(row => row.tableCode === 'T3'), true)
  assert.equal(h.s.canSaveTable.value, false, 'rereading the created code must prevent duplicate creation')
})

test('a late table-save response is not presented as confirmed in a different shop', async () => {
  const result = deferred()
  let reads = 0
  const h = page('views/bar/tables/index.vue', 'loadTables, upsert, mgmt, notice', {
    getTables: async () => { reads++; return [table(1, 'T1')] },
    upsertTable: async () => result.promise
  })
  await h.s.loadTables()
  h.s.mgmt.value = { code: 'T3', name: 'third', seats: 9 }
  const pending = h.s.upsert()
  h.shopId.value = 2
  await vue.nextTick()
  const readsAfterContextChange = reads
  result.resolve(2)
  await pending
  assert.equal(reads, readsAfterContextChange, 'the previous save must not refetch a different shop as confirmation')
  assert.match(h.s.notice.value, /门店1/)
  assert.doesNotMatch(h.s.notice.value, /接口回读确认/)
})

test('table clear cannot cross a confirmation-time shop switch and stale QR results are discarded', async () => {
  const qr = deferred(), confirmation = deferred()
  let clears = 0
  const h = page('views/bar/tables/index.vue', 'loadTables, clear, tables, generateQr, qrVisible, qrToken', {
    getTables: async () => [table(77, 'T1')],
    createTableQr: async () => qr.promise,
    clearTable: async () => { clears++; return true }
  })
  await h.s.loadTables()
  h.confirm.run = () => confirmation.promise
  const clear = h.s.clear(h.s.tables.value[0])
  h.shopId.value = 2
  confirmation.resolve(true)
  await clear
  assert.equal(clears, 0)
  await vue.nextTick()
  await h.s.loadTables()
  const pending = h.s.generateQr(h.s.tables.value[0])
  h.shopId.value = 3
  qr.resolve({ token: `T77.${Math.floor(Date.now()/1000) + 600}.${'a'.repeat(64)}` })
  await pending
  assert.equal(h.s.qrVisible.value, false)
  assert.equal(h.s.qrToken.value, '')
})

test('an in-flight table clear remains tied to its original shop until refreshed and reviewed there', async () => {
  const result = deferred()
  let clears = 0
  const h = page('views/bar/tables/index.vue', 'loadTables, clear, tables, ready, uncertain, uncertainShopId, reviewReady, acknowledge', {
    getTables: async () => [table(77, 'T1')],
    clearTable: async () => { clears++; return result.promise }
  })
  await h.s.loadTables()
  const pending = h.s.clear(h.s.tables.value[0])
  await nextTurn()
  assert.equal(clears, 1)
  h.shopId.value = 2
  h.shopId.value = 1
  await vue.nextTick()
  await h.s.loadTables()
  assert.equal(h.s.ready.value, true)
  result.resolve(true)
  await pending
  assert.equal(h.s.uncertain.value, true)
  assert.equal(h.s.uncertainShopId.value, 1)
  assert.equal(h.s.ready.value, false)
  assert.equal(h.s.reviewReady.value, false)
  await h.s.acknowledge()
  assert.equal(h.s.uncertain.value, true)
  await h.s.loadTables()
  assert.equal(h.s.reviewReady.value, true)
  await h.s.acknowledge()
  assert.equal(h.s.uncertain.value, false)
})
