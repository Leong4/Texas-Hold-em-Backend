<template>
  <div class="console-overview">
    <header class="overview-heading"><div><p>营业概览</p><h1>{{ selectedShop?.name || '上水运营工作台' }}</h1><span>从今天的订单，到每一张桌位。</span></div><div class="overview-refresh"><small v-if="updatedAt">更新于 {{ updatedAt }}</small><label class="overview-auto"><el-switch v-model="autoOn" size="small" :disabled="!ready" aria-label="自动刷新开关" /><span>自动刷新 · 30 秒</span></label><el-button :loading="loading" :disabled="!ready" @click="refresh()"><Icon icon="ep:refresh" />刷新数据</el-button></div></header>
    <section class="overview-metrics" :aria-busy="loading" aria-label="本店订单统计"><div v-for="metric in metrics" :key="metric.label" class="overview-metric"><span>{{ metric.label }}</span><strong>{{ loading ? '—' : metric.value }}</strong><small>{{ metric.note }}</small><small v-if="metric.comparison !== undefined" class="overview-metric-compare" :aria-label="metric.comparison === null ? '较昨日：暂无对比数据' : `较昨日：${formatComparison(metric.comparison)}`">较昨日 {{ formatComparison(metric.comparison) }}</small></div></section>
    <div class="overview-data-note"><span v-if="stats">{{ stats.statDate }} · 北京时间自然日 · 订单数按创建时间；净收入=今日订单实收−退款（退款归属订单日）· 数据截至 {{ stats.generatedAt }}</span><span v-else-if="statsError" role="alert">{{ statsError }}，可刷新重试。</span><span v-else-if="contextLoading" role="status">正在核对管理门店与权限…</span><span v-else-if="!ready">本店管理范围尚未就绪，请联系店主核对。</span><span v-else-if="!canReadStats">当前账号未开通统计权限；可使用已授权业务功能。</span></div>
    <section class="overview-panel overview-queue"><header><div><p>先处理这些</p><h2>订单与履约</h2></div><Icon icon="ep:document-checked" :size="23" /></header>
      <router-link v-if="orderEntry" :to="{ path: orderEntry.path, query: { orderStatus: '1' } }" class="overview-queue-row"><span class="queue-symbol"><Icon icon="ep:coffee-cup" /></span><span><strong>待履约订单</strong><small>查看已付款、尚未履约的订单</small></span><b>{{ loading ? '—' : displayCount(stats?.pendingFulfillment) }}</b><span aria-hidden="true">›</span></router-link>
      <router-link v-if="orderEntry" :to="{ path: orderEntry.path, query: { orderStatus: '5' } }" class="overview-queue-row"><span class="queue-symbol"><Icon icon="ep:refresh-left" /></span><span><strong>退款处理中</strong><small>进入全部退款单，核对申请与处理状态</small></span><b>{{ loading ? '—' : displayCount(stats?.refunding) }}</b><span aria-hidden="true">›</span></router-link>
      <p v-if="!orderEntry" class="overview-state">当前账号未开放订单管理。</p><p class="overview-footnote">付款、履约和权益发放分别核对，避免漏单。</p>
    </section>
    <section v-if="canReadStats" class="overview-panel overview-status" aria-label="订单状态构成"><header><div><p>状态与占比</p><h2>订单状态构成</h2></div><span>全部订单 · 点击按状态筛选</span></header>
      <router-link v-if="statusCount && statusCount.refundPendingReview > 0" :to="{ path: statusEntryPath, query: { orderStatus: '5' } }" class="overview-queue-row"><span class="queue-symbol"><Icon icon="ep:refresh-left" /></span><span><strong>退款待核对</strong><small>本店提交中的退款申请，请及时核对处理</small></span><b>{{ displayCount(statusCount.refundPendingReview) }} 笔</b><span aria-hidden="true">›</span></router-link>
      <p v-if="loading && !statusCount" class="overview-state" role="status">正在读取订单状态…</p>
      <p v-else-if="!ready && !statusCount" class="overview-state">本店管理范围尚未就绪，请联系店主核对。</p>
      <p v-else-if="!statusCount" class="overview-state" role="alert">{{ statusCountError || '本店订单状态分布暂时无法加载' }}，可刷新重试。</p>
      <template v-else>
        <router-link v-for="row in visibleStatusRows" :key="row.key" class="overview-queue-row status-row" :to="statusRowTarget(row.key)"><span class="status-row-main"><strong>{{ row.label }}</strong><i class="status-row-track" aria-hidden="true"><span class="status-row-fill" :style="{ width: statusRowWidth(row.orders) }"></span></i></span><b>{{ displayCount(row.orders) }}</b><span aria-hidden="true">›</span></router-link>
        <p v-if="!visibleStatusRows.length" class="overview-state">当前门店暂无订单记录</p>
      </template>
    </section>
    <section v-if="canReadStats" class="overview-panel overview-trend" aria-label="经营趋势"><header><div><p>近段经营 · 按日</p><h2>经营趋势</h2></div><div class="trend-controls"><el-radio-group v-model="trendQuery.days" size="small" :disabled="!ready" @change="onQuickRange"><el-radio-button :label="7">近7日</el-radio-button><el-radio-button :label="15">近15日</el-radio-button><el-radio-button :label="30">近30日</el-radio-button></el-radio-group><el-date-picker v-model="dateRange" class="trend-picker" type="daterange" value-format="YYYY-MM-DD" size="small" :clearable="false" start-placeholder="开始日期" end-placeholder="结束日期" :disabled="!ready" @change="onCustomRange" /></div></header>
      <p v-if="loadingTrend && !trend" class="overview-state" role="status">正在读取经营趋势…</p>
      <p v-else-if="!ready && !trend" class="overview-state">本店管理范围尚未就绪，请联系店主核对。</p>
      <p v-else-if="!trend" class="overview-state" role="alert">{{ trendError || '本店经营趋势暂时无法加载' }}，可刷新重试。</p>
      <p v-else-if="trendEmpty" class="overview-state">所选区间暂无订单数据</p>
      <Echart v-else :height="280" :options="trendChartOption" />
      <p class="trend-footnote">数据截至 {{ trend?.generatedAt || '—' }} · 账期口径：净额=当日订单实收−退款（退款归属订单日）</p>
    </section>
    <section v-if="canReadStats" class="overview-panel overview-ranking" aria-label="商品排行"><header><div><p>本店卖出最多 · 同一时间范围</p><h2>商品排行</h2></div><span>Top 10 · 与趋势面板共用时间范围</span></header>
      <p v-if="loadingTrend && !ranking" class="overview-state" role="status">正在读取商品排行…</p>
      <p v-else-if="!ready && !ranking" class="overview-state">本店管理范围尚未就绪，请联系店主核对。</p>
      <p v-else-if="!ranking" class="overview-state" role="alert">{{ rankingError || '本店商品排行暂时无法加载' }}，可刷新重试。</p>
      <el-tabs v-else class="ranking-tabs">
        <el-tab-pane label="按数量">
          <template v-if="rankingByQuantity.length">
            <div v-for="(row, index) in rankingByQuantity" :key="row.productId" class="ranking-row"><span class="ranking-rank" :class="{ 'is-top': index < 3 }">{{ index + 1 }}</span><strong class="ranking-title">{{ row.title }}</strong><b>{{ displayCount(row.quantity) }} 件</b></div>
          </template>
          <p v-else class="overview-state">所选区间暂无商品销量</p>
        </el-tab-pane>
        <el-tab-pane label="按金额">
          <template v-if="rankingBySales.length">
            <div v-for="(row, index) in rankingBySales" :key="row.productId" class="ranking-row"><span class="ranking-rank" :class="{ 'is-top': index < 3 }">{{ index + 1 }}</span><strong class="ranking-title">{{ row.title }}</strong><b>{{ displayFen(row.salesFen) }}</b></div>
          </template>
          <p v-else class="overview-state">所选区间暂无商品销量</p>
        </el-tab-pane>
      </el-tabs>
    </section>
    <section v-if="quickEntries.length" class="overview-quick-actions" aria-label="常用操作">
      <header><div><p>按当前账号授权显示</p><h2>常用操作</h2></div><span>仅链接到已授权业务页</span></header>
      <div class="overview-quick-grid">
        <router-link v-for="entry in quickEntries" :key="entry.path" :to="entry.path" class="overview-quick-link">
          <span class="overview-quick-icon" aria-hidden="true"><Icon :icon="entry.icon" /></span>
          <span><strong>{{ entry.label }}</strong><small>{{ entry.description }}</small></span>
          <span class="overview-quick-arrow" aria-hidden="true">›</span>
        </router-link>
      </div>
    </section>
    <section class="overview-panel overview-tables"><header><div><p>顾客端 · 店内牌桌</p><h2>当前桌位</h2></div><router-link v-if="tableEntry" :to="tableEntry.path" class="overview-text-link">管理桌台 ›</router-link></header>
      <p v-if="loading" class="overview-state" role="status">正在读取座位…</p><p v-else-if="tablesError" class="overview-state" role="alert">{{ tablesError }}，可刷新重试。</p><p v-else-if="!canReadTables" class="overview-state">当前账号未开放桌台查询。</p><p v-else-if="tables?.length === 0" class="overview-state">当前门店尚未配置桌台，可前往桌台管理新增。</p>
      <div v-else-if="tables" class="overview-table-list"><div v-for="table in tables" :key="table.id" class="overview-table-row"><div><strong>{{ table.name }}</strong><small>{{ seatSummary(table) }}</small></div><div class="overview-seat-grid" :aria-label="`${table.name}座位状态`"><span v-for="seat in tableSeatStates(table)" :key="seat.number" :class="`is-${seat.state}`" :title="`${seat.number}号位 · ${seatLabels[seat.state]}`">{{ seat.number }}<i class="seat-reader">号位 {{ seatLabels[seat.state] }}</i></span></div></div></div>
      <div class="overview-seat-legend"><span><i></i>空座</span><span><i class="is-occupied"></i>已入座</span><span><i class="is-unknown"></i>待核对</span></div>
    </section>
    <section class="overview-directory"><header><div><p>与顾客小程序一致</p><h2>门店经营与配置</h2></div><span>按当前账号授权显示</span></header><PanelGroupT /></section>
    <details v-if="canViewPlatformStats" class="overview-platform" @toggle="platformOpen = ($event.target as HTMLDetailsElement).open"><summary>全平台报表<span>仅管理员 · 与本店数据分开查看</span></summary><PlatformReport v-if="platformOpen" /></details>
  </div>
</template>
<script setup lang="ts">
import { computed, ref, toRef, watch } from 'vue'
import { ElMessage } from 'element-plus'
import type { EChartsOption } from 'echarts'
import { tavernFeatures } from '@/layout/console/tavernFeatures'
import { hasSingleShop } from '@/layout/console/singleShop'
import { canReadPlatformReport } from '@/layout/console/reportPermissions'
import { useUserStore } from '@/store/modules/user'
import { useBarContext } from '@/views/bar/useBarContext'
import { useConsoleNavigation } from '@/layout/console/useConsoleNavigation'
import PanelGroupT from '@/views/Home/PanelGroupT.vue'
import PlatformReport from './PlatformReport.vue'
import { displayCount, formatComparison, tableSeatStates, useOverview } from './useOverview'
import { displayFen, trendSpanDays, TREND_MAX_RANGE, useTrend } from './useTrend'
import type { BarTable } from '@/api/bar/tables'
const user = useUserStore()
const { selectedShop, shops, shopId, loading: contextLoading, error: contextError, hasPermission } = useBarContext()
const { visibleGroups } = useConsoleNavigation()
const entries = computed(() => visibleGroups.value.flatMap(group => group.entries))
const orderEntry = computed(() => entries.value.find(entry => entry.path === '/mall/order/store-order'))
const tableEntry = computed(() => entries.value.find(entry => entry.path === '/bar/tables'))
const quickPaths = ['/mall/product/store-product', '/mall/coupons', '/bar/members', '/bar/fulfillment', '/bar/competition', '/bar/staff']
const quickEntries = computed(() => quickPaths.flatMap(path => {
  const entry = entries.value.find(candidate => candidate.path === path)
  return entry ? [entry] : []
}))
const hasAdminPermission = (permission: string) => user.getPermissions.includes('*:*:*') || user.getPermissions.includes(permission)
const ready = computed(() => !contextLoading.value && !contextError.value && hasSingleShop(shops.value, shopId.value))
const canReadStats = computed(() => Boolean(orderEntry.value) && hasAdminPermission('order:store-order:query'))
const canReadTables = computed(() => Boolean(tableEntry.value) && hasPermission('bar:table:write'))
const autoOn = ref(true)
const { stats, tables, statusCount, loading, statsError, tablesError, statusCountError, updatedAt, refresh } = useOverview({ userId: toRef(() => user.getUser.id), shopId, ready, canReadStats, canReadTables, autoRefresh: autoOn })
const { trendQuery, trend, ranking, trendError, rankingError, loadingTrend, setRange } = useTrend({ userId: toRef(() => user.getUser.id), shopId, ready, canReadStats })
// 时间范围控件：快捷区间绑定 trendQuery.days，自定义区间经校验（跨度 ≤ 90）后生效，超限恢复原值
const dateRange = ref<[string, string] | undefined>(
  trendQuery.value.from && trendQuery.value.to ? [trendQuery.value.from, trendQuery.value.to] : undefined
)
watch(() => [trendQuery.value.from, trendQuery.value.to], ([from, to]) => {
  dateRange.value = from && to ? [from, to] : undefined
})
function onQuickRange() { setRange({ days: trendQuery.value.days }) }
function onCustomRange(value: unknown) {
  const range = Array.isArray(value) && typeof value[0] === 'string' && typeof value[1] === 'string' ? value as [string, string] : undefined
  if (!range) return
  const span = trendSpanDays(range[0], range[1])
  if (span < 1 || span > TREND_MAX_RANGE) {
    ElMessage.warning(`自定义区间最长 ${TREND_MAX_RANGE} 天，已恢复原区间`)
    dateRange.value = trendQuery.value.from && trendQuery.value.to ? [trendQuery.value.from, trendQuery.value.to] : undefined
    return
  }
  setRange({ days: trendQuery.value.days, from: range[0], to: range[1] })
}
const trendRows = computed(() => trend.value?.days ?? [])
const trendEmpty = computed(() => !trendRows.value.length || trendRows.value.every(row => row.orders === 0))
const trendChartOption = computed<EChartsOption>(() => {
  const rows = trendRows.value
  const rowByDate = new Map(rows.map(row => [row.date, row] as const))
  return {
    grid: { left: 10, right: 16, top: 42, bottom: 4, containLabel: true },
    legend: { top: 2, right: 0, icon: 'roundRect', itemWidth: 14, itemHeight: 8, textStyle: { color: '#bfa89b', fontSize: 11 } },
    tooltip: {
      trigger: 'axis',
      backgroundColor: '#2a1c22', borderColor: '#48312f', textStyle: { color: '#f1d7b0', fontSize: 12 },
      formatter: (params: any) => {
        const first = Array.isArray(params) ? params[0] : params
        const row = rowByDate.get(String(first?.axisValue ?? ''))
        if (!row) return ''
        return [`<b>${row.date}</b>`, `单量：${row.orders}`, `有效订单：${row.validOrders}`, `毛额：¥${(row.grossFen / 100).toFixed(2)}`, `退款：¥${(row.refundFen / 100).toFixed(2)}`, `净额：¥${(row.netFen / 100).toFixed(2)}`].join('<br/>')
      }
    },
    xAxis: { type: 'category', data: rows.map(row => row.date), axisLine: { lineStyle: { color: '#48312f' } }, axisTick: { show: false }, axisLabel: { color: '#b19684', fontSize: 10, formatter: (value: string) => value.slice(5) } },
    yAxis: [
      { type: 'value', name: '单量', minInterval: 1, nameTextStyle: { color: '#a68e81', fontSize: 10 }, axisLabel: { color: '#b19684', fontSize: 10 }, splitLine: { lineStyle: { color: '#3c2b2c' } } },
      { type: 'value', name: '净收入·元', nameTextStyle: { color: '#a68e81', fontSize: 10 }, axisLabel: { color: '#b19684', fontSize: 10, formatter: (value: string | number) => `¥${value}` }, splitLine: { show: false } }
    ],
    series: [
      { name: '单量', type: 'bar', data: rows.map(row => row.orders), barMaxWidth: 18, itemStyle: { color: '#bd9474', borderRadius: [3, 3, 0, 0] } },
      { name: '净收入·元', type: 'line', yAxisIndex: 1, data: rows.map(row => Number((row.netFen / 100).toFixed(2))), smooth: true, symbolSize: 5, lineStyle: { color: '#f1d7b0', width: 2 }, itemStyle: { color: '#f1d7b0' } }
    ]
  }
})
const rankingByQuantity = computed(() => ranking.value?.period_by_quantity ?? [])
const rankingBySales = computed(() => ranking.value?.period_by_sales ?? [])
const metrics = computed<{ label: string; value: string; note: string; comparison?: number | null }[]>(() => [
  { label: '今日下单', value: displayCount(stats.value?.todayOrders), note: '今日创建的全部订单', comparison: stats.value?.comparison.orders ?? null },
  { label: '有效订单', value: displayCount(stats.value?.validOrders), note: '今日创建 · 已付款 · 未整单退款', comparison: stats.value?.comparison.paid ?? null },
  { label: '待履约', value: displayCount(stats.value?.pendingFulfillment), note: '已付款 · 未履约 · 无退款' },
  { label: '今日净收入', value: displayFen(stats.value?.netRevenueFen), note: '按订单日账期 · 已扣退款', comparison: stats.value?.comparison.revenue ?? null }
])
const seatLabels: Record<string,string> = { empty: '空座', occupied: '已入座', unknown: '待核对' }
function seatSummary(table: BarTable) { const seats = tableSeatStates(table); if (!seats.length) return '座位配置待核对'; const count = seats.filter(seat => seat.state === 'occupied').length; return `${count} / ${seats.length} 已入座${seats.some(seat => seat.state === 'unknown') ? ' · 部分待核对' : ''}` }
// 状态行跳转映射：后端复合状态 key → 订单列表 orderStatus 筛选值；TO_REVIEW / UNKNOWN 跳全部
const STATUS_ROW_QUERY: Record<string, string> = { UNPAID: '0', PAID_UNSHIPPED: '1', SHIPPED: '2', COMPLETED: '4', REFUNDING: '5', PARTIAL_REFUNDED: '5', REFUNDED: '5', DELETED: '6' }
const statusEntryPath = computed(() => orderEntry.value?.path ?? '/mall/order/store-order')
const visibleStatusRows = computed(() => (statusCount.value?.rows ?? []).filter(row => row.orders > 0))
function statusRowTarget(key: string): { path: string; query: Record<string, string> } {
  const orderStatus = STATUS_ROW_QUERY[key]
  return { path: statusEntryPath.value, query: orderStatus !== undefined ? { orderStatus } : {} }
}
function statusRowWidth(orders: number) {
  const total = statusCount.value?.total ?? 0
  return total > 0 ? `${((orders / total) * 100).toFixed(1)}%` : '0%'
}
const canViewPlatformStats = computed(() => tavernFeatures.platformReports && canReadPlatformReport(user.getPermissions, user.getRoles))
const platformOpen = ref(false)
</script>
<style scoped>
.console-overview{width:100%}.overview-heading{display:flex;justify-content:space-between;align-items:end;gap:20px;margin:3px 0 28px}.overview-heading p,.overview-panel header p,.overview-directory header p{color:#bd9474;margin:0 0 6px;font-size:11px;letter-spacing:1px}.overview-heading h1{margin:0 0 10px;font-size:28px;font-weight:500;letter-spacing:1px}.overview-heading>div>span{color:#b19c90;font-size:13px}.overview-refresh{display:flex;align-items:center;flex-wrap:wrap;justify-content:flex-end;gap:12px}.overview-refresh small{color:#a58c80;font-size:11px}.overview-auto{display:inline-flex;align-items:center;gap:7px;color:#a58c80;font-size:11px;cursor:pointer}
.overview-metrics{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));border:1px solid #48312f;border-radius:12px;background:#281b20}.overview-metric{display:flex;flex-direction:column;align-items:flex-start;padding:22px 24px;min-width:0;gap:6px}.overview-metric+.overview-metric{border-left:1px solid #48312f}.overview-metric>span{color:#bfa89b;font-size:12px}.overview-metric strong{color:#f1d7b0;font-size:32px;font-weight:500;letter-spacing:-.5px;overflow-wrap:anywhere}.overview-metric small{color:#a68e81;font-size:11px}.overview-metric .overview-metric-compare{color:#bd9474}.overview-data-note{min-height:37px;padding:9px 2px 10px;color:#a58e82;font-size:11px;line-height:1.6}
.overview-panel{background:#24191d;border:1px solid #44302f;border-radius:12px;padding:24px;min-width:0;margin:8px 0 22px}.overview-panel header,.overview-directory header,.overview-quick-actions header{display:flex;align-items:center;justify-content:space-between;gap:16px;margin-bottom:18px}.overview-panel h2,.overview-directory h2,.overview-quick-actions h2{font-size:18px;font-weight:500;margin:0;color:#ebd5bd}.overview-queue-row{display:flex;align-items:center;gap:13px;padding:17px 0;border-top:1px solid #3c2b2c}.overview-queue-row strong{display:block;font-weight:500;font-size:14px;color:#deccbb}.overview-queue-row small{display:block;margin-top:5px;color:#ad9486;font-size:11px}.overview-queue-row b{margin-left:auto;color:#f1d5aa;font-size:24px;font-weight:500}.queue-symbol{flex:0 0 36px;width:36px;height:36px;border:1px solid #644433;border-radius:9px;display:grid;place-items:center;color:#d9ac75;background:#332029}.overview-text-link{display:inline-flex;align-items:center;gap:9px;color:#d7b28b!important;font-size:12px;padding:8px 0}.overview-footnote{margin:8px 0 0;color:#a58e80;font-size:11px}.overview-state{padding:18px 0;color:#b5a194;font-size:13px;line-height:1.7}
.overview-quick-actions{margin:0 0 22px;padding:23px 24px;border:1px solid #44302f;border-radius:12px;background:#24191d}.overview-quick-actions header{margin-bottom:12px}.overview-quick-actions header p{margin:0 0 6px;color:#bd9474;font-size:11px;letter-spacing:1px}.overview-quick-actions header>span{color:#ad9383;font-size:11px}.overview-quick-grid{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:6px 12px}.overview-quick-link{display:flex;align-items:flex-start;gap:11px;min-width:0;min-height:68px;padding:12px 10px;border-radius:8px;color:#d9c5b5;text-decoration:none}.overview-quick-link:hover{background:#38242b}.overview-quick-link:focus-visible{outline:2px solid #b98550;outline-offset:2px}.overview-quick-icon{display:grid;place-items:center;flex:0 0 34px;width:34px;height:34px;border:1px solid #674539;border-radius:9px;color:#d7aa75;background:#352229}.overview-quick-link strong{display:block;color:#dfc8b2;font-size:13px;font-weight:500;line-height:1.5;overflow-wrap:anywhere}.overview-quick-link small{display:block;margin-top:4px;color:#ad9486;font-size:11px;line-height:1.6;overflow-wrap:anywhere}.overview-quick-arrow{margin-left:auto;color:#d2ac7c;font-size:18px;line-height:1.3}
.overview-table-row{display:flex;justify-content:space-between;align-items:center;gap:18px;padding:14px 0;border-top:1px solid #3e2c2d}.overview-table-row strong{font-size:15px;font-weight:500;color:#ddc7af}.overview-table-row small{display:block;margin-top:6px;color:#b19684;font-size:11px}.overview-seat-grid{display:grid;grid-template-columns:repeat(9,24px);gap:5px}.overview-seat-grid>span{position:relative;display:grid;place-items:center;border:1px solid #6b4e3b;width:24px;height:29px;border-radius:5px;color:#ba9d82;font-size:11px}.overview-seat-grid .is-occupied{background:#bb925c;color:#25151a;border-color:#bb925c}.overview-seat-grid .is-unknown{border-style:dashed;border-color:#746362;color:#c1adaa}.overview-seat-legend{display:flex;gap:18px;margin-top:16px;color:#ac9687;font-size:11px}.overview-seat-legend>span{display:flex;align-items:center;gap:6px}.overview-seat-legend i{width:7px;height:7px;border:1px solid #997653;border-radius:2px}.overview-seat-legend i.is-occupied{background:#bb925c}.overview-seat-legend i.is-unknown{border-style:dashed}.seat-reader{position:absolute;width:1px;height:1px;padding:0;margin:-1px;overflow:hidden;clip:rect(0,0,0,0);white-space:nowrap}
.overview-status header>span{color:#ad9383;font-size:11px}.status-row-main{display:flex;align-items:center;gap:12px;flex:1;min-width:0}.status-row-main strong{flex:0 0 auto;font-size:13px}.status-row-track{display:block;flex:1;max-width:220px;height:6px;border-radius:3px;background:#48312f;overflow:hidden}.status-row-fill{display:block;height:100%;border-radius:3px;background:#bd9474}
.overview-directory{padding:24px;border:1px solid #44302f;border-radius:12px;background:#24191d}.overview-directory header{margin-bottom:0}.overview-directory header>span{color:#ad9383;font-size:11px}.overview-platform{margin-top:24px;padding:20px 24px;border:1px solid #44302f;border-radius:10px}.overview-platform summary{color:#d5baa0;cursor:pointer;font-size:13px}.overview-platform summary>span{margin-left:16px;color:#a58e82;font-size:11px}
.overview-trend header{flex-wrap:wrap;gap:12px}.trend-controls{display:flex;align-items:center;justify-content:flex-end;flex-wrap:wrap;gap:10px}.trend-picker{width:250px}.trend-footnote{margin:14px 0 0;color:#a58e80;font-size:11px;line-height:1.6}
.overview-trend :deep(.el-radio-button__inner){background:#2e2027;border-color:#48312f;color:#cbb3a3;box-shadow:none}.overview-trend :deep(.el-radio-button__original-radio:checked+.el-radio-button__inner){background:#bd9474;border-color:#bd9474;color:#25151a;box-shadow:-1px 0 0 0 #bd9474,1px 0 0 0 #bd9474}
.overview-trend :deep(.el-date-editor.el-input__wrapper){background:#2e2027;box-shadow:0 0 0 1px #48312f inset}
.overview-ranking header>span{color:#ad9383;font-size:11px}.ranking-row{display:flex;align-items:center;gap:13px;padding:13px 0;border-top:1px solid #3c2b2c}.ranking-row:first-child{border-top:0}.ranking-rank{flex:0 0 26px;width:26px;height:26px;border:1px solid #644433;border-radius:8px;display:grid;place-items:center;color:#d9ac75;background:#332029;font-size:12px}.ranking-rank.is-top{background:#bd9474;border-color:#bd9474;color:#25151a}.ranking-title{flex:1;min-width:0;font-weight:500;font-size:14px;color:#deccbb;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.ranking-row b{margin-left:auto;color:#f1d5aa;font-size:15px;font-weight:500}
.overview-ranking :deep(.el-tabs__item){color:#a68e81}.overview-ranking :deep(.el-tabs__item.is-active){color:#f1d7b0}.overview-ranking :deep(.el-tabs__active-bar){background-color:#bd9474}.overview-ranking :deep(.el-tabs__nav-wrap::after){background-color:#3c2b2c}
@media(max-width:1280px){.overview-seat-grid{grid-template-columns:repeat(5,24px);gap:5px}.overview-metric{padding:20px}}@media(max-width:1000px){.overview-quick-grid{grid-template-columns:repeat(2,minmax(0,1fr))}.overview-seat-grid{grid-template-columns:repeat(9,24px)}.overview-metrics{grid-template-columns:repeat(2,minmax(0,1fr))}.overview-metric:nth-child(3){border-left:0}.overview-metric:nth-child(n+3){border-top:1px solid #48312f}}@media(max-width:560px){.overview-heading{align-items:flex-start;flex-direction:column}.overview-heading h1{font-size:24px}.overview-refresh{justify-content:flex-start}.overview-panel,.overview-directory,.overview-quick-actions{padding:18px}.overview-quick-grid{grid-template-columns:minmax(0,1fr)}.overview-quick-actions header{align-items:flex-start;flex-direction:column;gap:7px}.overview-metric{padding:17px 15px}.overview-metric strong{font-size:27px}.overview-metric small{font-size:10px}.overview-seat-grid{grid-template-columns:repeat(5,24px)}.overview-directory header{align-items:flex-start;flex-direction:column;gap:7px}.overview-platform summary>span{display:block;margin:7px 0 0}.trend-controls{justify-content:flex-start}}
</style>
