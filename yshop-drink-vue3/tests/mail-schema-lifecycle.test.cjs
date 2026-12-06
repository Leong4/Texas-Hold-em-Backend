const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const vm = require('node:vm')
const test = require('node:test')
const ts = require('typescript')
const { reactive, ref } = require('vue')

function loadSchema(relativePath, getSimpleMailAccountList) {
  const source = fs.readFileSync(path.join(__dirname, '../src/views/system/mail', relativePath), 'utf8')
  const { outputText } = ts.transpileModule(source, {
    compilerOptions: { target: ts.ScriptTarget.ES2020, module: ts.ModuleKind.CommonJS },
  })
  const exports = {}
  vm.runInNewContext(outputText, {
    exports, reactive, ref, required: { required: true }, DICT_TYPE: {},
    useCrudSchemas: (schemas) => ({ allSchemas: schemas }),
    require: (name) => {
      if (name === '@/api/system/mail/account') return { getSimpleMailAccountList }
      if (name === '@/utils/formatTime') return { dateFormatter: () => '' }
      throw new Error(`Unexpected schema dependency ${name}`)
    },
  })
  return exports
}

test('mail template account selectors share the page request and resolve table labels', async () => {
  let calls = 0
  const accounts = [{ id: 7, mail: 'fixture@example.invalid' }]
  const { useMailTemplateSchemas } = loadSchema('template/template.data.ts', async () => {
    calls += 1
    if (calls === 1) throw new Error('synthetic request failure')
    return accounts
  })
  assert.equal(calls, 0)
  const column = useMailTemplateSchemas().allSchemas.find(({ field }) => field === 'accountId')
  const failedSearch = column.search.api()
  assert.equal(column.form.api(), failedSearch)
  assert.equal((await failedSearch).length, 0)
  assert.equal(calls, 1)
  const newPage = useMailTemplateSchemas().allSchemas.find(({ field }) => field === 'accountId')
  const search = newPage.search.api()
  assert.equal(newPage.form.api(), search)
  assert.deepEqual(await search, accounts)
  assert.equal(calls, 2)
  assert.equal(newPage.formatter({}, {}, 7), accounts[0].mail)
  assert.equal(newPage.formatter({}, {}, 99), undefined)
})

test('mail log schema import stays idle and the search uses the current account options', async () => {
  let calls = 0
  const accounts = [{ id: 8, mail: 'log-fixture@example.invalid' }]
  const { useMailLogSchemas } = loadSchema('log/log.data.ts', async () => {
    calls += 1
    return accounts
  })
  assert.equal(calls, 0)
  const column = useMailLogSchemas().allSchemas.find(({ field }) => field === 'accountId')
  assert.deepEqual(await column.search.api(), accounts)
  assert.equal(calls, 1)
})
