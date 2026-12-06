<template>
  <div class="river-shortcuts">
    <p v-if="contextLoading && hasBarPages" class="river-shortcuts__empty" role="status">正在核对酒馆入口权限…</p>
    <p v-else-if="contextError && hasBarPages" class="river-shortcuts__empty" role="alert">
      酒馆入口权限暂时无法读取；商城入口仍按原权限显示。
      <el-button link type="primary" @click="loadContext(true)">重新加载</el-button>
    </p>
    <p v-if="visibleGroups.length === 0 && !contextLoading" class="river-shortcuts__empty" role="status">当前账号暂无已授权且已注册的可用入口，请联系店主核对菜单与权限。</p>
    <div class="river-module-grid">
      <section v-for="group in visibleGroups" :key="group.id" class="river-module-group" :aria-labelledby="`river-module-${group.id}`">
        <div class="river-module-heading"><h3 :id="`river-module-${group.id}`">{{ group.title }}</h3><span>{{ group.customerArea }}</span></div>
        <div class="river-module-entries">
          <router-link v-for="shortcut in group.entries" :key="shortcut.path" class="river-shortcut-link" :to="{ path: shortcut.path }">
            <span class="river-shortcut-icon" aria-hidden="true"><Icon :icon="shortcut.icon" :size="22" /></span>
            <span class="river-shortcut-copy"><span class="river-shortcut-label">{{ shortcut.label }}</span><span class="river-shortcut-description">{{ shortcut.description }}</span></span>
          </router-link>
        </div>
      </section>
    </div>
  </div>
</template>

<script setup lang="ts">
import { useConsoleNavigation } from '@/layout/console/useConsoleNavigation'
const { visibleGroups, hasBarPages, contextLoading, contextError, loadContext } = useConsoleNavigation()
</script>

<style scoped>
.river-shortcuts { width:100%; min-width:0; }
.river-shortcuts__empty { margin:0 0 16px; padding:16px; border:1px dashed #594039; border-radius:10px; color:#bca99b; background:#2a2023; font-size:14px; line-height:1.7; }
.river-module-grid { display:grid; grid-template-columns:minmax(0,1fr); gap:0; }
.river-module-group { display:grid; grid-template-columns:180px minmax(0,1fr); gap:22px; min-width:0; padding:22px 0; border-bottom:1px solid #42302f; }
.river-module-heading { min-width:0; padding-top:6px; }
.river-module-heading h3 { margin:0 0 6px; font-size:15px; color:#e5c5a1; font-weight:500; }
.river-module-heading > span { color:#a99589; font-size:12px; line-height:1.6; }
.river-module-entries { display:grid; grid-template-columns:repeat(auto-fit,minmax(min(240px,100%),1fr)); gap:10px; min-width:0; }
.river-shortcut-link { display:flex; min-width:0; min-height:76px; box-sizing:border-box; align-items:flex-start; gap:12px; padding:12px 10px; border-radius:8px; color:#d9c5b5; text-decoration:none; transition:background-color 160ms ease; }
.river-shortcut-link:hover { background:#38242b; }
.river-shortcut-link:focus-visible { outline:2px solid #b98550; outline-offset:2px; background:#38242b; }
.river-shortcut-icon { display:inline-flex; width:36px; height:36px; flex:0 0 36px; align-items:center; justify-content:center; border:1px solid #674539; border-radius:9px; color:#d7aa75; background:#352229; }
.river-shortcut-copy { display:flex; flex:1; min-width:0; flex-direction:column; gap:5px; }
.river-shortcut-label { color:#d9c5b5; font-size:14px; font-weight:500; line-height:1.5; overflow-wrap:anywhere; }
.river-shortcut-description { color:#b19a8e; font-size:12px; line-height:1.7; overflow-wrap:anywhere; }
@media(max-width:1100px) { .river-module-group { grid-template-columns:minmax(0,1fr); gap:12px; } }
@media(prefers-reduced-motion:reduce) { .river-shortcut-link { transition:none; } }
</style>
