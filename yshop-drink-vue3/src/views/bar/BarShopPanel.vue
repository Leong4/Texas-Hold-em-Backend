<template>
  <section class="bar-scope-status" aria-label="酒馆管理范围" :aria-busy="loading">
    <span v-if="loading" role="status">正在核对管理范围…</span>
    <el-alert v-else-if="error" :title="error" type="error" :closable="false" show-icon />
    <el-alert v-else-if="shops.length !== 1" title="本店管理范围未唯一配置，请联系店主核对。" type="warning" :closable="false" show-icon />
    <span v-else>当前操作：{{ selectedShop?.name || '本店范围待配置' }}</span>
    <el-button link :loading="loading" @click="loadContext(true)">刷新管理范围</el-button>
  </section>
</template>
<script setup lang="ts">
import { onMounted } from 'vue'
import { useBarContext } from './useBarContext'
const { shops, selectedShop, loading, error, loadContext } = useBarContext()
onMounted(() => loadContext())
</script>
