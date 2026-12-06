<template>
  <div class="mp-preview">
    <h2>小程序页面预览</h2>
    <p class="mp-preview-note">左侧为管理端；下方为小程序各页面的开发者工具实机渲染（会员态 · 候选数据），用于审阅颜色与组件。真机差异：状态栏与胶囊按钮由微信绘制。</p>
    <iframe
      v-if="previewUrl"
      class="mp-preview-frame"
      :src="previewUrl"
      title="小程序页面预览"
    ></iframe>
    <p v-else class="mp-preview-note" role="alert">未配置预览地址（VITE_MP_PREVIEW_URL）。</p>
  </div>
</template>

<script setup lang="ts">
// 审阅工具页：仅候选/本地验收用。预览地址构建期注入，缺省指向本地画廊服务。
const previewUrl = import.meta.env.VITE_MP_PREVIEW_URL || 'http://127.0.0.1:4174/'
</script>

<style scoped>
.mp-preview { max-width: 1400px; }
.mp-preview h2 { font-size: 18px; font-weight: 500; margin: 0 0 8px; }
.mp-preview-note { color: #c3a794; font-size: 12px; margin: 0 0 16px; }
.mp-preview-frame { width: 100%; height: calc(100vh - 220px); min-height: 480px; border: 1px solid rgba(185, 133, 80, .3); border-radius: 12px; background: #191215; }
</style>
