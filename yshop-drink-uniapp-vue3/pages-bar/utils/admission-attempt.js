import { createCheckoutRequestId } from '../../utils/checkout-attempt.js'

const MAX_BAR_SEAT_NO = 9

export function admissionKey(identity) {
  if (!identity?.uid || !identity.apiScope) throw new Error('登录身份或服务地址无法确认')
  return `river_admission_v1:${encodeURIComponent(identity.apiScope)}:${encodeURIComponent(identity.tenantId || '')}:${encodeURIComponent(identity.uid)}`
}

export function readAdmissionAttempt(storage, identity) {
  const raw = storage.getStorageSync(admissionKey(identity))
  if (raw === '' || raw === null || raw === undefined) return null
  let value
  try { value = typeof raw === 'string' ? JSON.parse(raw) : raw }
  catch { throw new Error('入座恢复记录损坏，请联系店员核对') }
  if (value?.version !== 1 || String(value.uid) !== String(identity.uid) ||
      value.apiScope !== identity.apiScope || String(value.tenantId || '') !== String(identity.tenantId || '') ||
      !/^[A-Za-z0-9_-]{32,64}$/.test(value.payload?.requestId || '') ||
      !Number.isSafeInteger(value.payload?.shopId) || value.payload.shopId <= 0 ||
      !/^[A-Z0-9-]{1,16}$/.test(value.payload?.tableCode || '') ||
      !Number.isInteger(value.payload?.seatNo) || value.payload.seatNo < 0 || value.payload.seatNo > MAX_BAR_SEAT_NO ||
      !Number.isSafeInteger(value.payload?.ticketItemId) || value.payload.ticketItemId <= 0 ||
      typeof value.payload?.token !== 'string' || !value.payload.token || value.payload.token.length > 256) {
    throw new Error('入座恢复记录不完整，已阻止重复核销')
  }
  return JSON.parse(JSON.stringify(value))
}

export async function submitAdmission({ storage, identity, payload, send, isCurrent }) {
  if (!isCurrent()) throw new Error('账号或门店已变化，未核销')
  const key = admissionKey(identity)
  let attempt = readAdmissionAttempt(storage, identity)
  if (attempt) {
    const old = { ...attempt.payload }; delete old.requestId
    if (JSON.stringify(old) !== JSON.stringify(payload)) throw new Error('已有入座请求待核对，请先恢复原请求')
  } else {
    attempt = { version: 1, ...identity, payload: { ...payload, requestId: createCheckoutRequestId() } }
    storage.setStorageSync(key, attempt)
    const verified = readAdmissionAttempt(storage, identity)
    if (JSON.stringify(verified) !== JSON.stringify(attempt)) throw new Error('无法安全保存入座请求，未核销')
  }
  if (!isCurrent()) throw new Error('账号或门店已变化，未核销')
  let result
  try {
    result = await send(attempt.payload)
  } catch (error) {
    // These service errors occur only after the shop lock and permanent receipt
    // lookup. A completed business response therefore proves this request did
    // not commit. Auth, HTTP, protocol and network failures remain uncertain.
    const rejected = error?.kind === 'api' && Number(error.statusCode) === 200 &&
      [1090000001,1090000004,1090000301,1090000302,1090000303,1090000304,1090000305,1090000306].includes(error.code)
    if (rejected && isCurrent()) {
      const current = readAdmissionAttempt(storage, identity)
      if (current?.payload.requestId === attempt.payload.requestId) {
        storage.removeStorageSync(key)
        if (readAdmissionAttempt(storage, identity)) throw new Error('拒绝结果已返回但恢复记录未清除，请联系店员核对')
      }
    }
    throw error
  }
  if (!isCurrent()) throw new Error('原账号入座结果待确认，请切回原账号查询；不会重复扣券')
  if (String(result?.shopId) !== String(payload.shopId) || result?.tableCode !== payload.tableCode ||
      String(result?.userId) !== String(identity.uid) || !Number.isSafeInteger(result?.tableId) || result.tableId <= 0 ||
      !Number.isInteger(result?.seatNo) || result.seatNo < 1 || result.seatNo > MAX_BAR_SEAT_NO ||
      (payload.seatNo !== 0 && payload.seatNo !== result.seatNo) || typeof result?.active !== 'boolean') {
    throw new Error('入座结果无法核对，请使用原请求重试')
  }
  const current = readAdmissionAttempt(storage, identity)
  if (!current || current.payload.requestId !== attempt.payload.requestId) throw new Error('入座恢复记录已变化，请核对原结果')
  storage.removeStorageSync(key)
  if (readAdmissionAttempt(storage, identity)) throw new Error('入座结果已返回但恢复记录未清除，请核对后重试')
  return result
}
