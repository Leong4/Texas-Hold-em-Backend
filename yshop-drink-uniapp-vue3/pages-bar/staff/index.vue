<template>
  <view class="staff-app river-app river-box" :style="brandStyle(riverTheme)">
    <view class="staff-native-status river-box" :style="{ height: `${statusBarHeight}px` }" />
    <view class="staff-header river-box">
      <button class="staff-back river-box river-button" aria-label="返回" @click="goBack">‹</button>
      <image class="staff-logo river-box" :src="riverTheme.assets.logo" mode="aspectFit" :alt="riverTheme.name" />
    </view>

    <view class="staff-content river-box">
      <text class="staff-eyebrow river-box">{{ riverTheme.copy.staffEyebrow }}</text>
      <text class="staff-title river-box">店员工作台</text>

      <view v-if="state.contextLoading" class="staff-notice river-box" role="status">正在确认员工权限…</view>
      <view v-else-if="!hasSession" class="staff-notice river-box" role="alert">
        <text class="river-box">请先登录后查看员工工作台。</text>
        <button class="staff-inline-action river-box river-button" @click="goLogin">去登录 →</button>
      </view>
      <view v-else-if="!hasAccess" class="staff-notice river-box" role="alert">
        <text class="river-box">{{ state.error || '当前账号没有员工权限。' }}</text>
        <button class="staff-inline-action river-box river-button" @click="refreshPage">重新确认 ↻</button>
      </view>

      <template v-else>
        <view class="staff-shop-section river-box">
          <text class="staff-label river-box">授权门店</text>
          <view v-if="state.context.shops.length > 1" class="staff-shop-list river-box">
            <button v-for="shop in state.context.shops" :key="shop.id"
              class="staff-shop river-box river-button" :class="{ 'staff-shop--active': String(state.shopId) === String(shop.id) }"
              :disabled="state.loading" @click="chooseShop(shop.id)">{{ shop.name }}</button>
          </view>
          <text v-else class="staff-shop-name river-box">{{ state.context.shops[0]?.name }}</text>
        </view>

        <view class="staff-tabs river-box">
          <button v-if="controller.canView('orders')" class="staff-tab river-box river-button"
            :class="{ 'staff-tab--active': state.view === 'orders' }" :disabled="state.loading"
            @click="chooseView('orders')">订单查询</button>
          <button v-if="controller.canView('inventory')" class="staff-tab river-box river-button"
            :class="{ 'staff-tab--active': state.view === 'inventory' }" :disabled="state.loading"
            @click="chooseView('inventory')">SKU库存</button>
        </view>

        <view class="staff-description river-box">
          <text v-if="state.view === 'orders'" class="river-box">仅查看所选授权门店的订单与服务端金额。</text>
          <text v-else class="river-box">商品SKU可售库存，不是客人寄存的酒水。</text>
        </view>

        <view v-if="state.loading" class="staff-notice river-box" role="status">正在读取…</view>
        <view v-else-if="state.error" class="staff-notice river-box" role="alert">
          <text class="river-box">{{ state.error }}</text>
          <button class="staff-inline-action river-box river-button" @click="refreshData">重新加载 ↻</button>
        </view>
        <template v-else-if="state.view === 'orders'">
          <view v-if="!state.rows.length" class="staff-empty river-box">暂无订单</view>
          <view v-for="order in state.rows" :key="order.orderId" class="staff-card river-box">
            <view class="staff-card-top river-box">
              <text class="staff-order-id river-box">订单 {{ order.orderId }}</text>
              <text class="staff-status river-box">{{ staffOrderStatusLabel(order.statusCode) }}</text>
            </view>
            <view class="staff-meta river-box"><text class="river-box">下单时间</text><text class="staff-meta__value river-box">{{ formatTimestamp(order.createTime) }}</text></view>
            <view class="staff-meta river-box"><text class="river-box">商品数量</text><text class="staff-meta__value river-box">{{ order.totalNum === null ? '—' : `${order.totalNum} 件` }}</text></view>
            <view class="staff-meta river-box"><text class="river-box">{{ order.payAsset === 'DRINK_CARD' ? '水卡用量' : order.payAsset === 'CASH' ? '订单金额' : '支付信息' }}</text><text class="staff-meta__value river-box">{{ orderPayment(order) }}</text></view>
          </view>
          <view class="staff-pagination river-box">
            <button class="staff-page-button river-box river-button" :disabled="!controller.canPrevious() || state.loading"
              :class="{ 'staff-page-button--disabled': !controller.canPrevious() || state.loading }"
              @click="changePage(state.pageNo - 1)">上一页</button>
            <text class="staff-page-count river-box">{{ state.pageNo }}</text>
            <button class="staff-page-button river-box river-button" :disabled="!controller.canNext() || state.loading"
              :class="{ 'staff-page-button--disabled': !controller.canNext() || state.loading }"
              @click="changePage(state.pageNo + 1)">下一页</button>
          </view>
        </template>
        <template v-else>
          <view v-if="!state.rows.length" class="staff-empty river-box">暂无商品SKU库存</view>
          <view v-for="item in state.rows" :key="`${item.productId}:${item.skuId}`" class="staff-card river-box">
            <view class="staff-card-top river-box">
              <text class="staff-product-name river-box">{{ item.productName }}</text>
              <text class="staff-status river-box">{{ saleLabel(item.onSale) }}</text>
            </view>
            <view class="staff-meta river-box"><text class="river-box">SKU</text><text class="staff-meta__value river-box">{{ item.sku }}</text></view>
            <view class="staff-meta river-box"><text class="river-box">可售库存</text><text class="staff-meta__value staff-inventory-value river-box">{{ item.stock === null ? '—' : `${item.stock} 件` }}</text></view>
            <view class="staff-meta river-box"><text class="river-box">水卡单价</text><text class="staff-meta__value river-box">{{ item.drinkCardPriceTenths === null ? '—' : formatTenths(item.drinkCardPriceTenths) }}</text></view>
          </view>
          <view class="staff-pagination river-box">
            <button class="staff-page-button river-box river-button" :disabled="!controller.canPrevious() || state.loading"
              :class="{ 'staff-page-button--disabled': !controller.canPrevious() || state.loading }"
              @click="changePage(state.pageNo - 1)">上一页</button>
            <text class="staff-page-count river-box">{{ state.pageNo }}</text>
            <button class="staff-page-button river-box river-button" :disabled="!controller.canNext() || state.loading"
              :class="{ 'staff-page-button--disabled': !controller.canNext() || state.loading }"
              @click="changePage(state.pageNo + 1)">下一页</button>
          </view>
        </template>

        <text class="staff-footer river-box">核销与库存盘点尚未开放</text>
      </template>
    </view>
  </view>
</template>

<script setup>
import { computed, reactive, ref } from 'vue'
import { riverTheme, brandStyle } from '../../config/brand-theme.js'
import { useBrandNavigation } from '../../composables/useBrandNavigation.js'
useBrandNavigation()
import { onHide, onPullDownRefresh, onShow } from '@dcloudio/uni-app'
import { getStaffContext, getStaffInventory, getStaffOrders } from '../../api/bar-staff.js'
import { BAR_API_URL } from '../../config/index.js'
import { formatFen, formatTenths, formatTimestamp } from '../../utils/bar-format.js'
import { createStaffWorkbench, hasStaffWorkbenchAccess, staffOrderStatusLabel, staffSessionKey } from '../../utils/staff-context.js'

const statusBarHeight = typeof uni !== 'undefined' && typeof uni.getWindowInfo === 'function'
  ? (uni.getWindowInfo().statusBarHeight || 0)
  : 0
const pageVisible = ref(false)
const hasSession = ref(false)
let activeSession = ''

function currentSession() {
  return staffSessionKey({ apiScope: BAR_API_URL || '' })
}

const controller = createStaffWorkbench({
  getContext: getStaffContext,
  getOrders: getStaffOrders,
  getInventory: getStaffInventory,
  isSessionCurrent: session => pageVisible.value && activeSession === session && currentSession() === session,
  wrapState: reactive,
})
const state = controller.state
const hasAccess = computed(() => hasStaffWorkbenchAccess(state.context))

async function refreshPage() {
  activeSession = currentSession()
  hasSession.value = Boolean(activeSession)
  const authorized = await controller.refreshContext(activeSession)
  if (authorized && pageVisible.value && activeSession === currentSession()) await controller.loadData()
}

async function refreshData() {
  if (state.context && activeSession && activeSession === currentSession()) return controller.loadData()
  return refreshPage()
}

function chooseShop(shopId) {
  return controller.selectShop(shopId)
}

function chooseView(view) {
  return controller.selectView(view)
}

function changePage(pageNo) {
  return controller.setPage(pageNo)
}

function orderPayment(order) {
  if (order.payAsset === 'DRINK_CARD') return formatTenths(order.drinkCardTenthsPayable)
  if (order.payAsset === 'CASH') return formatFen(order.payPriceFen)
  return '支付信息待确认'
}

function saleLabel(value) {
  if (value === true || value === 1) return '可售'
  if (value === false || value === 0) return '停售'
  return '状态待确认'
}

function goBack() {
  if (typeof uni === 'undefined') return
  if (typeof uni.navigateBack === 'function') {
    uni.navigateBack({ delta: 1, fail: () => uni.reLaunch({ url: '/pages/shell/shell' }) })
    return
  }
  uni.reLaunch({ url: '/pages/shell/shell' })
}

function goLogin() {
  uni.navigateTo({ url: '/pages-user/login/login' })
}

onShow(() => {
  pageVisible.value = true
  void refreshPage()
})

onHide(() => {
  pageVisible.value = false
  activeSession = ''
  hasSession.value = false
  controller.clear()
})

onPullDownRefresh(async () => {
  try {
    await refreshPage()
  } finally {
    uni.stopPullDownRefresh()
  }
})
</script>

<style scoped>
@import '../../components/bar/bar-shell.css';

.staff-app {
  --staff-ink: var(--ink, #19090d);
  --staff-panel: var(--panel, #291018);
  --staff-gold: var(--gold, #f1d99a);
  --staff-muted: var(--muted, #c3a794);
  --staff-line: var(--line, #69412f);
  min-height: 100vh;
  padding-bottom: calc(28px + env(safe-area-inset-bottom));
  color: var(--staff-gold);
  background: var(--staff-ink);
  font-family: system-ui, -apple-system, 'PingFang SC', sans-serif;
}

.staff-native-status {
  background: var(--staff-ink);
}

.staff-app .river-button {
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

.staff-header {
  display: grid;
  grid-template-columns: 38px minmax(0, 1fr);
  align-items: center;
  gap: 12px;
  padding: 12px 22px 16px;
  border-bottom: 1px solid var(--staff-line);
}

.staff-app .staff-back.river-button {
  width: 38px;
  height: 44px;
  border: 1px solid var(--staff-line);
  border-radius: var(--brand-button-radius, 10px);
  color: var(--staff-gold);
  font-size: 28px;
  text-align: center;
}

.staff-logo {
  width: 144px;
  max-width: 100%;
  height: 40px;
  object-fit: contain;
  filter: var(--brand-logo-filter, invert(1) sepia(0.45));
  mix-blend-mode: var(--brand-logo-blend, screen);
}

.staff-content {
  max-width: 720px;
  margin: 0 auto;
  padding: 25px 24px 0;
}

.staff-eyebrow {
  display: block;
  color: var(--price, #d2a572);
  font-size: 10px;
  letter-spacing: 2px;
}

.staff-title {
  display: block;
  margin: 8px 0 25px;
  color: var(--staff-gold);
  font-family: Georgia, serif;
  font-size: 29px;
  letter-spacing: 2px;
}

.staff-notice,
.staff-empty {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 18px 0;
  border-top: 1px solid var(--staff-line);
  border-bottom: 1px solid var(--staff-line);
  color: var(--staff-muted);
  font-size: 13px;
}

.staff-app .staff-inline-action.river-button {
  min-height: 44px;
  padding: 6px 12px;
  border: 1px solid var(--staff-line);
  border-radius: var(--brand-button-radius, 10px);
  color: var(--staff-gold);
  font-size: 13px;
  text-align: center;
}

.staff-shop-section {
  padding: 15px 0;
  border-top: 1px solid var(--staff-line);
  border-bottom: 1px solid var(--staff-line);
}

.staff-label {
  display: block;
  margin-bottom: 10px;
  color: var(--staff-muted);
  font-size: 11px;
}

.staff-shop-list {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.staff-app .staff-shop.river-button,
.staff-app .staff-tab.river-button {
  min-height: 44px;
  padding: 0 14px;
  border: 1px solid var(--staff-line);
  border-radius: var(--brand-button-radius, 10px);
  color: var(--staff-muted);
  font-size: 13px;
  text-align: center;
}

.staff-app .staff-shop--active.river-button,
.staff-app .staff-tab--active.river-button {
  border-color: var(--highlight, #d8883e);
  color: var(--staff-gold);
  background: var(--selected, #3b1b20);
}

.staff-shop-name {
  color: var(--staff-gold);
  font-size: 15px;
}

.staff-tabs {
  display: flex;
  gap: 10px;
  padding-top: 18px;
}

.staff-description {
  padding: 12px 0 4px;
  color: var(--staff-muted);
  font-size: 11px;
}

.staff-card {
  margin-top: 14px;
  padding: 15px 14px 12px;
  border: 1px solid var(--staff-line);
  border-radius: var(--brand-card-radius, 10px);
  background: var(--staff-panel);
}

.staff-card-top,
.staff-meta,
.staff-pagination {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.staff-card-top {
  min-height: 34px;
  padding-bottom: 9px;
  border-bottom: 1px solid var(--staff-line);
}

.staff-order-id,
.staff-product-name {
  min-width: 0;
  overflow-wrap: anywhere;
  color: var(--staff-gold);
  font-size: 14px;
}

.staff-status {
  flex: 0 0 auto;
  color: var(--highlight, #d8883e);
  font-size: 11px;
}

.staff-meta {
  min-height: 38px;
  color: var(--staff-muted);
  font-size: 12px;
}

.staff-meta__value {
  max-width: 70%;
  color: var(--staff-gold);
  text-align: right;
  overflow-wrap: anywhere;
}

.staff-inventory-value {
  font-family: Georgia, serif;
  font-size: 17px;
}

.staff-pagination {
  margin-top: 20px;
}

.staff-app .staff-page-button.river-button {
  min-width: 82px;
  min-height: 44px;
  padding: 0 12px;
  border: 1px solid var(--staff-line);
  border-radius: var(--brand-button-radius, 10px);
  color: var(--staff-gold);
  font-size: 12px;
  text-align: center;
}

.staff-page-button--disabled {
  opacity: 0.4;
}

.staff-page-count {
  color: var(--staff-muted);
  font-size: 12px;
}

.staff-footer {
  display: block;
  margin-top: 28px;
  padding-top: 14px;
  border-top: 1px solid var(--staff-line);
  color: var(--staff-muted);
  font-size: 10px;
  text-align: center;
  letter-spacing: 1px;
}

/* Keep the custom header clear of the native capsule on narrow WeChat screens. */
/* #ifdef MP-WEIXIN */
.staff-header {
  padding-right: 118px;
}
/* #endif */
</style>
