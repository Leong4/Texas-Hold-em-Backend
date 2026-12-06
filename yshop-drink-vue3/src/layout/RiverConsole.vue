<template>
  <div class="river-console">
    <a class="console-skip" href="#console-content">跳到页面内容</a>
    <button v-if="menuOpen" class="console-scrim" aria-label="关闭导航" @click="menuOpen = false"></button>
    <aside class="console-sidebar" :class="{ 'is-open': menuOpen }" aria-label="上水运营导航">
      <router-link class="console-brand" to="/index" @click="menuOpen = false"><img :src="wordmark" alt="上水RIVER" /><span>门店运营管理</span></router-link>
      <nav class="console-primary-nav">
        <router-link to="/index" :class="{ 'is-active': route.path === '/index' || route.path === '/bar/operations' }" @click="menuOpen = false"><Icon icon="ep:house" /><span>营业概览</span></router-link>
        <router-link v-for="group in orderedGroups" :key="group.id" :to="group.entries[0].path" :class="{ 'is-active': activeGroup?.id === group.id }" @click="menuOpen = false">
          <Icon :icon="group.entries[0].icon" /><span>{{ groupLabels[group.id] || group.title }}</span>
        </router-link>
        <router-link to="/console/modules" :class="{ 'is-active': route.path === '/console/modules' }" @click="menuOpen = false"><Icon icon="ep:connection" /><span>小程序与业务对照</span></router-link>
        <router-link to="/console/mp-preview" :class="{ 'is-active': route.path === '/console/mp-preview' }" @click="menuOpen = false"><Icon icon="ep:cellphone" /><span>小程序页面预览</span></router-link>
      </nav>
      <details v-if="tavernFeatures.auxiliaryMenus && otherPages.length" class="console-other-nav"><summary>其他已授权功能</summary><router-link v-for="entry in otherPages" :key="entry.path" :to="entry.path" @click="menuOpen = false">{{ entry.label }}</router-link></details>
      <div class="console-sidebar-foot"><span class="console-brand-line"></span><strong>上水有约</strong><small>一杯酒，一场相聚。</small></div>
    </aside>
    <div class="console-body">
      <header class="console-toolbar">
        <button class="console-menu-toggle" aria-label="打开导航" :aria-expanded="menuOpen" @click="menuOpen = !menuOpen"><Icon icon="ep:fold" /></button>
        <div class="console-breadcrumb"><span>上水运营</span><span aria-hidden="true">/</span><strong>{{ pageLabel }}</strong></div>
        <div class="console-toolbar-right">
          <span v-if="hasBarPages && isBarScopePage" class="console-single-shop">{{ contextLoading ? '正在读取本店…' : singleShop ? selectedShop?.name : '本店范围待配置' }}</span>
          <span v-if="!isBarScopePage" class="console-scope-label">账号授权范围</span>
          <UserInfo />
        </div>
      </header>
      <nav v-if="activeGroup" class="console-section-nav" :aria-label="activeGroup.title">
        <router-link v-for="entry in activeGroup.entries" :key="entry.path" :to="entry.path" :aria-current="route.path === entry.path ? 'page' : undefined">{{ entry.label }}</router-link>
      </nav>
      <div v-if="contextError && hasBarPages" class="console-context-error" role="alert">酒馆管理范围暂时无法加载。<button @click="loadContext(true)">重试</button></div>
      <main id="console-content" ref="content" class="console-content" tabindex="-1">
        <section v-if="hasBarPages && isBarScopePage && !scopeReady" class="overview-state" role="status"><h2>核对本店管理范围</h2><p>{{ contextLoading ? '正在读取管理范围…' : contextError || '当前账号需要配置唯一的本店管理范围，请联系店主核对。' }}</p><el-button :loading="contextLoading" @click="loadContext(true)">重新读取</el-button></section>
        <section v-else-if="!enabledTavernRoute(route.path, workbenchModules.flatMap(group => group.entries.map(entry => entry.path)))" class="console-disabled-feature" role="status"><h2>此功能暂未启用</h2><p>上水当前采用店内经营流程。需要启用时由店主确认后配置。</p><router-link to="/index">返回营业概览</router-link></section>
        <router-view v-else-if="routerAlive" v-slot="{ Component, route: pageRoute }"><keep-alive :include="tagsStore.getCachedViews"><component :is="Component" :key="pageRoute.fullPath" /></keep-alive></router-view>
      </main>
    </div>
  </div>
</template>
<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, provide, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { useTagsViewStore } from '@/store/modules/tagsView'
import { UserInfo } from '@/layout/components/UserInfo'
import { useBarContext } from '@/views/bar/useBarContext'
import { useConsoleNavigation } from './console/useConsoleNavigation'
import { tavernFeatures, enabledTavernRoute } from './console/tavernFeatures'
import { workbenchModules } from '@/views/Home/workbenchModules'
import { hasSingleShop } from './console/singleShop'
import wordmark from '@/assets/river/original-wordmark.png'
import './console/console.css'

defineOptions({ name: 'Layout' })
const { t } = useI18n()
const route = useRoute(), tagsStore = useTagsViewStore()
const { selectedShop, shops, shopId } = useBarContext()
const singleShop = computed(() => hasSingleShop(shops.value, shopId.value))
const { visibleGroups, otherPages, hasBarPages, contextLoading, contextError, loadContext } = useConsoleNavigation()
const scopeReady = computed(() => !contextLoading.value && !contextError.value && singleShop.value)
const isBarScopePage = computed(() => route.path === '/index' || route.path.startsWith('/bar/'))
const menuOpen = ref(false), routerAlive = ref(true), content = ref<HTMLElement>()
const groupLabels: Record<string, string> = { orders: '订单与权益', grants: '发券管理', watercards: '水卡管理', menu: '菜单与库存', tables: '牌桌与入座', member: '会员与仓库', ranks: '赛事与积分', settings: '门店与设置' }
const groupOrder = ['orders', 'watercards', 'grants', 'menu', 'tables', 'member', 'ranks', 'settings']
const orderedGroups = computed(() => [...visibleGroups.value].sort((a, b) => groupOrder.indexOf(a.id) - groupOrder.indexOf(b.id)))
const activeGroup = computed(() => visibleGroups.value.find(group => group.entries.some(entry => entry.path === route.path)))
const pageLabel = computed(() => activeGroup.value?.entries.find(entry => entry.path === route.path)?.label || (['/', '/index', '/bar/operations'].includes(route.path) ? '营业概览' : t(String(route.meta.title || '营业概览'))))
provide('reload', async () => { routerAlive.value = false; await nextTick(); routerAlive.value = true })
watch(() => route.fullPath, () => { menuOpen.value = false; content.value?.scrollTo({ top: 0 }) })
function closeOnEscape(event: KeyboardEvent) { if (event.key === 'Escape') menuOpen.value = false }
onMounted(() => { document.documentElement.classList.add('river-console-active'); window.addEventListener('keydown', closeOnEscape) })
onBeforeUnmount(() => { document.documentElement.classList.remove('river-console-active'); window.removeEventListener('keydown', closeOnEscape) })
</script>
