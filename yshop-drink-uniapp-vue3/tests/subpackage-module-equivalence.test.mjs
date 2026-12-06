import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import path from 'node:path'
import test from 'node:test'
import { fileURLToPath } from 'node:url'

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')

const equivalentModules = [
  { shared: 'api/coupon.js', packaged: 'pages-checkout/api/coupon.js', normalize: normalizeApiImport },
  { shared: 'api/user.js', packaged: 'pages-user/api/user.js', normalize: normalizeApiImport },
  { shared: 'utils/coupon-selection.js', packaged: 'pages-checkout/utils/coupon-selection.js' },
  { shared: 'utils/order-capabilities.js', packaged: 'pages-checkout/utils/order-capabilities.js' },
  { shared: 'utils/order-payment.js', packaged: 'pages-checkout/utils/order-payment.js' },
  { shared: 'utils/admission-attempt.js', packaged: 'pages-bar/utils/admission-attempt.js', normalize: normalizeCheckoutRequestIdImport },
  { shared: 'utils/scan-entry.js', packaged: 'pages-bar/utils/scan-entry.js' },
  {
    shared: 'uni_modules/uv-ui-tools/libs/function/debounce.js',
    packaged: 'pages-checkout/utils/debounce.js',
  },
]

function source(relativePath) {
  return readFileSync(path.join(root, relativePath), 'utf8').replace(/\r\n/g, '\n').replace(/\n$/, '')
}

function bytes(relativePath) {
  return readFileSync(path.join(root, relativePath))
}

function uvLicenseBytes() {
  return Buffer.from(uvLicenseHeader.replace(/\n/g, '\r\n'))
}

const uvLicenseHeader = `/*! MIT License
 * Copyright (c) 2023 www.uvui.cn
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */
`

function normalizeApiImport(content) {
  return content.replace(/^import api from ['"][^'\"]+['"]$/m, "import api from '<shared-api>'")
}

function normalizeCheckoutRequestIdImport(content) {
  return content.replace(
    /^import \{ createCheckoutRequestId \} from ['"][^'\"]+['"]$/m,
    "import { createCheckoutRequestId } from '<shared-checkout-request-id>'",
  )
}

test('package-scoped runtime modules preserve the shared implementation', () => {
  for (const { shared, packaged, normalize = value => value } of equivalentModules) {
    if (shared === 'uni_modules/uv-ui-tools/libs/function/debounce.js') {
      const packagedBytes = bytes(packaged)
      const headerBytes = uvLicenseBytes()
      assert.ok(packagedBytes.subarray(0, headerBytes.length).equals(headerBytes), `${packaged} must retain its MIT notice`)
      assert.ok(packagedBytes.subarray(headerBytes.length).equals(bytes(shared)), `${packaged} must keep the original timer implementation byte-identical`)
      continue
    }
    assert.equal(normalize(source(packaged)), normalize(source(shared)), `${packaged} differs from ${shared}`)
  }
})

test('relocated uv-ui debounce keeps its MIT license notice', () => {
  const headerBytes = uvLicenseBytes()
  assert.ok(bytes('pages-checkout/utils/debounce.js').subarray(0, headerBytes.length).equals(headerBytes))
})
