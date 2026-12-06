import assert from 'node:assert/strict'
import test from 'node:test'
import fs from 'node:fs'
import vm from 'node:vm'
import { computed, reactive } from 'vue'
import { customerTables } from '../utils/table-seats.js'

// Run the production lifecycle block with an isolated clock and no network/API.
const source = fs.readFileSync(new URL('../components/bar/BarPage.vue', import.meta.url), 'utf8')
const start = source.indexOf('const LIVE_POLL_INTERVAL_MS')
const end = source.indexOf('onPullDownRefresh(', start)
assert.ok(start > 0 && end > start, 'page polling lifecycle must be present')

function pageClock(page, onRefresh = () => undefined) {
  const hooks = {}, timers = new Map(), calls = []
  const loading = { value: false }
  let nextId = 0
  vm.runInNewContext(source.slice(start, end), {
    props: { page },
    loading,
    refresh: options => { calls.push(options); return onRefresh(options) },
    onShow: hook => { hooks.show = hook },
    onHide: hook => { hooks.hide = hook },
    onUnload: hook => { hooks.unload = hook },
    setInterval: (callback, interval) => { const id = nextId++; timers.set(id, { callback, interval }); return id },
    clearInterval: id => timers.delete(id),
  })
  return { hooks, timers, calls, loading }
}

for (const page of ['tables', 'ranks']) {
  test(`${page} refreshes on entry, polls silently once, and stops while hidden`, () => {
    const h = pageClock(page)
    h.hooks.show()
    assert.equal(h.calls.length, 1)
    assert.equal(h.calls[0], undefined)
    h.hooks.show()
    assert.equal(h.timers.size, 1, 'repeated onShow must not duplicate timers')
    const tick = [...h.timers.values()][0]
    assert.equal(tick.interval, page === 'tables' ? 60000 : 30000)
    tick.callback()
    assert.equal(h.calls.at(-1).silent, true)
    h.hooks.hide()
    assert.equal(h.timers.size, 0, 'timer id zero must also be cleared')
    h.hooks.show()
    assert.equal(h.timers.size, 1)
    h.hooks.unload()
    assert.equal(h.timers.size, 0)
  })
}

test('unrelated pages refresh on entry without background polling', () => {
  for (const page of ['home', 'menu', 'member', 'warehouse']) {
    const h = pageClock(page)
    h.hooks.show()
    assert.equal(h.calls.length, 1)
    assert.equal(h.timers.size, 0)
    h.hooks.hide()
    h.hooks.unload()
  }
})

test('slow table refresh skips subsequent ticks and never rearms a hidden page', async () => {
  let finish
  const pending = new Promise(resolve => { finish = resolve })
  const h = pageClock('tables', options => options?.silent ? pending : undefined)
  h.hooks.show()
  const tick = [...h.timers.values()][0].callback
  const first = tick()
  assert.equal(h.calls.length, 2)
  await tick()
  await tick()
  assert.equal(h.calls.length, 2, 'a slow refresh must not accumulate more requests')
  h.hooks.hide()
  finish()
  await first
  assert.equal(h.timers.size, 0, 'finishing a request must not restart a hidden page timer')
  h.hooks.show()
  await [...h.timers.values()][0].callback()
  assert.equal(h.calls.length, 4, 'polling can continue after the previous request finishes')
  h.hooks.unload()
})

test('polling waits for a normal page refresh before issuing another request', async () => {
  const h = pageClock('tables')
  h.hooks.show()
  const tick = [...h.timers.values()][0].callback
  h.loading.value = true
  await tick()
  assert.equal(h.calls.length, 1)
  h.loading.value = false
  await tick()
  assert.equal(h.calls.length, 2)
  h.hooks.unload()
})

test('home table count includes occupied tables and reflects added API tables', () => {
  const component = fs.readFileSync(new URL('../components/bar/BarExperience.vue', import.meta.url), 'utf8')
  const countExpression = component.match(/^const tables=computed\([^\n]+$/m)?.[0]
  assert.ok(countExpression)
  const props = reactive({ data: { battles: { tables: [
    { id: 1, tableCode: 'T1', status: 0 },
    { id: 2, tableCode: 'T2', status: 1 },
  ] } } })
  const context = { props, computed, customerTables }
  vm.runInNewContext(`${countExpression}; this.result = tables`, context)
  assert.equal(context.result.value.length, 2, 'occupied status must not hide a table')
  props.data.battles.tables.push({ id: 3, tableCode: 'T3', status: 1 })
  assert.equal(context.result.value.length, 3)
  props.data.battles.tables[0].status = 1
  assert.equal(context.result.value.length, 3, 'changing occupancy does not change the configured table count')
})
