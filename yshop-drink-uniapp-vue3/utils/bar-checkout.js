// Bar menu -> mall checkout handoff. The checkout page (/pages-checkout/pay/pay)
// owns order creation, exact server-side amounts and payment; this module only
// builds the cart payload and guards ownership. Estimates here are never a basis
// to charge — the server revalidates everything at /order/create.
import { checkoutCartOwnerStorageKey } from './checkout-attempt.js'
import { singleSku } from './menu-cart.js'

function storageApi() {
  if (typeof uni !== 'undefined') return uni
  return typeof globalThis !== 'undefined' ? globalThis.uni : null
}

function readStorage(storage, key) {
  try {
    let raw = storage.getStorageSync(key)
    if (typeof raw === 'string' && raw) {
      try { raw = JSON.parse(raw) } catch (_error) { return null }
    }
    return raw
  } catch (_error) {
    return null
  }
}

function sameOwner(owner, identity) {
  return String(owner.uid) === identity.uid &&
    String(owner.tenantId || '') === String(identity.tenantId || '') &&
    String(owner.apiScope || '') === String(identity.apiScope || '')
}

// Same identity fields the checkout page uses for cart-owner and attempt keys.
export function checkoutIdentity({ storage = storageApi(), apiScope = '' } = {}) {
  const member = storage && typeof storage.getStorageSync === 'function'
    ? readStorage(storage, 'userinfo')
    : null
  const uid = member && member.id !== undefined && member.id !== null ? String(member.id) : ''
  const tenantRaw = member ? (member.tenantId ?? member.tenant_id) : ''
  return {
    uid,
    tenantId: tenantRaw === undefined || tenantRaw === null ? '' : String(tenantRaw),
    apiScope: String(apiScope || ''),
  }
}

function yuanLabel(amountMinor) {
  return `${Math.floor(amountMinor / 100)}.${String(amountMinor % 100).padStart(2, '0')}`
}

function drinkCardPriceOf(sku) {
  return Number.isSafeInteger(sku?.drinkCardPriceTenths) && sku.drinkCardPriceTenths >= 0
    ? sku.drinkCardPriceTenths
    : null
}

// lines come from BarMenu cartLines: { productId, quantity, goods, price }.
export function buildCheckoutHandoff({ lines, checkoutShop, identity }) {
  if (!identity || !identity.uid) return { ok: false, reason: '请先登录后再核对订单' }
  const mallShopId = checkoutShop?.mallShopId
  if (mallShopId === null || mallShopId === undefined || mallShopId === '') {
    return { ok: false, reason: '门店未配置结算映射，暂不可下单；请直接向店员点单' }
  }
  if (!Array.isArray(lines) || !lines.length) return { ok: false, reason: '购物清单为空' }

  const items = []
  let estimateFen = 0
  for (const line of lines) {
    // Multi-spec lines carry their resolved productValue entry (line.sku);
    // single-SKU lines fall back to the only SKU. DO.sku is the wire format —
    // the checkout page pipes commas and the backend restores them.
    const selected = line.sku && typeof line.sku === 'object' ? line.sku : singleSku(line.goods)
    const spec = selected && typeof selected.sku === 'string' && selected.sku.trim() ? selected.sku : null
    if (!line.productId || !spec) return { ok: false, reason: '存在待选规格商品，暂不可下单' }
    const price = line.price
    if (!price || price.unit === 'card') {
      return { ok: false, reason: '水卡支付尚未开通，水卡商品暂不可下单' }
    }
    if (price.unit !== 'yuan' || !Number.isSafeInteger(price.amountMinor) || price.amountMinor < 0) {
      return { ok: false, reason: '存在价格待确认商品，暂不可下单' }
    }
    if (!Number.isInteger(line.quantity) || line.quantity < 1 || line.quantity > 99) {
      return { ok: false, reason: '商品数量无效，请返回菜单重新选择' }
    }
    const subtotal = price.amountMinor * line.quantity
    if (!Number.isSafeInteger(subtotal) || !Number.isSafeInteger(estimateFen + subtotal)) {
      return { ok: false, reason: '金额超出可处理范围' }
    }
    estimateFen += subtotal
    items.push({
      id: String(line.productId),
      name: line.goods?.storeName || line.goods?.name || '未命名商品',
      image: line.goods?.image || '',
      number: line.quantity,
      price: yuanLabel(price.amountMinor),
      valueStr: spec,
      // Local checkout metadata only. The order service reloads and freezes
      // the authoritative SKU price and bar-to-mall mapping.
      barShopId: checkoutShop?.barShopId ?? null,
      barApiScope: identity.apiScope || '',
      drinkCardPriceTenths: drinkCardPriceOf(selected),
    })
  }
  return { ok: true, cartItems: items, mallShopId, orderType: 'takein', estimateYuanFen: estimateFen }
}

/**
 * #032/#034 退出登录时释放购物车归属（跟随当前账号语义）：清空 cart 与各 scope 的归属 claim。
 * 调用方（退出登录）在会话已清后调用；不抛错——清不掉最多留下过期 claim，下次登录由接管逻辑处理。
 */
export function releaseCartOwnership({ storage = storageApi(), apiScope = '' } = {}) {
  if (!storage || typeof storage.removeStorageSync !== 'function') return
  const scopes = Array.from(new Set(['', String(apiScope || '')]))
  try { storage.removeStorageSync('cart') } catch (_error) { /* 忽略 */ }
  for (const scope of scopes) {
    try { storage.removeStorageSync(checkoutCartOwnerStorageKey(scope)) } catch (_error) { /* 忽略 */ }
  }
}

// The global `cart` storage is shared with the mall flow and is claimed per
// account (uid/tenantId/apiScope). Owner mismatch now FOLLOWS the current
// account (#034 店主口径：换号后购物车不得锁死购买流程)——接管：清旧车、登记新归属、
// 提示一次；不再抛错阻断。
export function writeCartForCheckout({ storage = storageApi(), identity, items, onTakeover = null }) {
  if (!storage || typeof storage.getStorageSync !== 'function' || typeof storage.setStorageSync !== 'function') {
    throw new Error('当前环境不支持本地存储，已停止下单')
  }
  if (!identity || !identity.uid) throw new Error('请先登录后再核对订单')
  const ownerKey = checkoutCartOwnerStorageKey(identity.apiScope)
  let owner = readStorage(storage, ownerKey)
  if (!owner || typeof owner !== 'object' || Array.isArray(owner)) {
    const claim = { uid: identity.uid, tenantId: String(identity.tenantId || ''), apiScope: String(identity.apiScope || '') }
    try {
      storage.setStorageSync(ownerKey, claim)
    } catch (_error) {
      throw new Error('购物车归属信息未能保存，已停止下单')
    }
    const saved = readStorage(storage, ownerKey)
    if (!saved || typeof saved !== 'object' || !sameOwner(saved, identity)) {
      throw new Error('购物车归属确认失败，已停止下单')
    }
    owner = saved
  }
  if (!sameOwner(owner, identity)) {
    // #034：归属跟随当前账号——旧购物清单作废、归属改登记为当前账号；顾客可继续下单。
    try {
      storage.setStorageSync('cart', [])
      storage.setStorageSync(ownerKey, { uid: identity.uid, tenantId: String(identity.tenantId || ''), apiScope: String(identity.apiScope || '') })
    } catch (_error) {
      throw new Error('购物车归属切换失败，请重试')
    }
    console.log('[cart-checkout] ownership takeover: oldUid=' + (owner && owner.uid) + ' newUid=' + identity.uid)
    if (typeof onTakeover === 'function') onTakeover()
  }
  const serialized = JSON.stringify(items)
  try {
    storage.setStorageSync('cart', items)
  } catch (_error) {
    throw new Error('购物清单未能保存，已停止下单')
  }
  const readBack = readStorage(storage, 'cart')
  if (JSON.stringify(readBack) !== serialized) {
    throw new Error('购物清单未能安全保存，已停止下单')
  }
  return true
}
