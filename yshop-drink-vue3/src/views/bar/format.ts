import type { BarDateTime } from '@/api/bar/management'

export const assetLabels: Record<string, string> = {
  BALANCE: '酒馆余额', DRINK_CARD: '水卡', TICKET: '券', CHIP: '游戏币', FRAGMENT: '碎片'
}

/** Render integer ledger units without rounding Long values through floating point. */
export function formatAssetQty(type: string, value: number | string | null | undefined) {
  const text = String(value ?? '')
  if (!/^-?\d+$/.test(text) || (typeof value === 'number' && !Number.isSafeInteger(value))) return '数值无法精确显示'
  const raw = BigInt(text)
  const decimals = type === 'BALANCE' ? 2 : type === 'DRINK_CARD' ? 1 : 0
  const scale = BigInt(10 ** decimals)
  const absolute = raw < 0 ? -raw : raw
  const fraction = decimals ? '.' + String(absolute % scale).padStart(decimals, '0') : ''
  const unit = type === 'BALANCE' ? '元' : type === 'DRINK_CARD' || type === 'TICKET' ? '张' : '个'
  return `${raw < 0 ? '-' : ''}${absolute / scale}${fraction}${unit}`
}

export function formatBarDateTime(value: BarDateTime | undefined): string {
  if (value == null || value === '') return '—'
  if (Array.isArray(value)) {
    if (value.length < 3) return '日期格式异常'
    const [y, m, d, h = 0, min = 0, sec = 0] = value
    const date = `${y}-${String(m).padStart(2, '0')}-${String(d).padStart(2, '0')}`
    return value.length === 3 ? date : `${date} ${[h, min, sec].map(v => String(v).padStart(2, '0')).join(':')}`
  }
  if (typeof value === 'string' && /^\d{4}-\d{2}-\d{2}(?:[T ]\d{2}:\d{2}:\d{2}(?:\.\d+)?)?$/.test(value)) return value.replace('T', ' ')
  const date = new Date(value)
  if (!Number.isFinite(date.getTime())) return '日期格式异常'
  return new Intl.DateTimeFormat('zh-CN', { timeZone: 'Asia/Shanghai', year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23' }).format(date)
}

export function previousBusinessDay(now = new Date()) {
  const parts = new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Shanghai', year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', hourCycle: 'h23' }).formatToParts(now)
  const part = (key: string) => Number(parts.find(p => p.type === key)?.value)
  const date = new Date(Date.UTC(part('year'), part('month') - 1, part('day')))
  date.setUTCDate(date.getUTCDate() - (part('hour') < 12 ? 2 : 1))
  return date.toISOString().slice(0, 10)
}

export function validClosedDay(value: string) {
  return /^\d{4}-\d{2}-\d{2}$/.test(value) && Number.isFinite(Date.parse(value + 'T00:00:00Z')) && new Date(value + 'T00:00:00Z').toISOString().slice(0, 10) === value
}

export interface FrozenGrantItem { productId: number | string; assetType: string; itemId: number | string; qty: number | string }
export function parseFrozenPlan(value: string | null): FrozenGrantItem[] | null {
  if (value == null) return null
  try {
    const items: unknown = JSON.parse(value)
    if (!Array.isArray(items) || !items.every(item => item && typeof item === 'object' &&
      ['productId', 'itemId', 'qty'].every(key => /^\d+$/.test(String(item[key])) && (typeof item[key] !== 'number' || Number.isSafeInteger(item[key]))) &&
      typeof item.assetType === 'string' && item.assetType in assetLabels)) return null
    return items
  } catch { return null }
}
