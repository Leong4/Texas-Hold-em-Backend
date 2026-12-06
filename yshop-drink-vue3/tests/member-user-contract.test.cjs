const { test } = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const vm = require('node:vm')
const ts = require('typescript')
const vue = require('vue')

function createHarness(userResponse = {}) {
  const requests = []
  const messages = []
  const UserApi = {
    getUser: async () => userResponse,
    createUser: async (data) => requests.push(['create', data]),
    updateUser: async (data) => requests.push(['update', data])
  }
  const source = fs.readFileSync(path.join(__dirname, '../src/views/mall/member/user/UserForm.vue'), 'utf8')
    .match(/<script setup lang="ts">([\s\S]*?)<\/script>/)[1]
    .replace(/^import .*$/gm, '')
  const code = ts.transpileModule(source + '\nthis.subject = { open, submitForm, formData, formRef }', {
    compilerOptions: { target: ts.ScriptTarget.ES2020, module: ts.ModuleKind.CommonJS }
  }).outputText
  const context = vm.createContext({
    ...vue,
    UserApi,
    defineExpose: () => {},
    defineEmits: () => () => {},
    useI18n: () => ({ t: (key) => key }),
    useMessage: () => ({
      error: (message) => messages.push(['error', message]),
      success: (message) => messages.push(['success', message])
    })
  })
  vm.runInContext(code, context)
  const subject = context.subject
  subject.formRef.value = { validate: async () => true, resetFields: () => {} }
  return { subject, requests, messages }
}

test('member create omits response id and supplies existing backend defaults', async () => {
  const h = createHarness()
  await h.subject.open('create')
  Object.assign(h.subject.formData.value, {
    username: 'new-user',
    nickname: '新会员',
    mobile: '13800000000'
  })

  await h.subject.submitForm()

  assert.equal(h.requests.length, 1)
  assert.equal(h.requests[0][0], 'create')
  const payload = h.requests[0][1]
  assert.equal(Object.hasOwn(payload, 'id'), false)
  assert.equal(Object.hasOwn(payload, 'createTime'), false)
  assert.equal(payload.signNum, 0)
  assert.equal(payload.level, 0)
  assert.equal(payload.userType, '')
})

test('member update preserves returned level and excludes create-only defaults', async () => {
  const h = createHarness({
    id: 42,
    username: 'existing-user',
    nickname: '已有会员',
    mobile: '13900000000',
    birthday: '1990-01-02',
    level: 3,
    status: 1,
    createTime: '2025-01-02T03:04:05'
  })
  await h.subject.open('update', 42)

  await h.subject.submitForm()

  assert.equal(h.requests.length, 1)
  assert.equal(h.requests[0][0], 'update')
  const payload = h.requests[0][1]
  assert.equal(payload.id, 42)
  assert.equal(payload.level, 3)
  assert.equal(payload.status, 1)
  assert.equal(payload.nickname, '已有会员')
  assert.equal(Object.hasOwn(payload, 'createTime'), false)
  assert.equal(Object.hasOwn(payload, 'signNum'), false)
  assert.equal(Object.hasOwn(payload, 'userType'), false)
})
