<template>
  <view class="legacy-tab-redirect"></view>
</template>

<script setup>
// #017 B 级：4 tab 已合并进 pages/shell/shell（单页容器）。本页仅作旧深链/分享兜底：
// 进入即重定向到 shell 并带上原 tab 上下文，不再作为独立页面渲染。
import { onShow } from '@dcloudio/uni-app'
import { useMainStore } from '@/store/store'

const main = useMainStore()
main.SET_SHELL_TAB('member')

onShow(() => {
  uni.redirectTo({ url: '/pages/shell/shell' })
})
</script>

<style>
.legacy-tab-redirect { min-height: 100vh; background: #19090d; }
</style>
