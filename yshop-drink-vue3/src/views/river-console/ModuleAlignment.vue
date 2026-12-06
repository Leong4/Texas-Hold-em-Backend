<template>
  <div class="module-alignment">
    <header class="alignment-heading">
      <div>
        <p>能力目录</p>
        <h1>小程序与业务对照</h1>
        <span>从顾客端流程查看现有管理入口、接口与单位。</span>
      </div>
    </header>

    <aside class="alignment-notice" role="note">
      本页只读。状态按当前源码中已有的页面与接口整理；“已有”不代表生产环境已启用或完成真实业务验收。待接入项不请求接口，也不提供写入或启用操作。
    </aside>

    <section class="alignment-list" aria-label="小程序与后台功能对照">
      <article v-for="item in rows" :key="item.id" class="alignment-card">
        <header class="alignment-card-heading">
          <div>
            <h2>{{ item.title }}</h2>
          </div>
          <span class="alignment-status" :class="`is-${item.status}`">{{ statusLabels[item.status] }}</span>
        </header>

        <div class="alignment-fields">
          <section>
            <h3>顾客小程序</h3>
            <p>{{ item.miniProgram }}</p>
          </section>
          <section>
            <h3>管理端</h3>
            <p>{{ item.adminArea }}</p>
            <div v-if="item.adminLinks.length" class="alignment-links">
              <router-link v-for="entry in item.adminLinks" :key="entry.path" :to="entry.path">{{ entry.label }} <span aria-hidden="true">›</span></router-link>
            </div>
            <small v-else-if="item.adminRoutePaths.length" class="alignment-link-note">当前账号没有已授权的对应入口。</small>
            <small v-else class="alignment-link-note">尚无已接入的对应管理入口。</small>
          </section>
          <section>
            <h3>接口</h3>
            <ul>
              <li v-for="api in item.interfaces" :key="api">{{ api }}</li>
            </ul>
          </section>
          <section>
            <h3>单位</h3>
            <p>{{ item.units }}</p>
          </section>
          <section class="alignment-boundary">
            <h3>范围说明</h3>
            <p>{{ item.boundary }}</p>
          </section>
        </div>
      </article>
    </section>

    <footer class="alignment-footer">
      当前保持单店和店内经营流程；预约、排队、打印、外卖、自取及多店入口继续关闭。
    </footer>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useConsoleNavigation } from '@/layout/console/useConsoleNavigation'
import { alignModuleCatalog, moduleCatalog, type ModuleStatus } from './moduleCatalog'

const { visibleGroups } = useConsoleNavigation()
const visibleEntries = computed(() => visibleGroups.value.flatMap((group) => group.entries))
const rows = computed(() => alignModuleCatalog(moduleCatalog, visibleEntries.value))
const statusLabels: Record<ModuleStatus, string> = {
  existing: '已有',
  partial: '部分',
  'not-integrated': '待接入'
}
</script>

<style scoped>
.module-alignment { width: 100%; color: #f0e8dd; }
.alignment-heading { display: flex; align-items: end; justify-content: space-between; gap: 20px; margin: 3px 0 22px; }
.alignment-heading p { margin: 0 0 6px; color: #bd9474; font-size: 11px; letter-spacing: 1px; }
.alignment-heading h1 { margin: 0 0 8px; color: #f0e8dd; font-size: 27px; font-weight: 500; letter-spacing: 1px; }
.alignment-heading span { color: #b19c90; font-size: 13px; }
.alignment-notice { margin: 0 0 20px; padding: 14px 17px; border: 1px solid #765439; border-radius: 9px; color: #d3b99b; background: #30211f; font-size: 12px; line-height: 1.8; }
.alignment-list { display: grid; grid-template-columns: minmax(0, 1fr); gap: 12px; }
.alignment-card { min-width: 0; padding: 20px 22px; border: 1px solid #44302f; border-radius: 11px; background: #24191d; }
.alignment-card-heading { display: flex; align-items: flex-start; justify-content: space-between; gap: 14px; padding-bottom: 14px; border-bottom: 1px solid #42302f; }
.alignment-card-heading h2 { margin: 0; color: #ebd5bd; font-size: 16px; font-weight: 500; }
.alignment-status { flex: 0 0 auto; padding: 4px 10px; border: 1px solid currentColor; border-radius: 999px; font-size: 11px; line-height: 1.4; }
.alignment-status.is-existing { color: #d8bc91; background: #32281f; }
.alignment-status.is-partial { color: #d2a274; background: #342520; }
.alignment-status.is-not-integrated { color: #bd9993; background: #302226; }
.alignment-fields { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 17px 28px; padding-top: 16px; }
.alignment-fields section { min-width: 0; }
.alignment-fields h3 { margin: 0 0 6px; color: #c2a88e; font-size: 11px; font-weight: 500; letter-spacing: .4px; }
.alignment-fields p, .alignment-fields ul { margin: 0; color: #d0c0b5; font-size: 12px; line-height: 1.75; overflow-wrap: anywhere; }
.alignment-fields ul { padding-left: 17px; }
.alignment-fields li + li { margin-top: 2px; }
.alignment-links { display: flex; flex-wrap: wrap; gap: 7px 15px; margin-top: 7px; }
.alignment-links a { color: #dfb982; font-size: 12px; line-height: 1.7; text-decoration: none; }
.alignment-links a:hover { color: #f2d5a7; text-decoration: underline; }
.alignment-links a:focus-visible { outline: 2px solid #e1b981; outline-offset: 3px; border-radius: 3px; }
.alignment-link-note { display: block; margin-top: 7px; color: #a89187; font-size: 11px; line-height: 1.6; }
.alignment-boundary { grid-column: 1 / -1; padding-top: 12px; border-top: 1px solid #392a2b; }
.alignment-footer { margin-top: 18px; color: #a89187; font-size: 11px; line-height: 1.7; }
@media(max-width: 680px) {
  .alignment-heading h1 { font-size: 23px; }
  .alignment-card { padding: 17px; }
  .alignment-fields { grid-template-columns: minmax(0, 1fr); gap: 13px; }
  .alignment-boundary { grid-column: auto; }
}
</style>
