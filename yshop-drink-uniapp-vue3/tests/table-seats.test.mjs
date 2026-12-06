import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { createRequire } from 'node:module'
import { customerTables, tableSeats, tableSummary } from '../utils/table-seats.js'
import * as seatHelpers from '../utils/table-seats.js'
import * as brandHelpers from '../config/brand-theme.js'

const table = (code = 'T1', seatCount = 9, id = Number(code.match(/\d+$/)?.[0] || 99)) => ({ id, tableCode: code, name: code === 'T1' ? '一号桌' : code === 'T2' ? '二号桌' : code,
  seatCount, seats: Array.from({ length: seatCount }, (_, i) => ({ seatNo: i + 1, status: 0 })) })

test('customer table list includes all unique legal codes in stable natural order', () => {
  assert.deepEqual(customerTables([table('T10'), table('T3'), table('T2'), table('T1'), table('BAR-1', 9, 99)]).map(t => t.tableCode), ['BAR-1', 'T1', 'T2', 'T3', 'T10'])
  assert.deepEqual(customerTables([table('T1'), table('T1'), table('T2')]), [])
  assert.deepEqual(customerTables([table('T1', 9, 1), table('T2', 9, 1)]), [])
  assert.deepEqual(customerTables([table('t3')]), [])
  assert.deepEqual(customerTables([table('ABCDEFGHIJKLMNOPQ')]), [])
  assert.deepEqual(customerTables(null), [])
  const warning = '检测到9号以外的历史座位，超出位置已隐藏，请人工核对'
  const warned = table('T4'); warned.seatConfigWarning = warning
  assert.equal(customerTables([warned])[0].seatConfigWarning, warning, 'table normalization preserves the server warning field')
})

test('seat numbers are fixed clockwise and use exact server states without assuming missing means empty', () => {
  const input = table()
  input.seats[0] = { seatNo: '1', status: '1', nickname: '测试会员' }
  input.seats[1].status = '0'
  input.seats[2].status = null
  input.seats[3].status = 2
  input.seats.splice(4, 1)
  const seats = tableSeats(input)
  assert.deepEqual(seats.map(s => s.seatNo), [1, 2, 3, 4, 5, 6, 7, 8, 9])
  assert.equal(seats[0].state, 'occupied'); assert.equal(seats[0].nickname, '测试会员')
  assert.equal(seats[1].state, 'empty')
  for (const n of [3, 4, 5]) assert.equal(seats[n - 1].state, 'unknown')
  assert.equal(tableSummary(input).unknown, 3)
  assert.ok(seats[0].x > 50 && seats[8].x < 50)
})

test('duplicate seats are unknown, out-of-range rows never create extra seats, stale data never counts as free', () => {
  const input = table()
  input.seats.push({ seatNo: 1, status: 0 }, { seatNo: 10, status: 0 })
  assert.equal(tableSeats(input).length, 9)
  assert.equal(tableSeats(input)[0].state, 'unknown')
  assert.ok(tableSeats(input, true).every(s => s.state === 'unknown'))
  assert.equal(tableSummary(input, true).label, '座位待核对')
  assert.equal(tableSummary(table()).label, '0 / 9 已入座')
  assert.deepEqual(tableSeats(null), [])
})

test('non-nine tables expose only configured seat numbers and preserve unknown states', () => {
  const six = table('T3', 6)
  six.seats[1].status = 1
  six.seats[4].status = null
  const seats = tableSeats(six)
  assert.deepEqual(seats.map(seat => seat.seatNo), [1, 2, 3, 4, 5, 6])
  assert.ok(seats.every(seat => seat.x === undefined && seat.y === undefined))
  assert.equal(seats[1].state, 'occupied')
  assert.equal(seats[4].state, 'unknown')
  assert.deepEqual(tableSummary(six), { occupied: 1, unknown: 1, count: 6, label: '座位待核对' })
  const sixFromApi = { ...six }; delete sixFromApi.seatCount
  assert.equal(tableSeats(sixFromApi).length, 6, 'API seat rows provide the configured count when seatCount is absent')
  const tenFromApi = table('T10', 10); delete tenFromApi.seatCount
  const twentyFromApi = table('T20', 20); delete twentyFromApi.seatCount
  assert.deepEqual(tableSeats(tenFromApi), [], 'legacy API layouts above nine are unknown and expose no seats')
  assert.deepEqual(tableSeats(twentyFromApi), [], 'legacy API layouts above nine are unknown and expose no seats')
  assert.deepEqual(tableSeats(table('T10', 10)), [], 'explicit seat counts above nine are unavailable')
  const duplicate = table('T3', 6); duplicate.seats[5].seatNo = 1
  assert.ok(tableSeats(duplicate).every(seat => seat.state === 'unknown'))
})

test('server seat configuration warning contract fails closed without rendering unknown payloads', () => {
  const warning = '检测到9号以外的历史座位，超出位置已隐藏，请人工核对'
  for (const value of [null, '', undefined]) {
    const configured = table(); configured.seatConfigWarning = value
    assert.equal(tableSeats(configured).filter(seat => seat.state === 'empty').length, 9)
    assert.equal(tableSummary(configured).unknown, 0)
  }
  for (const value of [warning, false, true, 0, {}, []]) {
    const configured = table(); configured.seatConfigWarning = value
    assert.equal(tableSeats(configured).filter(seat => seat.state === 'unknown').length, 9)
    assert.equal(tableSummary(configured).label, '座位待核对')
  }
})

test('seat cards, table edge and dealer have clear separation across phone widths', () => {
  const source = readFileSync(new URL('../components/bar/BarTables.vue', import.meta.url), 'utf8')
  const css = source.split('<style>')[1].split('</style>')[0]
  const baseCss = css.split('@media')[0]
  const block = selector => baseCss.slice(baseCss.indexOf(selector + '{') + selector.length + 1).split('}')[0]
  const value = (selector, prop) => Number(block(selector).match(new RegExp('(?:^|;)' + prop + ':([0-9.]+)'))[1])
  for (const viewport of [320, 346, 360, 361, 365, 366, 375, 376, 390, 393, 402, 412, 414, 430]) {
    const width = viewport - 48, height = viewport <= 360 ? 380 : value('.table-scene', 'height')
    const seatHeight = viewport <= 360 ? 76 : value('.bar-tables .table-seat', 'height')
    const halfWidth = value('.bar-tables .table-seat', 'width') / 2
    const boxes = tableSeats(table()).map(seat => ({ left: width * (seat.x - halfWidth) / 100, right: width * (seat.x + halfWidth) / 100,
      top: height * seat.y / 100 - seatHeight / 2, bottom: height * seat.y / 100 + seatHeight / 2 }))
    const feltWidth = Math.min(width * value('.table-felt', 'width') / 100, value('.table-felt', 'max-width'))
    const feltCenter = width * value('.table-felt', 'left') / 100
    const felt = { left: feltCenter - feltWidth / 2, right: feltCenter + feltWidth / 2,
      top: height * value('.table-felt', 'top') / 100, bottom: height * (value('.table-felt', 'top') + value('.table-felt', 'height')) / 100 }
    const dealer = { left: (width - value('.table-dealer', 'width')) / 2, right: (width + value('.table-dealer', 'width')) / 2,
      top: height * value('.table-dealer', 'top') / 100, bottom: height * value('.table-dealer', 'top') / 100 + value('.table-dealer', 'height') }
    assert.ok(felt.bottom - felt.top > felt.right - felt.left, 'table ellipse remains portrait')
    const gap = (a, b) => Math.max(a.left - b.right, b.left - a.right, a.top - b.bottom, b.top - a.bottom)
    assert.ok(gap(felt, dealer) >= 8, `${viewport}px dealer must clear table edge`)
    for (const box of boxes) {
      assert.ok(box.left >= 0 && box.right <= width && box.top >= 0 && box.bottom <= height)
      assert.ok(gap(box, felt) >= 8, `${viewport}px seat must clear table edge`)
      assert.ok(gap(box, dealer) >= 8, `${viewport}px seat must clear dealer`)
    }
    for (let i = 0; i < boxes.length; i++) for (let j = i + 1; j < boxes.length; j++) {
      assert.ok(gap(boxes[i], boxes[j]) >= 8, `${viewport}px seats need at least 8px separation`)
    }
  }
})

test('single-screen layout fits the reference sizes with adaptive table grids and 44px controls', () => {
  const source = readFileSync(new URL('../components/bar/BarTables.vue', import.meta.url), 'utf8')
  const css = source.split('<style>')[1].split('</style>')[0]
  const rule = (selector, first = false) => {
    const start = first ? css.indexOf(selector + '{') : css.lastIndexOf(selector + '{')
    assert.notEqual(start, -1, `${selector} must define the single-screen layout`)
    return css.slice(start + selector.length + 1).split('}')[0]
  }
  const percent = (selector, property, first = false) => Number(rule(selector, first).match(new RegExp('(?:^|;)' + property + ':([0-9.]+)%'))[1])
  const pixels = (selector, property, first = false) => Number(rule(selector, first).match(new RegExp('(?:^|;)' + property + ':([0-9.]+)px'))[1])
  const gap = (a, b) => Math.max(a.left - b.right, b.left - a.right, a.top - b.bottom, b.top - a.bottom)
  assert.match(rule('.table-tabs--grid'), /grid-template-columns:repeat\(4,minmax\(0,1fr\)\)/)
  assert.match(rule('.table-tabs--three'), /grid-template-columns:repeat\(3,minmax\(0,1fr\)\)/)
  assert.match(rule('.bar-tables--single .table-tabs-scroll'), /width:100%/)
  assert.match(rule('.bar-tables--single .table-tabs-scroll'), /max-height:104px/)
  assert.match(rule('.bar-tables--single .table-toolbar'), /position:relative/)
  assert.equal(pixels('.bar-tables .table-icon-button', 'width', true), 44)
  assert.equal(pixels('.bar-tables .table-icon-button', 'height', true), 44)
  const seatWidth = percent('.bar-tables--single .table-seat', 'width', true)
  assert.equal(seatWidth, 17.5)
  assert.equal(percent('.bar-tables--single .table-felt', 'width'), 40)
  assert.equal(percent('.bar-tables--single .table-felt', 'height'), 44)

  for (const [viewportWidth, viewportHeight, sceneHeight] of [[320, 568, 300], [375, 667, 300], [390, 844, 320]]) {
    const width = viewportWidth - 48
    const seatHeight = viewportHeight <= 740 ? 50 : pixels('.bar-tables--single .table-seat', 'height', true)
    const boxes = tableSeats(table()).map(seat => ({
      left: width * (seat.x - seatWidth / 2) / 100,
      right: width * (seat.x + seatWidth / 2) / 100,
      top: sceneHeight * seat.y / 100 - seatHeight / 2,
      bottom: sceneHeight * seat.y / 100 + seatHeight / 2,
    }))
    const feltWidth = width * percent('.bar-tables--single .table-felt', 'width') / 100
    const felt = { left: width * (50 - percent('.bar-tables--single .table-felt', 'width') / 2) / 100,
      right: width * (50 + percent('.bar-tables--single .table-felt', 'width') / 2) / 100,
      top: sceneHeight * percent('.bar-tables--single .table-felt', 'top') / 100,
      bottom: sceneHeight * (percent('.bar-tables--single .table-felt', 'top') + percent('.bar-tables--single .table-felt', 'height')) / 100 }
    const dealerWidth = pixels('.bar-tables--single .table-dealer', 'width')
    const dealerHeight = pixels('.bar-tables--single .table-dealer', 'height')
    const dealer = { left: (width - dealerWidth) / 2, right: (width + dealerWidth) / 2,
      top: sceneHeight * percent('.bar-tables--single .table-dealer', 'top') / 100,
      bottom: sceneHeight * percent('.bar-tables--single .table-dealer', 'top') / 100 + dealerHeight }
    assert.ok(felt.bottom - felt.top > feltWidth, `${viewportWidth}x${viewportHeight}px felt remains slightly portrait`)
    assert.ok(width * seatWidth / 100 >= 44 && seatHeight >= 44, `${viewportWidth}x${viewportHeight}px seats remain easy to tap`)
    assert.ok(gap(felt, dealer) >= 8, `${viewportWidth}x${viewportHeight}px dealer clears the felt`)
    for (const box of boxes) {
      assert.ok(box.left >= 0 && box.right <= width && box.top >= 0 && box.bottom <= sceneHeight, `${viewportWidth}x${viewportHeight}px seat stays inside the scene`)
      assert.ok(gap(box, felt) >= 8, `${viewportWidth}x${viewportHeight}px seat clears the felt`)
      assert.ok(gap(box, dealer) >= 8, `${viewportWidth}x${viewportHeight}px seat clears the dealer`)
    }
    for (let i = 0; i < boxes.length; i++) for (let j = i + 1; j < boxes.length; j++) {
      assert.ok(gap(boxes[i], boxes[j]) >= 8, `${viewportWidth}x${viewportHeight}px seats do not overlap`)
    }
    for (const count of [3, 7, 12]) {
      const columns = count === 3 ? 3 : 4
      const tabWidth = (width - (columns - 1) * 8) / columns
      assert.ok(tabWidth >= 44, `${viewportWidth}px choices for ${count} tables retain 44px touch width`)
      const rows = Math.ceil(count / columns)
      const panelHeight = Math.min(104, rows * 44 + (rows - 1) * 8)
      assert.ok(panelHeight <= 104, 'many tables stay inside the bounded choice area')
      const pageHeight = 56 + 2 + panelHeight + 4 + 300 + 20 + 30 + 44 + 8
      assert.ok(pageHeight <= viewportHeight, `${viewportWidth}x${viewportHeight}px layout does not need whole-page vertical scrolling`)
    }
  }
})

test('actual Vue table component preserves selection, refreshes seat state, and only emits scan navigation', async () => {
  const require = createRequire(import.meta.url)
  const Vue = require('vue')
  const compiler = require('@vue/compiler-sfc')
  const source = readFileSync(new URL('../components/bar/BarTables.vue', import.meta.url), 'utf8')
  const { descriptor } = compiler.parse(source)
  const compiled = compiler.compileScript(descriptor, { id: 'table-test', inlineTemplate: true, genDefaultAs: '__sfc', templateOptions: { compilerOptions: { isCustomElement: tag => ['view', 'text', 'image'].includes(tag) } } })
  const code = compiled.content.replace(/import\s*\{([^}]+)\}\s*from\s*['"]vue['"]/g,
    (_, names) => `const {${names.replace(/\bas\b/g, ':')}} = Vue`)
    .replace(/import\s*\{([^}]+)\}\s*from\s*['"]\.\.\/\.\.\/utils\/table-seats\.js['"]/g,
      (_, names) => `const {${names}} = seatHelpers`)
  const themedCode = code.replace(/import\s*\{([^}]+)\}\s*from\s*['"]\.\.\/\.\.\/config\/brand-theme\.js['"]/g, (_, names) => `const {${names}} = brandHelpers`)
  const Component = new Function('Vue', 'seatHelpers', 'brandHelpers', `${themedCode};return __sfc`)(Vue, seatHelpers, brandHelpers)
  const node = type => ({ type, props: {}, children: [], parent: null, text: '' })
  const renderer = Vue.createRenderer({
    createElement: node, createText: text => ({ ...node('#text'), text }), createComment: text => ({ ...node('#comment'), text }),
    setText: (n, text) => { n.text = text }, setElementText: (n, text) => { n.text = text; n.children = [] },
    patchProp: (n, key, _old, value) => { n.props[key] = value },
    parentNode: n => n.parent, nextSibling: n => n.parent?.children[n.parent.children.indexOf(n) + 1] || null,
    insert(n, parent, anchor) { if (n.parent) n.parent.children.splice(n.parent.children.indexOf(n), 1); const i = anchor ? parent.children.indexOf(anchor) : -1; parent.children.splice(i < 0 ? parent.children.length : i, 0, n); n.parent = parent },
    remove(n) { if (n.parent) n.parent.children.splice(n.parent.children.indexOf(n), 1) },
    insertStaticContent(content, parent, anchor) { const n = node('#static'); n.text = content; n.parent = parent; const i = anchor ? parent.children.indexOf(anchor) : -1; parent.children.splice(i < 0 ? parent.children.length : i, 0, n); return [n, n] },
  })
  const firstTable = table(); firstTable.seats[0].status = 1
  const props = Vue.reactive({ singleScreen: true, battles: { tables: [firstTable, table('T2')] }, loading: false, failed: false, shopId: 1001 })
  const events = [], root = node('root')
  const App = { setup: () => () => Vue.h(Component, { ...props, onNavigate: route => events.push(route), onRefresh: () => events.push('refresh') }) }
  const app = renderer.createApp(App); app.mount(root)
  const all = () => { const result = []; const visit = n => { result.push(n); n.children.forEach(visit) }; visit(root); return result }
  const byClass = cls => all().filter(n => String(n.props.class || '').split(' ').includes(cls))
  try {
    assert.equal(byClass('table-seat').length, 9)
    assert.equal(byClass('table-seat--occupied').length, 1)
    assert.equal(byClass('table-seat--occupied')[0].children.filter(n => n.props.class === 'table-seat-occupied').length, 0,
      'a member without a nickname must not repeat the occupied label')
    assert.equal(byClass('bar-tables--single').length, 1)
    assert.equal(byClass('table-admission-note').length, 0, 'compact mode has one admission instruction')
    assert.match(byClass('table-seat-detail')[0].children[0].text, /本桌码核验入场券/)
    assert.equal(byClass('table-heading-title')[0].text, '一号桌')
    assert.equal(byClass('table-heading-status')[0].text, '1 / 9 已入座', 'header shows the API occupancy summary')
    assert.equal(byClass('table-icon-button').length, 2)
    assert.equal(byClass('table-tab-status')[0].text, '1/9')
    assert.equal(all().some(n => n.text.includes('比赛')), false, 'the table page does not invent a competition state')
    byClass('table-icon-button')[0].props.onClick(); assert.deepEqual(events, ['refresh']); events.length = 0
    byClass('table-icon-button')[1].props.onClick(); assert.deepEqual(events, ['scan']); events.length = 0
    const warnedTable = table()
    const serverWarning = '检测到9号以外的历史座位，超出位置已隐藏，请人工核对'
    warnedTable.seatConfigWarning = serverWarning
    props.battles = { tables: [warnedTable] }; await Vue.nextTick()
    assert.match(byClass('table-tab-status')[0].text, /待核对/)
    assert.match(byClass('table-heading-status')[0].text, /待核对/)
    assert.match(byClass('table-config-warning')[0].text, /座位配置待核对/)
    assert.equal(byClass('table-seat--unknown').length, 9, 'filtered legacy seats are not presented as free')
    assert.match(byClass('table-seat-detail')[0].children[0].text, /暂不可用于入座/)
    assert.equal(byClass('table-scan-button')[0].props.disabled, true, 'filtered legacy capacity warning must keep admission closed')
    assert.equal(all().some(n => n.text.includes(serverWarning)), false, 'untrusted warning payload is never rendered as UI copy')
    events.length = 0
    byClass('table-icon-button')[1].props.onClick()
    byClass('table-scan-button')[0].props.onClick()
    assert.deepEqual(events, [], 'a historical over-nine warning cannot navigate to scanning')
    const malformedWarningTable = table()
    malformedWarningTable.seatConfigWarning = false
    props.battles = { tables: [malformedWarningTable] }; await Vue.nextTick()
    assert.equal(byClass('table-config-warning').length, 1, 'unknown non-null warning types fail closed')
    assert.equal(byClass('table-scan-button')[0].props.disabled, true)
    const unconfiguredWarningTable = table()
    unconfiguredWarningTable.seatConfigWarning = serverWarning
    unconfiguredWarningTable.seatCount = 0
    unconfiguredWarningTable.seats = []
    props.battles = { tables: [unconfiguredWarningTable] }; await Vue.nextTick()
    assert.equal(byClass('table-tab-status')[0].text, '待核对', 'warning tables without usable seats never show 0/0')
    assert.equal(byClass('table-scan-button')[0].props.disabled, true)
    props.battles = { tables: [firstTable, table('T2')] }; await Vue.nextTick()
    byClass('table-tab')[1].props.onClick(); await Vue.nextTick()
    assert.match(byClass('table-tab--active')[0].children[0].text, /二号桌/)
    byClass('table-seat')[0].props.onClick(); await Vue.nextTick()
    assert.equal(events.length, 0, 'seat inspection cannot create admission or navigation')
    const updated = table('T2'); updated.seats[0] = { seatNo: 1, status: 1, nickname: '测试会员' }
    props.battles = { tables: [table(), updated] }; await Vue.nextTick()
    assert.equal(byClass('table-seat--occupied').length, 1)
    assert.match(byClass('table-tab--active')[0].children[0].text, /二号桌/)
    props.loading = true; await Vue.nextTick()
    assert.equal(byClass('table-seat--unknown').length, 9)
    byClass('table-scan-button')[0].props.onClick(); assert.deepEqual(events, [])
    props.loading = false; props.failed = true; await Vue.nextTick()
    assert.equal(byClass('table-seat--unknown').length, 9)
    byClass('table-scan-button')[0].props.onClick(); assert.deepEqual(events, [])
    props.failed = false; await Vue.nextTick()
    byClass('table-scan-button')[0].props.onClick(); assert.deepEqual(events, ['scan'])
    const sixSeatTable = table('T3', 6)
    sixSeatTable.seats[0].status = 1
    sixSeatTable.seats[5].status = null
    props.battles = { tables: [sixSeatTable, table(), updated] }; await Vue.nextTick()
    assert.deepEqual(byClass('table-tab').map(n => n.children[0].text), ['一号桌', '二号桌', 'T3'])
    assert.equal(byClass('table-tabs--grid').length, 1)
    assert.equal(byClass('table-tabs--three').length, 1)
    assert.equal(byClass('table-tabs-scroll--grid').length, 1)
    assert.match(source, /class="table-tabs-scroll"/)
    assert.match(source, /\.table-tabs-scroll\{[^}]*overflow-x:auto/)
    byClass('table-tab')[2].props.onClick(); await Vue.nextTick()
    assert.equal(byClass('table-scene').length, 0, 'non-nine tables do not use the fixed ellipse')
    assert.equal(byClass('table-seat-grid').length, 1)
    assert.equal(byClass('table-seat').length, 6)
    assert.equal(byClass('table-seat--occupied').length, 1)
    assert.equal(byClass('table-seat--unknown').length, 1)
    assert.ok(byClass('table-seat').every(n => !n.props.style || (n.props.style.left === undefined && n.props.style.top === undefined)))
    const sevenTables = [table(), updated, sixSeatTable, table('T4'), table('T5'), table('T6'), table('T10', 10)]
    props.battles = { tables: sevenTables }; await Vue.nextTick()
    assert.equal(byClass('table-tab').length, 7)
    assert.equal(byClass('table-tabs--grid').length, 1)
    assert.equal(byClass('table-tabs--three').length, 0)
    assert.equal(byClass('table-tabs-scroll--grid').length, 1, 'additional rows stay inside the bounded tab panel')
    events.length = 0
    byClass('table-tab')[6].props.onClick(); await Vue.nextTick()
    assert.equal(byClass('table-seat').length, 0, 'legacy ten-seat config displays no guest seats')
    assert.match(byClass('table-unavailable')[0].text, /配置待核对/)
    assert.equal(byClass('table-scan-button')[0].props.disabled, true, 'unknown legacy config cannot start admission')
    byClass('table-scan-button')[0].props.onClick(); assert.deepEqual(events, [])
    byClass('table-tab')[1].props.onClick(); await Vue.nextTick()
    // Theme updates must preserve the selected table, seat state and navigation contract.
    const positions = byClass('table-seat').map(n => JSON.stringify(n.props.style))
    props.theme = { name: '换肤验收', assets: { logo: '/static/test-logo.png', felt: '' }, colors: { gold: '#ffffff' }, components: { table: { seatRadius: '4px', textureOpacity: 0 } } }; await Vue.nextTick()
    assert.match(byClass('table-tab--active')[0].children[0].text, /二号桌/)
    assert.equal(byClass('table-seat--occupied').length, 1)
    assert.deepEqual(byClass('table-seat').map(n => JSON.stringify(n.props.style)), positions)
    assert.equal(byClass('table-texture').length, 0)
    assert.equal(byClass('table-wordmark')[0].props.src, '/static/test-logo.png')
    assert.equal(byClass('bar-tables')[0].props.style['--gold'], '#ffffff')
    assert.equal(byClass('bar-tables')[0].props.style['--brand-seat-radius'], '4px')
    assert.equal(brandHelpers.riverTheme.colors.gold, '#f1d99a')
    props.shopId = 2002; await Vue.nextTick()
    assert.match(byClass('table-tab--active')[0].children[0].text, /一号桌/)
    props.singleScreen = false; await Vue.nextTick()
    assert.equal(byClass('bar-tables--single').length, 0)
    assert.equal(byClass('table-admission-note').length, 1)
  } finally { app.unmount() }
})
