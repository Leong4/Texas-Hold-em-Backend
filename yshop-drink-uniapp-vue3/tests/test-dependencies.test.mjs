import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { createRequire } from 'node:module'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import test from 'node:test'

const require = createRequire(import.meta.url)
const packageRoot = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const localModules = path.join(packageRoot, 'node_modules') + path.sep
const vueTests = [
  'admission.test.mjs',
  'bar-checkout.test.mjs',
  'checkout-page.test.mjs',
  'order-type-guard.test.mjs',
  'staff-workbench.test.mjs',
  'table-seats.test.mjs',
]

test('Vue component tests use only this uniapp package dependencies', async () => {
  for (const file of vueTests) {
    const source = await readFile(new URL(`./${file}`, import.meta.url), 'utf8')
    assert.equal(/yshop-drink-vue3\/node_modules|DevEco-Studio\.app/.test(source), false,
      `${file} must not depend on an adjacent checkout or IDE install`)
  }
  assert.ok(require.resolve('vue').startsWith(localModules))
  assert.ok(require.resolve('@vue/compiler-sfc').startsWith(localModules))
})

