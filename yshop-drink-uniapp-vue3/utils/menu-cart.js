// Preview arithmetic only. Never use these totals as authorization to charge.
const MAX_QUANTITY = 99

function decimalMinor(value) {
  if (!['number', 'string'].includes(typeof value)) return null
  const match = String(value).match(/^(\d+)(?:\.(\d{1,2}))?$/)
  if (!match) return null
  const minor = Number(match[1]) * 100 + Number((match[2] || '').padEnd(2, '0'))
  return Number.isSafeInteger(minor) && minor <= Math.floor(Number.MAX_SAFE_INTEGER / MAX_QUANTITY) ? minor : null
}

export function singleSku(goods) {
  const values = goods?.productValue
  if (!values || typeof values !== 'object' || Array.isArray(values)) return null
  const skus = Object.values(values)
  return skus.length === 1 && typeof skus[0]?.unique === 'string' && skus[0].unique.trim() ? skus[0] : null
}

// /product/products exposes SKU price in yuan. It does not expose a card price.
// A multi-spec product's minimum price cannot stand in for a selected SKU.
export function productEstimate(goods) {
  const sku = singleSku(goods)
  if (!sku) return null
  const amountMinor = decimalMinor(sku.price)
  return amountMinor === null ? null : { unit: 'yuan', amountMinor }
}

// Estimate for an already-selected multi-spec SKU (a productValue entry).
export function skuEstimate(sku) {
  if (!sku || typeof sku !== 'object') return null
  const amountMinor = decimalMinor(sku.price)
  return amountMinor === null ? null : { unit: 'yuan', amountMinor }
}

// Multi-spec attribute rows for the spec picker; null for single-SKU goods.
export function specOptionsOf(goods) {
  const attrs = goods?.productAttr
  if (!Array.isArray(attrs) || !attrs.length) return null
  const options = []
  for (const attr of attrs) {
    const name = attr?.attrName || attr?.attr_name || ''
    const values = (Array.isArray(attr?.attrValue) ? attr.attrValue : [])
      .map(entry => (entry && typeof entry.attr === 'string' && entry.attr.trim() ? entry.attr : null))
      .filter(Boolean)
    if (!name || !values.length) return null
    options.push({ name, values })
  }
  return options.every(option => option.values.length) ? options : null
}

// Mirror the legacy picker: try the values in attribute order first, then the
// sorted join (productValue keys may be stored in either order). Returns the
// matching productValue entry with a non-empty unique, else null.
export function matchSku(goods, selected) {
  const productValue = goods?.productValue
  if (!productValue || typeof productValue !== 'object' || Array.isArray(productValue)) return null
  if (!Array.isArray(selected) || !selected.length || selected.some(value => typeof value !== 'string' || !value.trim())) {
    return null
  }
  const entry = productValue[selected.join(',')] ||
    productValue[[...selected].sort((a, b) => a.localeCompare(b)).join(',')]
  return entry && typeof entry === 'object' && typeof entry.unique === 'string' && entry.unique.trim() ? entry : null
}

export function estimateCart(lines) {
  const result = { count: 0, yuanFen: 0, cardTenths: 0, unknownCount: 0, complete: true }
  for (const line of lines) {
    if (!Number.isInteger(line.quantity) || line.quantity < 1 || line.quantity > MAX_QUANTITY) {
      throw new RangeError('商品数量必须为 1 至 99 的整数')
    }
    if (!Number.isSafeInteger(result.count + line.quantity)) throw new RangeError('购物车数量超出范围')
    result.count += line.quantity
    const price = line.price
    const field = price?.unit === 'yuan' ? 'yuanFen' : price?.unit === 'card' ? 'cardTenths' : null
    const subtotal = price?.amountMinor * line.quantity
    if (!field || !Number.isSafeInteger(price.amountMinor) || price.amountMinor < 0 || !Number.isSafeInteger(subtotal) || !Number.isSafeInteger(result[field] + subtotal)) {
      result.unknownCount += line.quantity
      result.complete = false
      continue
    }
    result[field] += subtotal
  }
  return result
}
