<template>
  <!-- #018 落点统一：扫码换签成功后，菜单页带出「X号桌·N号位」横幅（#001 已确认口径） -->
  <view v-if="seat" class="seat-banner river-box">
    <view class="seat-banner-copy river-box">
      <text class="seat-banner-title river-box">已定位座位：{{ seat.tableCode }} 桌 · {{ seat.seatNo }} 号位</text>
      <text class="seat-banner-note river-box">确认后核验入场券并绑定本座</text>
    </view>
    <button class="seat-banner-button river-box river-button" :disabled="busy" :class="{ 'river-button--disabled': busy }" @click="goAdmit">
      {{ busy ? '核对中…' : '确认入座' }}
    </button>
  </view>
</template>

<script setup>
import { ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { BAR_API_URL } from '../../config/index.js'

const seat = ref(null)
const busy = ref(false)
const seatContextKey = `river_seat_context_v1:${encodeURIComponent(BAR_API_URL || '')}`

function loadSeat() {
  try {
    const raw = uni.getStorageSync(seatContextKey)
    seat.value = raw && raw.tableCode ? raw : null
  } catch (_error) {
    seat.value = null
  }
}

function goAdmit() {
  if (busy.value) return
  busy.value = true
  uni.navigateTo({
    url: '/pages-bar/scan/index',
    complete: () => { setTimeout(() => { busy.value = false }, 600) },
  })
}

onShow(loadSeat)
loadSeat()
</script>

<style scoped>
.seat-banner{display:flex;align-items:center;gap:12px;margin:0 0 16rpx;padding:20rpx 24rpx;background:var(--notice,#30151a);border:1px solid var(--line,#8c6641);border-radius:var(--brand-card-radius,16rpx)}
.seat-banner-copy{flex:1;display:flex;flex-direction:column;gap:6px;min-width:0}
.seat-banner-title{font-size:15px;color:var(--gold,#f1d99a);font-weight:600}
.seat-banner-note{font-size:12px;color:var(--muted,#c8ada1)}
.seat-banner-button{flex-shrink:0;margin:0;background:var(--selected,#422328);color:var(--gold,#f2d99e);font-size:14px}
/* #ifdef MP-WEIXIN */
.seat-banner.river-box{box-sizing:border-box}
.seat-banner-button.river-box{border:0;border-radius:var(--brand-button-radius,10px);padding:10px 16px;min-height:44px;line-height:1.5;font:inherit}
.seat-banner-button.river-box::after{border:0}
/* #endif */
</style>
