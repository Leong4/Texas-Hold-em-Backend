<template>
  <!-- #ifdef MP-WEIXIN -->
  <uv-status-bar v-if="!['home', 'tables'].includes(page)" :bg-color="riverTheme.colors.ink" />
  <!-- #endif -->
  <BarExperience
    :page="page"
    :status-bar-height="statusBarHeight"
    :nav-pad-top="navPadTop"
    :data="data"
    :shops="shops"
    :selected-shop="selectedShop"
    :loading="loading"
    :error="error"
    :logged-in="isLoggedIn && !data.authRequired && error?.kind !== 'auth'"
    :rank-period="rankPeriod"
    :rank-board="rankBoard"
    :page-no="pageNo"
    @refresh="refresh"
    @select-shop="handleShopChange"
    @navigate="navigate"
    @rank-filter="handleRankFilter"
    @page-change="handlePageChange"
  />
</template>

<script setup>
import { useBrandNavigation } from '@/composables/useBrandNavigation.js'
useBrandNavigation()
import { ref, toRef, watch } from 'vue'
import { onPullDownRefresh, onShow, onReady, onResize, onHide, onUnload, onReachBottom } from '@dcloudio/uni-app'

import BarExperience from './BarExperience.vue'
import { riverTheme } from '../../config/brand-theme.js'
import { useBarData } from '@/composables/useBarData'
import { rememberLoginRedirect } from '@/utils'

const props = defineProps({
  page: {
    type: String,
    required: true,
  },
})

// Read native insets only once the page viewport exists; CSS owns its height.
const statusBarHeight = ref(0)
// 2026-11-11 店主反馈：返回键要与右上角胶囊对齐 → 头部行 padding-top 取胶囊顶相对状态栏的偏移。
// 仅 MP-WEIXIN 赋值（该端渲染 uv-status-bar 内衬）；其余平台保持 null 走 CSS 基线。
const navPadTop = ref(null)
function updateWindowInsets() {
  if (typeof uni.getWindowInfo === 'function') {
    statusBarHeight.value = Number(uni.getWindowInfo().statusBarHeight) || 0
  }
  // #ifdef MP-WEIXIN
  navPadTop.value = 4
  try {
    const rect = typeof uni.getMenuButtonBoundingClientRect === 'function' ? uni.getMenuButtonBoundingClientRect() : null
    if (rect && Number(rect.top) > 0 && statusBarHeight.value > 0) {
      navPadTop.value = Math.max(0, Number(rect.top) - statusBarHeight.value)
    }
  } catch (e) { /* 胶囊接口不可用时保持典型值 4px */ }
  // #endif
}
onReady(updateWindowInsets)
onResize(updateWindowInsets)

const pageNo = ref(1)
const {
  shops,
  selectedShop,
  loading,
  error,
  data,
  refresh,
  selectShop,
  setRankFilter,
  isLoggedIn,
  rankPeriod,
  rankBoard,
} = useBarData(toRef(props, 'page'), { pageNo, pageSize: 10 })

const TAB_ROUTES = {
  home: '/pages/index/index',
  menu: '/pages/menu/menu',
  ranks: '/pages/ranks/index',
  member: '/pages/mine/mine',
}

const SUBPAGE_ROUTES = {
  orders: '/pages-order/orders/orders',
  tables: '/pages-bar/tables/index',
  records: '/pages-bar/records/index',
  warehouse: '/pages-bar/warehouse/index',
  scan: '/pages-bar/scan/index',
  notice: '/pages-bar/notice/index',
  orders: '/pages-order/orders/orders',
  login: '/pages-user/login/login',
  profile: '/pages-user/mine/userinfo',
  logout: '/pages-user/login/logout',
}

function navigate(routeKey) {
  const key = String(routeKey || '')
  const tabUrl = TAB_ROUTES[key]
  if (tabUrl) {
    // #017 B 级：tab 合并进 shell 单页——shell 内纯组件切换（无跳转动画）；
    // 分包/旧页路径 reLaunch 到 shell（低频）。TAB_ROUTES[key] 形如 /pages/index/index。
    const tabKey = key
    let inShell = false
    try {
      const pages = getCurrentPages()
      inShell = pages.length > 0 && String(pages[pages.length - 1].route) === 'pages/shell/shell'
    } catch (_error) { inShell = false }
    if (inShell) {
      main.SET_SHELL_TAB(tabKey)
      return
    }
    main.SET_SHELL_TAB(tabKey)
    uni.reLaunch({ url: '/pages/shell/shell' })
    return
  }

  const subpageUrl = SUBPAGE_ROUTES[key]
  if (subpageUrl) {
    if (key === 'login') rememberLoginRedirect()
    uni.navigateTo({ url: subpageUrl })
  }
}

function handleShopChange(shop) {
  pageNo.value = 1
  selectShop(shop)
}

function handleRankFilter(period, board) {
  pageNo.value = 1
  setRankFilter(period, board)
}

function handlePageChange(value) {
  const nextPage = Number(value)
  if (!Number.isInteger(nextPage) || nextPage < 1 || nextPage === pageNo.value) {
    return
  }

  pageNo.value = nextPage
  refresh()
}

// 榜单与牌桌在页面可见期间静默刷新；后台桌台配置最迟在下一次成功刷新时显示。
const LIVE_POLL_INTERVAL_MS = { ranks: 30000, tables: 60000 }
let livePollTimer = null
let liveRefreshInFlight = false
function stopLivePolling() {
  if (livePollTimer !== null) {
    clearInterval(livePollTimer)
    livePollTimer = null
  }
}

// #017 B 级（单页 shell）：tab 切换不再跨页，props.page 变化即「页面可见性变化」——
// 与 onShow 同语义：刷新数据 + 按需启停榜单/牌桌静默轮询。旧 tab 页模式 props.page 恒定，watch 不触发，行为不变。
function startLivePollingIfEligible() {
  if (['ranks', 'tables'].includes(String(props.page).toLowerCase()) && livePollTimer === null) {
    livePollTimer = setInterval(async () => {
      // 慢请求期间跳过本轮，避免定时器叠加请求；普通刷新由 loading 标记。
      if (loading.value || liveRefreshInFlight) return
      liveRefreshInFlight = true
      try {
        await refresh({ silent: true })
      } finally {
        liveRefreshInFlight = false
      }
    }, LIVE_POLL_INTERVAL_MS[String(props.page).toLowerCase()])
  }
}

onShow(() => {
  refresh()
  startLivePollingIfEligible()
})

// #022：tab 切换时已加载过的页面直接用缓存秒开，不重新拉接口（列表数据不闪屏）
const PAGE_DATA_KEYS = {
  ranks: 'rankings',
  menu: 'menu',
  member: 'wallet',
  home: 'rankCenter',
  tables: 'battles',
  records: 'assetRecords',
  warehouse: 'coupons',
}
function hasPageData(page) {
  const key = PAGE_DATA_KEYS[String(page).toLowerCase()]
  return Boolean(key && data.value && data.value[key])
}

watch(() => props.page, (page) => {
  pageNo.value = 1
  if (!hasPageData(page)) refresh()
  startLivePollingIfEligible()
})

onHide(stopLivePolling)

onUnload(stopLivePolling)

// v4 §7.4：榜单上拉加载更多（替代灰底分页方块）

onPullDownRefresh(async () => {
  try {
    await refresh()
  } finally {
    uni.stopPullDownRefresh()
  }
})
onReachBottom(() => {
  if (props.page !== 'ranks') return
  const total = Number(data.value && data.value.rankings && data.value.rankings.total) || 0
  if (total > pageNo.value * 10) handlePageChange(pageNo.value + 1)
})
</script>
