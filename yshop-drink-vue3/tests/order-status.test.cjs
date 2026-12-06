const { test } = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const vm = require('node:vm')
const ts = require('typescript')

function loadOrderStatus() {
  const source = fs.readFileSync(path.join(__dirname, '../src/utils/orderStatus.ts'), 'utf8')
  const code = ts.transpileModule(source, {
    compilerOptions: { target: ts.ScriptTarget.ES2020, module: ts.ModuleKind.CommonJS }
  }).outputText
  const context = vm.createContext({ exports: {} })
  vm.runInContext(code, context)
  return context.exports
}

test('statusCodeOf prefers the server code when it is a known stable code', () => {
  const { statusCodeOf } = loadOrderStatus()
  for (const code of ['DELETED', 'UNPAID', 'PAID_UNSHIPPED', 'SHIPPED', 'TO_REVIEW', 'COMPLETED', 'REFUNDING', 'REFUNDED', 'UNKNOWN']) {
    assert.equal(statusCodeOf({ statusCode: code, statusStr: '未支付' }), code)
  }
})

test('statusCodeOf falls back to the legacy Chinese label for old responses', () => {
  const { statusCodeOf } = loadOrderStatus()
  const legacy = [
    ['已删除', 'DELETED'],
    ['未支付', 'UNPAID'],
    ['未发货', 'PAID_UNSHIPPED'],
    ['待收货', 'SHIPPED'],
    ['待评价', 'TO_REVIEW'],
    ['已完成', 'COMPLETED'],
    ['退款中', 'REFUNDING'],
    ['已退款', 'REFUNDED'],
  ]
  for (const [label, code] of legacy) {
    assert.equal(statusCodeOf({ statusStr: label }), code)
    assert.equal(statusCodeOf({ statusStr: ` ${label} ` }), code)
  }
})

test('statusCodeOf never trusts unknown codes or labels and defaults to UNKNOWN', () => {
  const { statusCodeOf } = loadOrderStatus()
  assert.equal(statusCodeOf({ statusCode: 1, statusStr: '未支付' }), 'UNPAID')
  assert.equal(statusCodeOf({ statusCode: 'HACKED', statusStr: '未支付' }), 'UNPAID')
  assert.equal(statusCodeOf({ statusStr: '' }), 'UNKNOWN')
  assert.equal(statusCodeOf({ statusStr: '诡异状态' }), 'UNKNOWN')
  assert.equal(statusCodeOf({}), 'UNKNOWN')
  assert.equal(statusCodeOf(null), 'UNKNOWN')
  assert.equal(statusCodeOf(undefined), 'UNKNOWN')
})
