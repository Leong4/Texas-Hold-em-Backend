const REQUEST_ID_PATTERN = /^[A-Za-z0-9_-]{32,64}$/

function normalizedPart(value) {
  return value === undefined || value === null ? '' : String(value).trim()
}

function stableJson(value) {
  if (Array.isArray(value)) return `[${value.map(stableJson).join(',')}]`
  if (value && typeof value === 'object') {
    return `{${Object.keys(value).sort().map(key => `${JSON.stringify(key)}:${stableJson(value[key])}`).join(',')}}`
  }
  return JSON.stringify(value)
}

function cloneJson(value) {
  return JSON.parse(JSON.stringify(value))
}

export function checkoutAttemptStorageKey(uid, tenantId, apiScope) {
  const user = normalizedPart(uid)
  if (!user) return ''
  return `checkout_create_attempt_v1:${encodeURIComponent(normalizedPart(apiScope) || 'default')}:${encodeURIComponent(normalizedPart(tenantId) || 'default')}:${encodeURIComponent(user)}`
}

export function checkoutCartOwnerStorageKey(apiScope) {
  return `checkout_cart_owner_v1:${encodeURIComponent(normalizedPart(apiScope) || 'default')}`
}

export function createCheckoutRequestId(random = Math.random) {
  const alphabet = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_-'
  let value = ''
  for (let index = 0; index < 48; index += 1) {
    value += alphabet[Math.floor(random() * alphabet.length) % alphabet.length]
  }
  if (!REQUEST_ID_PATTERN.test(value)) throw new Error('无法生成有效的订单请求号')
  return value
}

export function makeCheckoutAttempt({ uid, tenantId, apiScope, requestId, intent, payload, orderId = '', paymentAttempted = false }) {
  const owner = normalizedPart(uid)
  const id = normalizedPart(requestId)
  if (!owner || !REQUEST_ID_PATTERN.test(id) || !payload || typeof payload !== 'object' || Array.isArray(payload)) {
    throw new Error('订单恢复信息无效')
  }
  const frozenPayload = cloneJson(payload)
  if (String(frozenPayload.requestId) !== id) throw new Error('订单请求号与创建内容不一致')
  return {
    version: 1,
    uid: owner,
    tenantId: normalizedPart(tenantId),
    apiScope: normalizedPart(apiScope),
    requestId: id,
    intent: String(intent || ''),
    payload: frozenPayload,
    orderId: normalizedPart(orderId),
    paymentAttempted: paymentAttempted === true,
    updatedAt: Date.now(),
  }
}

export function validateCheckoutAttempt(value, { uid, tenantId, apiScope } = {}) {
  if (!value || typeof value !== 'object' || value.version !== 1 ||
      !REQUEST_ID_PATTERN.test(String(value.requestId || '')) ||
      String(value.uid || '') !== normalizedPart(uid) ||
      String(value.tenantId || '') !== normalizedPart(tenantId) ||
      String(value.apiScope || '') !== normalizedPart(apiScope) ||
      !value.payload || typeof value.payload !== 'object' || Array.isArray(value.payload) ||
      String(value.payload.requestId || '') !== String(value.requestId) ||
      typeof value.intent !== 'string' || typeof value.paymentAttempted !== 'boolean' ||
      (value.orderId !== '' && typeof value.orderId !== 'string')) {
    throw new Error('本地订单恢复信息损坏，已停止下单，请联系客服核对')
  }
  return cloneJson(value)
}

export function readCheckoutAttempt(storage, key, identity) {
  if (!key) return { found: false, attempt: null }
  let raw
  try {
    raw = storage.getStorageSync(key)
  } catch (_error) {
    throw new Error('无法读取订单恢复信息，已停止下单')
  }
  if (raw === '' || raw === undefined || raw === null) return { found: false, attempt: null }
  let value = raw
  if (typeof raw === 'string') {
    try {
      value = JSON.parse(raw)
    } catch (_error) {
      throw new Error('本地订单恢复信息损坏，已停止下单，请联系客服核对')
    }
  }
  return { found: true, attempt: validateCheckoutAttempt(value, identity) }
}

export function persistCheckoutAttempt(storage, key, attempt, identity) {
  if (!key) throw new Error('登录状态无法确认，已停止下单')
  const valid = validateCheckoutAttempt(attempt, identity)
  const serialized = stableJson(valid)
  try {
    storage.setStorageSync(key, valid)
    const saved = readCheckoutAttempt(storage, key, identity)
    if (!saved.found || stableJson(saved.attempt) !== serialized) throw new Error('storage verification failed')
  } catch (_error) {
    throw new Error('订单恢复信息未能安全保存，已停止下单或付款')
  }
  return valid
}

export function clearCheckoutAttemptIfMatches(storage, key, requestId, identity) {
  const saved = readCheckoutAttempt(storage, key, identity)
  if (!saved.found || saved.attempt.requestId !== String(requestId)) return false
  try {
    storage.removeStorageSync(key)
    return !readCheckoutAttempt(storage, key, identity).found
  } catch (_error) {
    return false
  }
}

export function validCheckoutRequestId(value) {
  return REQUEST_ID_PATTERN.test(String(value || ''))
}
