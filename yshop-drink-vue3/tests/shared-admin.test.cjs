const { test } = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const vm = require('node:vm')
const ts = require('typescript')
const vue = require('vue')

function execute(file, names, globals = {}) {
  let source = fs.readFileSync(path.join(__dirname, '../src', file), 'utf8')
  source = source.includes('<script') ? source.match(/<script[^>]*>([\s\S]*?)<\/script>/)[1] : source
  source = source.replace(/^import .*$/gm, '')
  const js = ts.transpileModule(source + `\nthis.subject = { ${names.join(', ')} }`, {
    compilerOptions: { target: ts.ScriptTarget.ES2020, module: ts.ModuleKind.CommonJS }
  }).outputText
  const ctx = vm.createContext({ ...vue, exports: {}, ...globals })
  vm.runInContext(js, ctx)
  return ctx.subject
}

for (const file of ['UploadFile', 'UploadImgs']) {
  function uploadHarness() {
    const updates = [], errors = [], successes = []
    const props = vue.reactive({ modelValue: ['old.png'], fileType: ['png'], fileSize: 5, limit: 5 })
    const s = execute(`components/UploadFile/src/${file}.vue`,
      [file === 'UploadFile' ? 'handleFileSuccess' : 'uploadSuccess', 'fileList', 'handleRemove'], {
        propTypes: new Proxy({}, { get: (_, key) => key === 'oneOfType' ? () => ({ isRequired: true }) : { def: () => ({}) } }),
        defineOptions: () => {}, defineProps: () => props,
        defineEmits: () => (...args) => { updates.push(args); props.modelValue = args[1] },
        useMessage: () => ({ error: (s) => errors.push(s), success: (s) => successes.push(s) }),
        useUpload: () => ({}), isString: (v) => typeof v === 'string', ElNotification: () => {}
      })
    return { s, updates, errors, successes, success: s.handleFileSuccess || s.uploadSuccess }
  }

  test(`${file}: success updates only its uid and emits no pending uploads`, () => {
    const h = uploadHarness()
    h.s.fileList.value.push({ uid: 2, name: 'pending.png', status: 'uploading' },
      { uid: 3, name: 'done.png', status: 'success' })
    h.success({ data: 'new.png' }, { uid: 3 })
    assert.equal(h.s.fileList.value.length, 3)
    assert.equal(h.s.fileList.value[0].url, 'old.png')
    assert.equal(h.s.fileList.value[1].url, undefined)
    assert.equal(h.s.fileList.value[2].url, 'new.png')
    assert.deepEqual(Array.from(h.updates.at(-1)[1]), ['old.png', 'new.png'])
  })

  test(`${file}: an invalid uploaded response cannot leak its blob URL into later saves`, () => {
    const h = uploadHarness()
    h.s.fileList.value.push({ uid: 2, url: 'blob:pending', status: 'success' },
      { uid: 3, name: 'valid.png', status: 'uploading' })
    h.success({ data: {} }, { uid: 2 })
    h.success({ data: 'valid.png' }, { uid: 3 })
    assert.deepEqual(Array.from(h.updates.at(-1)[1]), ['old.png', 'valid.png'])
  })

  test(`${file}: v-model echoes preserve the other in-flight uid and both results`, async () => {
    const h = uploadHarness()
    h.s.fileList.value.push({ uid: 2, name: 'a.png', status: 'uploading' },
      { uid: 3, name: 'b.png', status: 'uploading' })
    h.success({ data: 'a.png' }, { uid: 2 })
    await vue.nextTick()
    assert.equal(h.s.fileList.value.some((f) => f.uid === 3), true)
    h.success({ data: 'b.png' }, { uid: 3 })
    await vue.nextTick()
    assert.deepEqual(Array.from(h.updates.at(-1)[1]), ['old.png', 'a.png', 'b.png'])
  })

  test(`${file}: removing a same-name file keeps the other uid and syncs the model`, () => {
    const h = uploadHarness()
    h.s.fileList.value.push({ uid: 2, name: 'same.png', url: 'a.png' },
      { uid: 3, name: 'same.png', url: 'b.png' })
    h.s.handleRemove({ uid: 3, name: 'same.png', url: 'b.png' })
    assert.equal(h.s.fileList.value.some((f) => f.uid === 2), true)
    assert.equal(h.s.fileList.value.some((f) => f.uid === 3), false)
    assert.deepEqual(Array.from(h.updates.at(-1)[1]), ['old.png', 'a.png'])
  })

  test(`${file}: removing one duplicate URL and name keeps the other uid`, () => {
    const h = uploadHarness()
    h.s.fileList.value.push({ uid: 2, name: 'same.png', url: 'same.png', status: 'success' },
      { uid: 3, name: 'same.png', url: 'same.png', status: 'success' })
    h.s.handleRemove({ uid: 3, name: 'same.png', url: 'same.png' })
    assert.equal(h.s.fileList.value.length, 2)
    assert.equal(h.s.fileList.value.some((file) => file.uid === 2), true)
    assert.equal(h.s.fileList.value.some((file) => file.uid === 3), false)
    assert.deepEqual(Array.from(h.updates.at(-1)[1]), ['old.png', 'same.png'])
  })

  test(`${file}: removed upload or invalid response never deletes another file`, () => {
    const h = uploadHarness()
    h.success({ data: 'missing.png' }, { uid: 999 })
    h.success({ data: {} }, { uid: 999 })
    assert.equal(h.s.fileList.value.length, 1)
    assert.equal(h.s.fileList.value[0].url, 'old.png')
    assert.equal(h.updates.length, 0)
    assert.equal(h.successes.length, 0)
    assert.equal(h.errors.length, 1)
  })
}

test('tag title update and left/right operations use the active route', () => {
  const currentRoute = vue.ref({ path: '/orders', meta: { title: 'Orders' } })
  const old = { path: '/orders', meta: { title: 'Orders', affix: true } }
  const calls = []
  const store = { getVisitedViews: [old], updateVisitedView: (v) => calls.push(v),
    delLeftViews: (v) => calls.push(v) }
  const { useTagsView } = execute('hooks/web/useTagsView.ts', ['useTagsView'], {
    useTagsViewStoreWithOut: () => store, useRouter: () => ({ currentRoute })
  })
  const tags = useTagsView()
  tags.closeLeft(); tags.setTitle('New title')
  assert.equal(calls[0].path, '/orders')
  assert.equal(calls[1].meta.title, 'New title')
  assert.equal(calls[1].meta.affix, true)
  assert.equal(old.meta.title, 'Orders')
})

test('draggable clones input and emits nested changes through installed useVModel', async () => {
  const updates = [], props = vue.reactive({ modelValue: [{ name: 'old' }], emptyItem: {}, limit: 0 })
  const chain = { isRequired: true, def: () => ({}) }
  const scope = vue.effectScope()
  let s
  scope.run(() => {
    s = execute('components/Draggable/index.vue', ['formData', 'handleAdd', 'handleDelete'], {
      useVModel: require('@vueuse/core').useVModel,
      cloneDeep: (v) => structuredClone(vue.toRaw(v)),
      array: () => chain, any: () => chain, propTypes: { number: chain },
      defineOptions: () => {}, defineProps: () => props,
      defineEmits: () => (...args) => updates.push(args)
    })
  })
  s.formData.value[0].name = 'changed'
  await vue.nextTick()
  assert.equal(props.modelValue[0].name, 'old')
  assert.equal(updates.at(-1)[0], 'update:modelValue')
  assert.equal(updates.at(-1)[1][0].name, 'changed')
  scope.stop()
})

test('role menu form loads and resets the reactive object and sends checked plus half checked ids', async () => {
  const requests = [], checked = []
  const s = execute('views/system/role/RoleAssignMenuForm.vue',
    ['open', 'resetForm', 'submitForm', 'formData', 'formRef', 'treeRef'], {
      defineOptions: () => {}, defineExpose: () => {}, defineEmits: () => () => {},
      useI18n: () => ({ t: (s) => s }), useMessage: () => ({ success: () => {} }),
      handleTree: (items) => items,
      MenuApi: { getSimpleMenusList: async () => [{ id: 5 }] },
      PermissionApi: { getRoleMenuList: async () => [5], assignRoleMenu: async (v) => requests.push(v) }
    })
  s.formRef.value = { validate: async () => true, resetFields: () => {} }
  s.treeRef.value = { setCheckedNodes: () => {}, setChecked: (id) => checked.push(id),
    getCheckedKeys: () => [5], getHalfCheckedKeys: () => [2] }
  await s.open({ id: 11, name: 'test', code: 'test' })
  assert.deepEqual(Array.from(s.formData.menuIds), [5])
  assert.deepEqual(checked, [5])
  await s.submitForm()
  assert.equal(requests[0].roleId, 11)
  assert.deepEqual(Array.from(requests[0].menuIds), [5, 2])
  s.resetForm()
  assert.equal(s.formData.id, undefined)
  assert.equal(s.formData.menuIds.length, 0)
})


test('login redirect parser keeps query and hash separate', () => {
  const source = fs.readFileSync(path.join(__dirname, '../src/permission.ts'), 'utf8')
  const ast = ts.createSourceFile('permission.ts', source, ts.ScriptTarget.Latest, true)
  const statement = ast.statements.find((node) => ts.isVariableStatement(node) &&
    node.declarationList.declarations.some((d) => d.name.getText(ast) === 'parseURL'))
  const code = ts.transpileModule(statement.getText(ast) + '\nthis.parse = parseURL', {
    compilerOptions: { target: ts.ScriptTarget.ES2020 }
  }).outputText
  const ctx = vm.createContext({ URLSearchParams })
  vm.runInContext(code, ctx)
  const value = ctx.parse('/orders?name=a%23b&x=1#section')
  assert.equal(value.basePath, '/orders')
  assert.equal(value.paramsObject.name, 'a#b')
  assert.equal(value.paramsObject.x, '1')
  assert.equal(value.hash, '#section')
  assert.equal(ctx.parse('/orders#section').basePath, '/orders')
})
