// Scan context is a navigation hint, never proof of payment or permission to sit.
export function parseScanEntry(raw, { shopId, allowedOrigin } = {}) {
  if (typeof raw !== 'string' || !raw.trim() || raw.length > 2048) throw new Error('请扫描店内二维码')
  const text = raw.trim()
  const permanent = /^R1\.([1-9]\d*)\.([1-9]\d*)\.([A-Z0-9-]{1,16})\.([0-9])\.[a-f0-9]{64}$/.exec(text)
  if (permanent) {
    const selected = Number(permanent[1]), tableId = Number(permanent[2])
    if (!Number.isSafeInteger(selected) || !Number.isSafeInteger(tableId)) throw new Error('二维码参数不正确')
    if (shopId != null && String(selected) !== String(shopId)) throw new Error('请使用当前门店二维码')
    return { kind: 'battle', shopId: selected, tableId, tableCode: permanent[3], seatNo: Number(permanent[4]), qr: text }
  }
  const dealer = /^R2\.([1-9]\d{0,18})\.([1-9]\d{0,18})\.[a-f0-9]{64}$/.exec(text)
  if (dealer) {
    const selected = Number(dealer[1]), tableId = Number(dealer[2])
    if (!Number.isSafeInteger(selected) || !Number.isSafeInteger(tableId)) throw new Error('二维码参数不正确')
    if (shopId != null && String(selected) !== String(shopId)) throw new Error('请使用当前门店二维码')
    return { kind: 'dealer', shopId: selected, tableId, qr: text }
  }
  const signed = /^T([1-9]\d*)\.\d+\.[a-f0-9]{64}$/i.exec(text)
  if (signed) {
    if (!Number.isSafeInteger(Number(shopId)) || Number(shopId) <= 0) throw new Error('请先确认门店')
    return { kind: 'battle', shopId: Number(shopId), tableId: Number(signed[1]), qr: text }
  }
  const match = /^(river:\/\/(order|battle)|https?:\/\/([^/?#]+)(\/[^?#]*)?)(?:\?([^#]*))?(?:#.*)?$/.exec(text)
  if (!match) throw new Error('不是本店支持的二维码')
  if (!match[2] && text.split(/[?#]/)[0].replace(/\/$/,'') !== `${allowedOrigin}/entry`) throw new Error('请使用本店二维码')
  const query = {}
  for (const part of (match[5] || '').split('&').filter(Boolean)) {
    const [key, ...rest] = part.split('=')
    try { const name=decodeURIComponent(key); if(name in query) throw new Error(); query[name]=decodeURIComponent(rest.join('=')) }
    catch { throw new Error('二维码参数不正确') }
  }
  const kind = match[2] === 'order' ? 'menu' : match[2] || query.entry
  const selected = Number(query.shopId)
  if (!['menu','battle'].includes(kind) || !Number.isSafeInteger(selected) || selected <= 0) throw new Error('二维码参数不正确')
  if (shopId != null && String(selected) !== String(shopId)) throw new Error('请使用当前门店二维码')
  if (kind === 'menu') {
    if (!/^[A-Z0-9-]{1,16}$/.test(query.tableCode || '')) throw new Error('桌号不正确')
    return { kind, shopId: selected, tableCode: query.tableCode }
  }
  if ((query.qr || '').startsWith('R1.')) return parseScanEntry(query.qr, { shopId: selected })
  if (!/^T[1-9]\d*\.\d+\.[a-f0-9]{64}$/i.test(query.qr || '')) throw new Error('牌桌码不完整，请联系店员')
  return { kind, shopId: selected, tableId: Number(query.qr.split('.')[0].slice(1)), qr: query.qr }
}
export function scanDestination(entry, loggedIn) {
  if (!entry || !['menu', 'battle', 'dealer'].includes(entry.kind)) throw new Error('扫码入口无效')
  if (!loggedIn) return 'login'
  if (entry.kind === 'menu') return 'menu'
  return entry.kind === 'dealer' ? 'dealer' : 'admission'
}

/** 座位码批次 2：解析微信小程序码 scene（s{shopId}c{tableCode}n{seatNo}）；非法返回 null。 */
export function parseWxacodeScene(scene) {
  if (typeof scene !== 'string') return null
  const m = /^s(\d{1,9})c([A-Z0-9-]{1,16})n(\d{1,1})$/.exec(scene.trim())
  if (!m) return null
  const seatNo = Number(m[3])
  const shopId = Number(m[1])
  if (!(seatNo >= 0 && seatNo <= 9) || shopId <= 0) return null
  return { kind: 'battle', shopId, tableCode: m[2], seatNo }
}
