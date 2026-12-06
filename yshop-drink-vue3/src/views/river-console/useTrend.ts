import { ref, watch, onScopeDispose, type Ref } from 'vue'
import { useRoute, useRouter, type LocationQuery, type LocationQueryValue } from 'vue-router'
import { getShopDailyTrend, getShopProductRanking, type ShopDailyTrendVO, type ShopProductRankingVO, type ShopTrendRangeParams } from '@/api/mall/order/storeOrder'
import { displayCount, displayFen } from './useOverview'

// displayFen 在此转发导出：排行面板与趋势面板统一从 useTrend 取金额格式化
export { displayFen }

export const TREND_DAY_OPTIONS = [7, 15, 30] as const
export const TREND_MAX_RANGE = 90
export const TREND_RANK_LIMIT = 10
const DATE_RE = /^\d{4}-\d{2}-\d{2}$/
const TIMESTAMP_RE = /^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}$/

export interface TrendQuery {
  days: number
  from?: string
  to?: string
}

/** 闭区间跨度（含首尾两天）；无法解析时返回 0 */
export function trendSpanDays(from: string, to: string): number {
  if (!DATE_RE.test(from) || !DATE_RE.test(to)) return 0
  const start = new Date(`${from}T00:00:00Z`).getTime()
  const end = new Date(`${to}T00:00:00Z`).getTime()
  if (!Number.isFinite(start) || !Number.isFinite(end)) return 0
  return Math.floor((end - start) / 86400000) + 1
}

const QUERY_DAYS: readonly number[] = TREND_DAY_OPTIONS
function queryValue(value: LocationQueryValue | LocationQueryValue[]): string | undefined {
  const first = Array.isArray(value) ? value[0] : value
  return typeof first === 'string' && first ? first : undefined
}

/** 德酒同款校验：days 仅接受 7/15/30（其余按 7）；from/to 成对、格式 YYYY-MM-DD 且跨度 1..90 才算自定义区间，非法回退 days=7 */
export function parseTrendQuery(query: LocationQuery): TrendQuery {
  const rawDays = Number(queryValue(query.days))
  const days = QUERY_DAYS.includes(rawDays) ? rawDays : 7
  const from = queryValue(query.from)
  const to = queryValue(query.to)
  if (from !== undefined || to !== undefined) {
    if (from && to && trendSpanDays(from, to) >= 1 && trendSpanDays(from, to) <= TREND_MAX_RANGE) return { days, from, to }
    return { days: 7 }
  }
  return { days }
}

function normalizeTrendQuery(query: TrendQuery): TrendQuery {
  const days = QUERY_DAYS.includes(query.days) ? query.days : 7
  const from = typeof query.from === 'string' ? query.from : undefined
  const to = typeof query.to === 'string' ? query.to : undefined
  if (from && to && trendSpanDays(from, to) >= 1 && trendSpanDays(from, to) <= TREND_MAX_RANGE) return { days, from, to }
  return { days }
}

/** days 恒写回 URL；自定义区间写 from/to，否则删除 from/to；其余 query 参数原样保留 */
function buildRouteQuery(current: LocationQuery, next: TrendQuery): LocationQuery {
  const merged: Record<string, LocationQueryValue | LocationQueryValue[]> = { ...current }
  merged.days = String(next.days)
  if (next.from && next.to) {
    merged.from = next.from
    merged.to = next.to
  } else {
    delete merged.from
    delete merged.to
  }
  return merged
}

export function validateDailyTrend(data: any, requestedShop: number): ShopDailyTrendVO {
  if (!data || data.shopId !== requestedShop || !Number.isSafeInteger(data.mallShopId) || data.mallShopId <= 0) throw new Error('Invalid shop daily trend')
  if (!DATE_RE.test(data.from) || !DATE_RE.test(data.to) || !TIMESTAMP_RE.test(data.generatedAt)) throw new Error('Invalid shop daily trend')
  if (!Array.isArray(data.days) || data.days.length > TREND_MAX_RANGE ||
    data.days.some((row: any) => !row || !DATE_RE.test(row.date) ||
      ['orders', 'paid', 'validOrders', 'grossFen', 'refundFen', 'netFen'].some(key => displayCount(row[key]) === '—'))) throw new Error('Invalid shop daily trend')
  return data
}

export function validateProductRanking(data: any, requestedShop: number): ShopProductRankingVO {
  if (!data || data.shopId !== requestedShop || !Number.isSafeInteger(data.mallShopId) || data.mallShopId <= 0) throw new Error('Invalid shop product ranking')
  const validateRows = (rows: any) => Array.isArray(rows) && rows.length <= TREND_RANK_LIMIT && !rows.some((row: any) =>
    !row || !Number.isSafeInteger(row.productId) || row.productId <= 0 || typeof row.title !== 'string' || !row.title ||
    ['quantity', 'orders', 'salesFen'].some(key => displayCount(row[key]) === '—'))
  if (!validateRows(data.period_by_quantity) || !validateRows(data.period_by_sales)) throw new Error('Invalid shop product ranking')
  return data
}

export function useTrend(input: { userId: Ref<number>; shopId: Ref<number | undefined>; ready: Ref<boolean>; canReadStats: Ref<boolean> }) {
  const route = useRoute()
  const router = useRouter()
  const trendQuery = ref<TrendQuery>(parseTrendQuery(route.query))
  const trend = ref<ShopDailyTrendVO | null>(null), ranking = ref<ShopProductRankingVO | null>(null)
  const trendError = ref(''), rankingError = ref(''), loadingTrend = ref(false)
  let generation = 0

  function rangeParams(): ShopTrendRangeParams {
    const query = trendQuery.value
    // from/to 成对出现才生效；自定义区间只发 from/to，快捷区间只发 days
    return query.from && query.to ? { from: query.from, to: query.to } : { days: query.days }
  }

  async function pull() {
    const version = ++generation, shop = input.shopId.value
    trend.value = null; ranking.value = null; trendError.value = ''; rankingError.value = ''; loadingTrend.value = false
    if (!input.ready.value || !shop || !input.userId.value || !input.canReadStats.value) return
    loadingTrend.value = true
    const params = rangeParams()
    await Promise.all([
      (async () => {
        try { const data = await getShopDailyTrend(shop, params); if (version === generation) trend.value = validateDailyTrend(data, shop) }
        catch { if (version === generation) trendError.value = '本店经营趋势暂时无法加载' }
      })(),
      (async () => {
        try { const data = await getShopProductRanking(shop, params); if (version === generation) ranking.value = validateProductRanking(data, shop) }
        catch { if (version === generation) rankingError.value = '本店商品排行暂时无法加载' }
      })()
    ])
    if (version === generation) loadingTrend.value = false
  }

  /** 更新时间范围 → 写回 URL（days 恒写；自定义区间写 from/to，否则删） → 重新拉取 */
  function setRange(query: TrendQuery) {
    const next = normalizeTrendQuery(query)
    trendQuery.value = next
    void router.replace({ query: buildRouteQuery(route.query, next) }).catch(() => {})
    void pull()
  }

  watch(() => [input.userId.value, input.shopId.value, input.ready.value, input.canReadStats.value], pull, { immediate: true, flush: 'sync' })
  onScopeDispose(() => { generation++ })

  return { trendQuery, trend, ranking, trendError, rankingError, loadingTrend, setRange, pull }
}
