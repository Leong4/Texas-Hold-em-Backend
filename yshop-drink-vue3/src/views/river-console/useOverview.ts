import { ref, watch, onScopeDispose, type Ref } from 'vue'
import { getShopOrderCount, getShopStatusCount } from '@/api/mall/order/storeOrder'
import { getTables, type BarTable } from '@/api/bar/tables'
import { ORDER_STATUS_CODES } from '@/utils/orderStatus'

export interface SnapshotYesterday { orders: number; paid: number; validOrders: number; grossByOrderDateFen: number; refundFen: number; netRevenueFen: number }
export interface SnapshotComparison { orders: number | null; paid: number | null; revenue: number | null }
export interface ShopSnapshot {
  shopId: number; mallShopId: number; statDate: string; todayOrders: number; paidToday: number
  pendingFulfillment: number; refunding: number; todayRevenueFen: number
  validOrders: number; grossByOrderDateFen: number; refundTodayFen: number; netRevenueFen: number
  yesterday: SnapshotYesterday; comparison: SnapshotComparison; generatedAt: string
}
export const displayCount = (value: unknown) => typeof value === 'number' && Number.isSafeInteger(value) && value >= 0 ? String(value) : '—'
export const displayFen = (value: unknown) => typeof value === 'number' && Number.isSafeInteger(value) && value >= 0 ? `¥${(value / 100).toFixed(2)}` : '—'
export const formatComparison = (value: number | null) => value === null ? '—' : value > 0 ? `+${value.toFixed(2)}%` : `${value.toFixed(2)}%`
export function validateSnapshot(data: any, requestedShop: number): ShopSnapshot {
  if (!data || data.shopId !== requestedShop || !Number.isSafeInteger(data.mallShopId) || data.mallShopId <= 0 ||
    !/^\d{4}-\d{2}-\d{2}$/.test(data.statDate) ||
    ['todayOrders', 'paidToday', 'pendingFulfillment', 'refunding', 'todayRevenueFen', 'validOrders', 'grossByOrderDateFen', 'refundTodayFen', 'netRevenueFen'].some(key => displayCount(data[key]) === '—')) throw new Error('Invalid shop snapshot')
  if (!data.yesterday || typeof data.yesterday !== 'object' ||
    ['orders', 'paid', 'validOrders', 'grossByOrderDateFen', 'refundFen', 'netRevenueFen'].some(key => displayCount(data.yesterday[key]) === '—')) throw new Error('Invalid shop snapshot')
  const comparisonOk = (value: unknown) => value === null || (Number.isFinite(value) && Math.abs(value as number) <= 100000)
  if (!data.comparison || typeof data.comparison !== 'object' || !['orders', 'paid', 'revenue'].every(key => comparisonOk(data.comparison[key])) ||
    !/^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}$/.test(data.generatedAt)) throw new Error('Invalid shop snapshot')
  return data
}
export interface ShopStatusRow { key: string; label: string; orders: number }
export interface ShopStatusCount { shopId: number; mallShopId: number; rows: ShopStatusRow[]; total: number; refundPendingReview: number }
export function validateStatusCount(data: any, requestedShop: number): ShopStatusCount {
  if (!data || data.shopId !== requestedShop || !Number.isSafeInteger(data.mallShopId) || data.mallShopId <= 0 ||
    !Array.isArray(data.rows) ||
    data.rows.some((row: any) => !row || typeof row.key !== 'string' || !row.key || typeof row.label !== 'string' || !row.label ||
      !(ORDER_STATUS_CODES as readonly string[]).includes(row.key) || displayCount(row.orders) === '—') ||
    displayCount(data.total) === '—' || displayCount(data.refundPendingReview) === '—') throw new Error('Invalid status count')
  return data
}
export function tableSeatStates(table: BarTable) {
  const numbers = Array.isArray(table.seats) ? table.seats.map(seat => seat?.seatNo) : []
  if (!numbers.length || numbers.length > 9 || numbers.some(number => !Number.isSafeInteger(number) || number < 1 || number > 9)
    || new Set(numbers).size !== numbers.length) return []
  return Array.from({ length: Math.max(...numbers) }, (_, index) => {
    const matches = Array.isArray(table.seats) ? table.seats.filter(seat => seat.seatNo === index + 1) : []
    return { number: index + 1, state: matches.length !== 1 ? 'unknown' : matches[0].status === 1 ? 'occupied' : matches[0].status === 0 ? 'empty' : 'unknown' }
  })
}
export const OVERVIEW_AUTO_REFRESH_MS = 30000
export function useOverview(input: { userId: Ref<number>; shopId: Ref<number | undefined>; ready: Ref<boolean>; canReadStats: Ref<boolean>; canReadTables: Ref<boolean>; autoRefresh?: Ref<boolean>; autoIntervalMs?: number }) {
  const stats = ref<ShopSnapshot | null>(null), tables = ref<BarTable[] | null>(null), statusCount = ref<ShopStatusCount | null>(null)
  const statsError = ref(''), tablesError = ref(''), statusCountError = ref(''), loading = ref(false), updatedAt = ref('')
  let generation = 0
  async function refresh(options: { silent?: boolean } = {}) {
    const version = ++generation, shop = input.shopId.value
    // 静默轮询不清空旧数据：等待新响应期间看板保持上次成功值，失败也保留原样
    if (!options.silent) {
      stats.value = null; tables.value = null; statusCount.value = null; statsError.value = ''; tablesError.value = ''; statusCountError.value = ''; updatedAt.value = ''; loading.value = false
    }
    if (!input.ready.value || !shop || !input.userId.value) return
    const readStats = input.canReadStats.value, readTables = input.canReadTables.value
    if (!readStats && !readTables) return
    if (!options.silent) loading.value = true
    const tasks: Promise<void>[] = []
    if (readStats) tasks.push((async () => {
      try { const data = await getShopOrderCount(shop); if (version === generation) stats.value = validateSnapshot(data, shop) }
      catch { if (version === generation && !options.silent) statsError.value = '本店订单统计暂时无法加载' }
    })())
    if (readStats) tasks.push((async () => {
      try { const data = await getShopStatusCount(shop); if (version === generation) statusCount.value = validateStatusCount(data, shop) }
      catch { if (version === generation && !options.silent) statusCountError.value = '本店订单状态分布暂时无法加载' }
    })())
    if (readTables) tasks.push((async () => {
      try {
        const data = await getTables(shop)
        if (!Array.isArray(data)) throw new Error('Invalid tables')
        const rows = data.slice()
        if (rows.some(table => !table || !Number.isSafeInteger(table.id) || table.id <= 0 || typeof table.tableCode !== 'string' || !/^[A-Z0-9-]{1,16}$/.test(table.tableCode))
          || new Set(rows.map(table => table.id)).size !== rows.length || new Set(rows.map(table => table.tableCode)).size !== rows.length) throw new Error('Invalid or duplicate table')
        if (version === generation) tables.value = rows.sort((a, b) => a.tableCode.localeCompare(b.tableCode, 'en', { numeric: true }))
      } catch { if (version === generation && !options.silent) tablesError.value = '本店座位暂时无法加载' }
    })())
    await Promise.all(tasks)
    if (version === generation) {
      loading.value = false
      if (!options.silent || stats.value || tables.value || statusCount.value) updatedAt.value = new Date().toLocaleTimeString('zh-CN', { hour12: false })
    }
  }
  watch(() => [input.userId.value, input.shopId.value, input.ready.value, input.canReadStats.value, input.canReadTables.value], refresh, { immediate: true, flush: 'sync' })
  // 自动刷新：就绪且有读权限时按固定间隔静默轮询；上一次轮询未结束则跳过本次
  const autoOn = input.autoRefresh, autoMs = input.autoIntervalMs ?? OVERVIEW_AUTO_REFRESH_MS
  let timer: ReturnType<typeof setInterval> | undefined, polling = false
  function setAuto(active: boolean) {
    if (active && !timer) timer = setInterval(() => {
      if (loading.value || polling) return
      polling = true
      void refresh({ silent: true }).finally(() => { polling = false })
    }, autoMs)
    if (!active && timer) { clearInterval(timer); timer = undefined }
  }
  watch(() => [input.ready.value, input.canReadStats.value, input.canReadTables.value, autoOn?.value ?? false],
    ([ready, readStats, readTables, on]) => setAuto(Boolean(on && ready && (readStats || readTables))),
    { immediate: true, flush: 'sync' })
  onScopeDispose(() => { setAuto(false); generation++ })
  return { stats, tables, statusCount, statsError, tablesError, statusCountError, loading, updatedAt, refresh }
}
