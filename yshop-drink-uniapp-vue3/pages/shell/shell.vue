<template>
  <!-- #017 B 级：单页 + 全局单例 Dock + 内容组件切换。
       tab 间不再 switchTab 重建页面；切换用 240ms cross-fade（transform+opacity，GPU 合成）。 -->
  <view class="shell-root">
    <view class="shell-stage" :key="activeTab">
      <BarPage :page="activePage" />
    </view>
    <view class="shell-dock river-box">
      <view
        v-for="tab in tabs"
        :key="tab.key"
        class="shell-dock-item river-box"
        :class="{ 'shell-dock-item--active': activeTab === tab.key }"
        role="tab"
        :aria-selected="activeTab === tab.key ? 'true' : 'false'"
        :aria-label="tab.text"
        @click="switchTab(tab.key)"
      >
        <view class="shell-dock-icon-wrap river-box">
          <image
            class="shell-dock-icon river-box"
            :class="{ 'shell-dock-icon--active': activeTab === tab.key }"
            :src="'/static/images/tabBar/' + tab.icon + '-warm.png'"
            mode="aspectFit"
            aria-hidden="true"
          />
          <image
            class="shell-dock-icon shell-dock-icon--on river-box"
            :class="{ 'shell-dock-icon--active': activeTab === tab.key }"
            :src="'/static/images/tabBar/' + tab.icon + '-gold.png'"
            mode="aspectFit"
            aria-hidden="true"
          />
        </view>
        <text class="shell-dock-text river-box">{{ tab.text }}</text>
      </view>
    </view>
    <MemberProfilePrompt ref="autoProfilePrompt" mode="auto" />
  </view>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import BarPage from '@/components/bar/BarPage.vue'
import MemberProfilePrompt from '@/components/bar/MemberProfilePrompt.vue'
import { useBrandNavigation } from '@/composables/useBrandNavigation.js'
import { riverTheme } from '../../config/brand-theme.js'
import { storeToRefs } from 'pinia'
import { useMainStore } from '@/store/store'

useBrandNavigation()
const main = useMainStore()
const { shellTab: activeTab } = storeToRefs(main)

// #030：新客一键建资料——shell 常驻自动弹层；onShow + profilePromptAt 双触发
const autoProfilePrompt = ref(null)
onShow(() => { if (autoProfilePrompt.value) autoProfilePrompt.value.tryAutoOpen() })
watch(() => main.profilePromptAt, () => {
  setTimeout(() => { if (autoProfilePrompt.value) autoProfilePrompt.value.tryAutoOpen() }, 300)
})

const tabs = [
  { key: 'home', icon: 'index', text: '发现' },
  { key: 'menu', icon: 'drink', text: '菜单' },
  { key: 'ranks', icon: 'rank', text: '排行榜' },
  { key: 'member', icon: 'mine', text: '我的' },
]

const SHELL_PAGE_MAP = { home: 'home', menu: 'menu', ranks: 'ranks', member: 'member' }
const activePage = computed(() => SHELL_PAGE_MAP[activeTab.value] || 'home')

function switchTab(key) {
  if (activeTab.value === key) return
  main.SET_SHELL_TAB(key)
}
</script>

<style>
/* 单页容器根：任何一帧都不得出现白底/系统灰底（GOAL §4.3） */
.shell-root {
  min-height: 100vh;
  background: var(--ink, #19090d);
  /* 单例 Dock 高度 ≈ 96rpx + 底距 12rpx，再留 40rpx 呼吸位：末行内容不再被浮层压住 */
  padding-bottom: calc(env(safe-area-inset-bottom, 0px) + 180rpx);
}
/* 内容 cross-fade：只用 opacity（GPU 合成），240ms ease-out，禁布局重排动画。
   #019：不能给 shell-stage 留 transform/will-change:transform —— 它会成为 fixed 子元素的包含块，
   导致「我的」页居中弹窗相对内容区而不是视口定位（底部被裁）。 */
.shell-stage {
  animation: shell-fade-in 240ms cubic-bezier(0.4, 0, 0.2, 1);
  will-change: opacity;
}
@keyframes shell-fade-in {
  from { opacity: 0; }
  to { opacity: 1; }
}
/* 单例 Dock：毛玻璃常驻，仅选中态 opacity/过渡切换；双图标常驻渲染，禁止切换瞬间重新解码 */
.shell-dock {
  position: fixed;
  left: 16rpx;
  right: 16rpx;
  bottom: calc(env(safe-area-inset-bottom, 0px) + 12rpx);
  display: flex;
  align-items: center;
  justify-content: space-around;
  padding: 14rpx 8rpx;
  background: rgba(32, 14, 21, 0.92);
  border: 1px solid rgba(140, 102, 65, 0.4);
  border-radius: 24rpx;
  backdrop-filter: blur(18px);
  -webkit-backdrop-filter: blur(18px);
  z-index: 999;
}
.shell-dock-item {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4rpx;
  padding: 4rpx 18rpx;
  transition: opacity 150ms ease-out;
}
.shell-dock-item--active { opacity: 1; }
.shell-dock-item:not(.shell-dock-item--active) { opacity: 0.62; }
.shell-dock-icon-wrap { position: relative; width: 44rpx; height: 44rpx; }
.shell-dock-icon {
  position: absolute;
  inset: 0;
  width: 44rpx;
  height: 44rpx;
  opacity: 1;
  transition: opacity 150ms ease-out;
}
.shell-dock-icon--on { opacity: 0; }
.shell-dock-icon--on.shell-dock-icon--active { opacity: 1; }
.shell-dock-icon:not(.shell-dock-icon--on).shell-dock-icon--active { opacity: 0; }
.shell-dock-text {
  font-size: 20rpx;
  color: var(--muted, #c8ada1);
  transition: opacity 150ms ease-out;
}
.shell-dock-item--active .shell-dock-text { color: var(--gold, #ecc17f); }
/* 尊重系统「减少动态效果」偏好 */
@media (prefers-reduced-motion: reduce) {
  .shell-stage { animation: none; }
  .shell-dock-icon, .shell-dock-text, .shell-dock-item { transition: none; }
}
</style>
