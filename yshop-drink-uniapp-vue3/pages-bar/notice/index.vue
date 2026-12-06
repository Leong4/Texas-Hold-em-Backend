<template>
  <view class="notice-page" :style="themeStyle">
    <uv-status-bar :bg-color="riverTheme.colors.ink" />
    <view class="river-header river-box">
      <view class="river-header-back river-box river-button" role="button" aria-label="返回" @click="goBack">‹</view>
      <text class="river-header-title river-box">店内活动 · 公告</text>
    </view>
    <view class="notice-hero river-box" aria-hidden="true">
      <text class="notice-hero-kicker river-box">RIVER CLUB</text>
      <text class="notice-hero-title river-box">店内公告</text>
      <text class="notice-hero-sub river-box">活动资讯 · 最新安排 · 都在这里</text>
    </view>
    <view class="notice-body river-box">
      <text class="notice-intro river-box">店里的活动与主题海报都在这里；点海报可看完整大图。</text>
      <view v-for="(item, index) in notices" :key="item.img" class="notice-card river-box">
        <text class="notice-card-kicker river-box">{{ item.kicker }}</text>
        <text class="notice-card-title river-box">{{ item.title }}</text>
        <image
          class="notice-card-img river-box"
          :src="item.img"
          mode="widthFix"
          :aria-label="`查看${item.title}海报大图`"
          @click="preview(index)"
        />
        <text class="notice-card-hint river-box">点击海报查看大图</text>
      </view>
      <view v-if="!notices.length" class="notice-empty river-box">
        <text class="river-box">活动预告准备中，敬请期待。</text>
      </view>
      <view class="notice-footer river-box"><text class="river-box">落日之后，上水相见。</text></view>
    </view>
  </view>
</template>

<script setup>
// 公告栏（2026-11-10 店主拍板卡点1）：工作台发布 → 接口拉取；接口未上线（候选旧包）或为空时回退内置静态海报。
import { computed, getCurrentInstance, ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { riverTheme, brandStyle } from '../../config/brand-theme.js'
import { getNotices } from '../../api/bar.js'
import { SELECTED_SHOP_KEY } from '../../composables/useBarData.js'

const instance = getCurrentInstance()
const themeStyle = computed(() => brandStyle(riverTheme))

// 兜底数据源：品牌美术库正式海报（接口不可用/空时展示）。
const FALLBACK_NOTICES = [
  { kicker: 'POSTER', title: '上水RIVER · 主题海报', img: '/static/notice/poster-01.jpg' },
  { kicker: 'POSTER', title: '上水RIVER · 活动海报', img: '/static/notice/poster-02.jpg' },
]
const notices = ref(FALLBACK_NOTICES)

const loadNotices = async () => {
  const shopId = Number(uni.getStorageSync(SELECTED_SHOP_KEY))
  if (!Number.isSafeInteger(shopId) || shopId <= 0) return
  try {
    const list = await getNotices({ shopId })
    if (Array.isArray(list) && list.length) {
      notices.value = list.map(item => ({
        kicker: item.kicker || 'POSTER',
        title: item.title || '店内公告',
        img: item.img,
      }))
    } else {
      notices.value = FALLBACK_NOTICES
    }
  } catch {
    // 候选旧包无接口（404/500）：回退静态海报，不打扰用户。
    notices.value = FALLBACK_NOTICES
  }
}

const preview = (index) => {
  uni.previewImage({ urls: notices.value.map(item => item.img), current: index })
}
const goBack = () => uni.navigateBack()

onShow(() => {
  // #ifdef MP-WEIXIN
  instance?.proxy?.$scope?.getTabBar?.()?.setData?.({ selected: -1 })
  // #endif
  void loadNotices()
})
</script>

<style>
.notice-page{min-height:100vh;background:radial-gradient(85% 30% at 22% -4%,rgba(216,136,62,.32) 0%,rgba(216,136,62,.10) 45%,rgba(216,136,62,0) 72%),repeating-linear-gradient(135deg,rgba(185,133,80,.045) 0px,rgba(185,133,80,.045) 1px,rgba(185,133,80,0) 1px,rgba(185,133,80,0) 7px),linear-gradient(180deg,#40121b 0%,#33101a 18%,#2a1019 40%,#221017 62%,#1a0d13 80%,#19090d 100%);color:#f1d99a;font-family:system-ui,-apple-system,'PingFang SC',sans-serif}
.river-header{display:flex;align-items:center;gap:14px;padding:14px 20px 10px}
.river-header-back{width:40px;height:40px;display:flex;align-items:center;justify-content:center;border:1px solid rgba(185,133,80,.4);border-radius:12px;color:#f1d99a;font-size:20px}
.river-header-title{font-size:18px;letter-spacing:2px}
.notice-hero{padding:18px 20px 4px;max-width:720px;margin:0 auto}
.notice-hero-kicker{display:block;font-size:10px;letter-spacing:4px;color:#b98550}
.notice-hero-title{display:block;font-family:'Kaiti SC','STKaiti','KaiTi','Baoli SC',serif;font-size:30px;letter-spacing:6px;margin:6px 0 4px}
.notice-hero-sub{display:block;font-size:12px;color:#c3a794;letter-spacing:1px}
.notice-body{padding:6px 20px 40px;max-width:720px;margin:0 auto}
.notice-intro{display:block;font-size:12px;color:#c3a794;padding:6px 0 14px}
.notice-card{background:linear-gradient(165deg,#33202a 0%,#2a1720 55%,#251318 100%);border:1px solid rgba(185,133,80,.34);border-radius:14px;padding:14px;margin-bottom:14px;box-shadow:0 6px 16px rgba(11,3,6,.42),inset 0 1px 0 rgba(241,217,154,.07);display:flex;flex-direction:column;gap:8px}
.notice-card-kicker{font-size:10px;letter-spacing:3px;color:#b98550}
.notice-card-title{font-size:17px;letter-spacing:1px}
.notice-card-img{width:100%;border-radius:10px}
.notice-card-hint{font-size:10px;color:#a58168;text-align:center}
.notice-empty{padding:40px 0;color:#c3a794;font-size:13px;text-align:center}
.notice-footer{padding:22px 0 0;text-align:center;color:#a58168;font-size:11px;letter-spacing:2px}
</style>
