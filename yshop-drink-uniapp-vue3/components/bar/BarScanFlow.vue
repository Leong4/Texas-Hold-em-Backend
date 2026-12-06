<template>
  <view class="river-app river-box scan-page" :style="themeStyle">
    <view class="river-header river-box"><button class="icon-button river-box river-button" aria-label="返回发现" @click="$emit('navigate','home')">‹</button><image class="river-logo river-box" :src="brand.assets.logo" mode="aspectFit" :alt="brand.name" /><text class="scan-header-label muted river-box">快捷扫码</text></view>
    <view class="river-content river-box">
      <slot name="notice" />
      <view class="page-heading river-box"><text class="eyebrow river-box">SCAN &amp; GO</text><text class="page-title river-box">{{ entry ? (entry.kind === 'menu' ? '到桌点单' : '牌桌入座') : '扫一扫' }}</text><text class="muted river-box">{{ entry ? tableLabel : '扫描店内桌面码或牌桌码' }}</text></view>
      <template v-if="!entry">
        <view class="scanner-frame river-box"><view class="scan-corner top-left river-box"/><view class="scan-corner top-right river-box"/><text class="scanner-symbol river-box">⌗</text><view class="scan-corner bottom-left river-box"/><view class="scan-corner bottom-right river-box"/></view>
        <button class="primary-button scan-wide river-box river-button" @click="$emit('camera')">打开扫码</button>
        <text class="small scan-help river-box">桌面码进入菜单，牌桌码进入入座流程。</text>
        <view class="scan-input-panel river-box"><text class="muted river-box">也可以粘贴二维码内容</text><input class="scan-input river-box" v-model="raw" aria-label="二维码内容" placeholder="粘贴店内二维码内容" maxlength="2048"/><button class="text-button river-box river-button" @click="$emit('read-code',raw)">识别二维码 →</button></view>
        <view v-if="preview" class="flow-preview river-box"><text class="small river-box">以下仅演示入口，不核销、不付款</text><button class="flow-example river-box river-button" @click="$emit('example','menu')">桌面码预览 <text class="flow-example-label river-box">登录 → 菜单 ↗</text></button><button class="flow-example river-box river-button" @click="$emit('example','battle')">牌桌码预览 <text class="flow-example-label river-box">登录 → 入场券 → 入座 ↗</text></button></view>
      </template>
      <template v-else>
        <view class="entry-summary river-box"><text class="section-title river-box">{{ entry.kind === 'menu' ? '登录后，直接点单' : '入场券核验后入座' }}</text><text class="muted river-box">{{ entry.kind === 'menu' ? '保留桌号，不用再找菜单。' : '已有入场券直接核验；没有券先购票。' }}</text></view>
        <view v-if="!loggedIn" class="empty river-box"><text class="river-box">先登录，再继续</text><button class="primary-button river-box river-button" @click="$emit('navigate','login')">登录并继续</button></view>
        <template v-else-if="entry.kind === 'menu'"><button class="primary-button scan-wide river-box river-button" @click="$emit('navigate','menu')">进入菜单</button></template>
        <template v-else>
          <view v-if="loading" class="notice river-box" role="status">正在查看入场券…</view>
          <view v-else-if="wallet === null && !pending" class="notice river-box" role="alert">入场券暂时无法加载，请稍后重试</view>
          <template v-else><view class="ticket-row river-box"><text class="river-box">可用入场券</text><text class="river-box">{{ hasTicket ? '已有入场券' : '暂无入场券' }}</text></view><text class="small scan-help river-box">普通优惠券不能代替入场券。</text><button v-if="hasTicket || pending" :disabled="busy" class="primary-button scan-wide river-box river-button" :class="{ 'river-button--disabled': busy }" @click="$emit('admit')">{{ busy ? '正在核对…' : pending ? '查询并恢复原入座请求' : '核验入场券并入座' }}</button><button v-else class="primary-button scan-wide river-box river-button" @click="$emit('navigate','menu')">去菜单购票</button><button :disabled="busy" class="text-button river-box river-button" :class="{ 'river-button--disabled': busy }" @click="$emit('refresh')">支付后刷新入场券 ↻</button></template>
          <text v-if="preview" class="small scan-help river-box" >当前为交互预览。付款、扣券和入座不会执行。</text>
        </template>
        <button :disabled="busy || pending" class="text-button river-box river-button" :class="{ 'river-button--disabled': busy || pending }" @click="$emit('reset')">重新扫码</button>
      </template>
      <view v-if="error" class="notice river-box" role="alert">{{ error }}</view>
    </view>
  </view>
</template>
<script setup>
import { riverTheme, resolveBrandTheme, brandStyle } from '../../config/brand-theme.js'
import { computed, ref } from 'vue'
const props=defineProps({theme:{type:Object,default:()=>riverTheme},entry:Object,loggedIn:Boolean,loading:Boolean,wallet:{type:Object,default:null},error:String,tableLabel:{type:String,default:'店内牌桌'},preview:Boolean,busy:Boolean,pending:Boolean})
const brand = computed(() => resolveBrandTheme(props.theme))
const themeStyle = computed(() => brandStyle(brand.value))
defineEmits(['navigate','camera','read-code','example','admit','refresh','reset'])
const raw=ref('')
const hasTicket=computed(()=>Array.isArray(props.wallet?.tickets) && props.wallet.tickets.some(ticket=>Number(ticket.qty)>0))
</script>
<style>
@import './bar-shell.css';
.scan-page .scanner-frame{position:relative;height:208px;margin:12px auto 24px;max-width:250px;display:flex;align-items:center;justify-content:center;background:var(--subtle,#241016);border-radius:18px}.scan-corner{position:absolute;width:28px;height:28px;border-color:var(--highlight,#d8883e);border-style:solid}.top-left{top:14px;left:14px;border-width:2px 0 0 2px;border-radius:8px 0 0 0}.top-right{top:14px;right:14px;border-width:2px 2px 0 0;border-radius:0 8px 0 0}.bottom-left{bottom:14px;left:14px;border-width:0 0 2px 2px;border-radius:0 0 0 8px}.bottom-right{bottom:14px;right:14px;border-width:0 2px 2px 0;border-radius:0 0 8px 0}.scanner-symbol{font-size:64px;color:var(--copper,#b98550)}.river-app .scan-wide{display:block;width:100%;text-align:center}.scan-help{margin:14px 0;line-height:1.8}.scan-input-panel{background:var(--panel,#291018);border:1px solid var(--line,#69412f);border-radius:12px;padding:16px;margin:24px 0}.scan-input-panel .scan-input{display:block;width:100%;min-height:46px;margin:12px 0 0;padding:10px;border:1px solid var(--line,#69412f);background:var(--ink,#19090d);border-radius:8px;color:var(--gold,#f1d99a);font:inherit;font-size:13px}.flow-preview{padding-top:12px}.river-app .flow-example{display:flex;align-items:center;justify-content:space-between;width:100%;padding:18px 0;min-height:58px;border-bottom:1px solid var(--line,#69412f);font-size:13px}.flow-example .flow-example-label{font-size:11px;color:var(--muted,#c3a794)}.entry-summary{display:flex;flex-direction:column;gap:12px;background:var(--panel,#291018);padding:22px 18px;border-radius:12px;border:1px solid var(--line,#69412f)}
/* #ifdef MP-WEIXIN */
/* Reserve the native capsule lane; recovery notices belong below this header. */
.scan-page .river-header{justify-content:flex-start;padding-right:108px}
.scan-page .river-logo{min-width:0;flex-shrink:1}
.scan-page .scan-header-label{display:none}
.scan-page.river-app .river-button--disabled{background:transparent;color:var(--muted,#c3a794);opacity:.55}
.scan-page.river-app .primary-button.river-button--disabled{background:var(--accent,#8f3225);color:var(--gold,#f1d99a)}
.scan-page .text-button{min-height:44px;display:flex;align-items:center}
/* #endif */
</style>
