<template>
  <view class="bar-tables" :style="themeStyle" :class="{ 'bar-tables--single': singleScreen }">
    <view class="table-toolbar">
      <view class="table-heading">
        <text class="table-heading-title">{{ activeTable?.name || '店内牌桌' }}</text>
        <text class="table-heading-status">{{ loading ? '正在刷新座位…' : summary.label }}</text>
      </view>
      <button class="table-icon-button" :disabled="loading" aria-label="刷新牌桌座位" @click="$emit('refresh')">
        <text class="table-refresh-symbol">↻</text>
      </button>
      <button class="table-icon-button" :disabled="scanDisabled" aria-label="扫码核验入场券并入座" @click="scan">
        <view class="table-scan-icon"><view class="table-scan-line" /></view>
      </button>
    </view>

    <view class="table-tabs-scroll" :class="{ 'table-tabs-scroll--grid': tables.length >= 3 }">
      <view class="table-tabs" :class="{ 'table-tabs--grid': tables.length >= 3, 'table-tabs--three': tables.length === 3 }" role="tablist" aria-label="选择牌桌">
        <button v-for="table in tables" :key="table.tableCode" class="table-tab"
          :class="{ 'table-tab--active': activeTable?.tableCode === table.tableCode }"
          role="tab" :aria-label="`${table.name}，${tableSummary(table, stale).label}`" :aria-selected="activeTable?.tableCode === table.tableCode"
          @click="chooseTable(table.tableCode)">
          <text class="table-tab-name">{{ table.name }}</text>
          <text class="table-tab-status">{{ tableTabSummary(table) }}</text>
        </button>
      </view>
    </view>

    <view v-if="!activeTable" class="table-unavailable" role="status">{{ loading ? '正在读取门店牌桌…' : '牌桌暂不可用，请刷新或联系店员' }}</view>
    <template v-else>
      <view v-if="seatConfigWarning" class="table-config-warning" role="status">座位配置待核对，暂不可扫码入座，请联系店员。</view>
      <view v-if="seats.length === 9" class="table-scene" aria-label="九人牌桌座位分布">
        <view class="table-dealer"><text class="table-dealer-label">工作位</text></view>
        <view class="table-felt">
          <image v-if="brand.assets.felt" class="table-texture" :src="brand.assets.felt" mode="aspectFill" aria-hidden="true" alt="" />
          <view class="table-felt-inner">
            <image class="table-wordmark" :src="brand.assets.logo" mode="aspectFit" :alt="brand.name" />
            <text class="table-felt-name">{{ activeTable.name }}</text>
            <view class="table-river-lines" aria-hidden="true"><view class="table-river-line" /><view class="table-river-line" /><view class="table-river-line" /></view>
          </view>
        </view>
        <button v-for="seat in seats" :key="seat.seatNo" class="table-seat"
          :class="[`table-seat--${seat.state}`, { 'table-seat--selected': selectedSeat === seat.seatNo }]"
          :style="{ left: `${seat.x}%`, top: `${seat.y}%` }"
          :aria-label="`${seat.seatNo}号位，${seat.label}${seat.nickname ? '，' + seat.nickname : ''}，点击查看`"
          @click="selectedSeat = seat.seatNo">
          <text class="table-seat-number">{{ seat.seatNo }}<text class="table-seat-unit">号位</text></text>
          <view v-if="seat.state === 'empty'" class="table-chair" aria-hidden="true"><view class="table-chair-back" /><view class="table-chair-base" /></view>
          <view v-else class="table-seat-avatar" aria-hidden="true">{{ seat.state === 'occupied' ? (seat.nickname ? seat.nickname.slice(0, 1) : '客') : '?' }}</view>
          <text class="table-seat-label">{{ seat.nickname || seat.label }}</text>
          <text v-if="seat.state === 'occupied' && seat.nickname" class="table-seat-occupied">已入座</text>
        </button>
      </view>
      <view v-else-if="seats.length" class="table-seat-grid" role="group" :aria-label="`${activeTable.name}座位状态`">
        <button v-for="seat in seats" :key="seat.seatNo" class="table-seat"
          :class="[`table-seat--${seat.state}`, { 'table-seat--selected': selectedSeat === seat.seatNo }]"
          :aria-label="`${seat.seatNo}号位，${seat.label}${seat.nickname ? '，' + seat.nickname : ''}，点击查看`"
          @click="selectedSeat = seat.seatNo">
          <text class="table-seat-number">{{ seat.seatNo }}号位</text>
          <text class="table-seat-label">{{ seat.nickname || seat.label }}</text>
        </button>
      </view>
      <view v-else class="table-unavailable" role="status">座位配置待核对，请联系店员。</view>
      <view class="table-legend"><view v-if="!seatConfigWarning" class="table-legend-item"><view class="table-legend-dot" /><text>空座</text></view><view v-if="!seatConfigWarning" class="table-legend-item"><view class="table-legend-dot table-legend-dot--occupied" /><text>已入座</text></view><view v-if="seatConfigWarning" class="table-legend-item"><view class="table-legend-dot table-legend-dot--unknown" /><text>待核对</text></view><text class="table-legend-note">座位以刷新结果为准</text></view>
      <view class="table-seat-detail" role="status">
        <text v-if="inspectedSeat">{{ inspectedSeat.seatNo }}号位 · {{ inspectedSeat.label }}{{ inspectedSeat.nickname ? ' · ' + inspectedSeat.nickname : '' }}</text>
        <text v-else-if="seatConfigWarning">座位状态暂不可用于入座，请联系店员。</text>
        <text v-else>点座位查看状态，扫描本桌码核验入场券入座。</text>
      </view>
    </template>
    <button class="table-scan-button" :disabled="scanDisabled" @click="scan">扫码落座</button>
    <text v-if="!singleScreen" class="table-admission-note">{{ seatConfigWarning ? '座位配置待核对，暂不可扫码入座。' : '请扫描本桌牌桌码，核验入场券后入座。' }}</text>
  </view>
</template>

<script setup>
import { riverTheme, resolveBrandTheme, brandStyle } from '../../config/brand-theme.js'
import { computed, ref, watch } from 'vue'
import { customerTables, hasSeatConfigWarning, tableSeats, tableSummary } from '../../utils/table-seats.js'

// Native components must expose their root to the parent's flex viewport.
defineOptions({ options: { virtualHost: true } })
const props = defineProps({theme:{type:Object,default:()=>riverTheme}, singleScreen: Boolean, battles: Object, loading: Boolean, failed: Boolean, shopId: [String, Number] })
const brand = computed(() => resolveBrandTheme(props.theme))
const themeStyle = computed(() => brandStyle(brand.value))
const emit = defineEmits(['refresh', 'navigate'])
const selectedCode = ref(''), selectedSeat = ref(null)
const tables = computed(() => customerTables(props.battles?.tables))
const activeTable = computed(() => tables.value.find(table => table.tableCode === selectedCode.value) || tables.value[0] || null)
const stale = computed(() => props.loading || props.failed)
const seatConfigWarning = computed(() => hasSeatConfigWarning(activeTable.value))
const seats = computed(() => tableSeats(activeTable.value, stale.value))
const summary = computed(() => tableSummary(activeTable.value, stale.value))
const inspectedSeat = computed(() => seats.value.find(seat => seat.seatNo === selectedSeat.value))
const scanDisabled = computed(() => props.loading || props.failed || seatConfigWarning.value || !activeTable.value || !seats.value.length)
function chooseTable(code) { selectedCode.value = code; selectedSeat.value = null }
function scan() { if (!scanDisabled.value) emit('navigate', 'scan') }
function tableTabSummary(table) {
  const value = tableSummary(table, stale.value)
  return value.unknown || !value.count ? '待核对' : `${value.occupied}/${value.count}`
}
watch(tables, () => {
  if (!tables.value.some(table => table.tableCode === selectedCode.value)) {
    selectedCode.value = tables.value[0]?.tableCode || ''
    selectedSeat.value = null
  }
}, { immediate: true })
watch(() => props.shopId, () => { selectedCode.value = tables.value[0]?.tableCode || ''; selectedSeat.value = null })
</script>

<style>
.bar-tables{color:var(--gold,#f1d99a);padding-bottom:16px}
.table-toolbar{display:flex;align-items:center;gap:12px;margin:0 0 18px;padding-bottom:14px;border-bottom:1px solid var(--line,#69412f)}
.table-heading{flex:1;min-width:0;padding:4px 0;background:transparent;border:0;min-height:54px;box-sizing:border-box}
.table-heading-title{display:block;font-size:22px;font-weight:500;line-height:1.35}
.table-heading-status{display:block;color:var(--muted,#c3a794);font-size:12px;line-height:1.5;margin-top:3px}
.bar-tables .table-icon-button,.bar-tables .table-tab,.bar-tables .table-seat,.bar-tables .table-scan-button{margin:0;padding:0;line-height:1.4;font:inherit;color:inherit;background:none;box-sizing:border-box;text-align:center;cursor:pointer}
.bar-tables .table-icon-button::after,.bar-tables .table-tab::after,.bar-tables .table-seat::after,.bar-tables .table-scan-button::after{border:0}
.bar-tables .table-icon-button:focus-visible,.bar-tables .table-tab:focus-visible,.bar-tables .table-seat:focus-visible,.bar-tables .table-scan-button:focus-visible{outline:2px solid var(--gold,#f1d99a);outline-offset:3px}
.bar-tables .table-icon-button{display:flex;align-items:center;justify-content:center;width:44px;height:44px;border:1px solid var(--line,#69412f);border-radius:var(--brand-button-radius,10px);background:transparent;flex-shrink:0}
.table-refresh-symbol{font-size:25px;line-height:1}
.table-scan-icon{position:relative;width:20px;height:20px;border:2px dashed var(--gold,#f1d99a);border-radius:5px;box-sizing:border-box}
.table-scan-line{height:2px;position:absolute;top:7px;left:3px;right:3px;background:var(--gold,#f1d99a)}
.table-tabs-scroll{width:100%;min-width:0;overflow-x:auto;overflow-y:hidden}
.table-tabs{display:flex;gap:12px;margin-bottom:12px;width:100%;box-sizing:border-box}
.table-tabs-scroll--grid{max-height:104px;overflow-x:hidden;overflow-y:auto;overscroll-behavior:contain}
.bar-tables .table-tab{flex:1;min-width:0;min-height:66px;border:1px solid var(--line,#69412f);border-radius:var(--brand-category-radius,10px);background:transparent;padding:10px 14px;text-align:left}
.table-tabs--grid{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:8px;margin-bottom:0}
.table-tabs--three{grid-template-columns:repeat(3,minmax(0,1fr))}
.table-tabs--grid .table-tab{display:flex;flex-direction:column;align-items:flex-start;justify-content:center;gap:2px;width:100%;min-width:0;min-height:44px;padding:4px 6px}
.bar-tables .table-tab--active{background:var(--selected,#32121c);border-color:var(--selected-line,#a67349);box-shadow:none}
.table-tab-name{display:block;font-size:17px;font-weight:500;line-height:1.4}
.table-tabs--grid .table-tab-name{max-width:100%;font-size:14px;line-height:1.2;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.table-tab-status{display:block;font-size:11px;color:var(--muted,#c3a794);line-height:1.5;margin-top:3px}
.table-tabs--grid .table-tab-status{max-width:100%;font-size:10px;line-height:1.2;margin-top:0;white-space:normal}
.table-scene{position:relative;height:400px;width:100%;margin:6px auto 0;max-width:460px}
.table-dealer{position:absolute;top:25%;left:50%;transform:translateX(-50%);width:64px;height:24px;display:flex;align-items:center;justify-content:center;border:0;background:transparent}
.table-dealer-label{font-size:11px;letter-spacing:2px;color:var(--muted,#c3a794);display:block}
.table-felt{overflow:hidden;position:absolute;left:50%;top:34%;width:40%;max-width:144px;height:42%;transform:translateX(-50%);border:1px solid var(--felt-line,#805337);border-radius:50%;padding:7px;box-sizing:border-box;background:var(--felt,#291018)}
.table-texture{position:absolute;inset:0;width:100%;height:100%;opacity:var(--brand-texture-opacity,.45);pointer-events:none}
.table-felt-inner{position:relative;width:100%;height:100%;border:1px solid var(--line,#69412f);border-radius:50%;display:flex;flex-direction:column;justify-content:center;align-items:center;box-sizing:border-box;gap:5px}
.table-wordmark{width:96px;max-width:88%;height:30px;object-fit:contain;filter:var(--brand-logo-filter,invert(1) sepia(.45));mix-blend-mode:var(--brand-logo-blend,screen)}
.table-felt-name{font-size:12px;letter-spacing:2px;line-height:1.5}
.table-river-lines{width:44px;display:flex;flex-direction:column;gap:3px;margin-top:2px}
.table-river-line{height:1px;background:var(--felt-line,#805337);border-radius:50%;opacity:.7}
.bar-tables .table-seat{position:absolute;transform:translate(-50%,-50%);width:20%;height:80px;border:1px solid var(--line,#69412f);border-radius:var(--brand-seat-radius,10px);background:var(--seat,#211015);display:flex;flex-direction:column;align-items:center;justify-content:center;gap:2px;box-shadow:none;overflow:hidden}
.bar-tables .table-seat--occupied{background:var(--occupied,#4b101e);border-color:var(--copper,#b98550)}
.bar-tables .table-seat--unknown{border-style:dashed;color:var(--subdued,#b89f91);background:var(--unknown,#201318)}
.bar-tables .table-seat--selected{outline:1px solid var(--gold,#f1d99a);outline-offset:2px}
.table-seat-grid{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:8px;width:100%;max-width:460px;margin:6px auto 0}
.table-seat-grid .table-seat{position:relative;left:auto;top:auto;transform:none;width:100%;height:auto;min-height:72px;padding:8px;box-sizing:border-box}
.table-seat-number{font-size:16px;font-weight:600;line-height:1.3;display:block}
.table-seat-unit{font-size:10px;font-weight:400;margin-left:2px}
.table-seat-label{display:block;font-size:11px;line-height:1.35;max-width:90%;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.table-seat-occupied{display:block;font-size:9px;line-height:1.2;color:var(--gold,#f1d99a)}
.table-chair{width:24px;height:21px;position:relative;margin:2px 0;flex-shrink:0}
.table-chair-back{position:absolute;top:0;left:5px;width:14px;height:15px;border:1px solid var(--copper,#b98550);border-radius:4px;box-sizing:border-box}
.table-chair-base{position:absolute;left:1px;top:8px;width:22px;height:12px;border:2px solid var(--copper,#b98550);border-top:0;border-radius:0 0 4px 4px;box-sizing:border-box}
.table-seat-avatar{display:flex;align-items:center;justify-content:center;width:22px;height:22px;line-height:22px;font-size:13px;border-radius:50%;background:var(--badge,#bc835733);color:var(--gold,#f1d99a)}
.table-legend{display:flex;align-items:center;gap:14px;margin-top:12px;color:var(--muted,#c3a794);font-size:11px;line-height:1.5;flex-wrap:wrap;row-gap:6px}
.table-legend-item{display:flex;align-items:center;gap:5px}
.table-legend-dot{width:8px;height:8px;border:1px solid var(--copper,#b98550);border-radius:50%;background:var(--seat,#271119)}
.table-legend-dot--occupied{background:var(--marker,#dca866)}
.table-legend-dot--unknown{border-style:dashed;background:var(--unknown,#201318)}
.table-legend-note{margin-left:auto;font-size:11px}
.table-seat-detail{min-height:40px;display:flex;align-items:center;font-size:12px;color:var(--muted,#c3a794);margin:6px 0 10px;overflow-wrap:anywhere;word-break:break-all}
.bar-tables .table-scan-button{width:100%;min-height:48px;padding:12px 16px;border:0;border-radius:var(--brand-button-radius,10px);background:var(--accent,#8f3225);color:var(--gold,#f1d99a);font-weight:600;font-size:17px}
.bar-tables .table-icon-button[disabled],.bar-tables .table-scan-button[disabled]{opacity:.45;cursor:default}
.table-admission-note{display:block;font-size:11px;line-height:1.7;text-align:center;color:var(--muted,#c3a794);margin-top:12px}
.table-unavailable{padding:48px 16px;text-align:center;color:var(--muted,#c3a794);font-size:14px}
.table-config-warning{padding:10px 12px;margin:0 0 8px;border:1px solid var(--copper,#b98550);border-radius:var(--brand-category-radius,10px);color:var(--gold,#f1d99a);font-size:12px;line-height:1.5;text-align:center;background:var(--unknown,#201318)}
@media(max-width:360px){.table-scene{height:380px}.bar-tables .table-seat{height:76px;gap:1px}.table-heading-title{font-size:18px}.table-toolbar{gap:8px}.bar-tables .table-icon-button{width:44px}.bar-tables .table-tab{padding:10px}.table-wordmark{width:88px;height:28px}.table-legend{gap:10px}}

/* Keep viewport layout inside the native component style boundary. */
.bar-tables.bar-tables--single{position:relative;flex:1;min-height:0;padding:0 0 8px;display:flex;flex-direction:column}
.bar-tables--single .table-toolbar{position:relative;width:100%;gap:8px;margin:0 0 2px;padding:5px 8px;border:1px solid var(--line,#69412f);border-radius:var(--brand-category-radius,12px);background:linear-gradient(135deg,var(--felt,#291018),var(--seat,#211015));box-sizing:border-box}
.bar-tables--single .table-heading{display:block;flex:1;min-height:0;padding:0}
.bar-tables--single .table-heading-title{font-size:18px;line-height:1.3}
.bar-tables--single .table-heading-status{font-size:11px;line-height:1.3;margin-top:2px}
.bar-tables--single .table-tabs-scroll{flex-shrink:0;width:100%;max-height:104px;margin-bottom:4px;box-sizing:border-box}
.bar-tables--single .table-tabs{gap:8px;margin-bottom:0}
.bar-tables--single .table-tab{min-height:44px;padding:4px 10px}
.bar-tables--single .table-tab-name{font-size:15px;line-height:1.2}
.bar-tables--single .table-tab-status{font-size:11px;line-height:1.2;margin-top:2px}
.bar-tables--single .table-scene{flex:1;min-height:300px;height:auto;margin:0 auto}
.bar-tables--single .table-dealer{top:23%;width:44px;height:16px}
.bar-tables--single .table-dealer-label{font-size:10px;line-height:1.2;letter-spacing:1px}
.bar-tables--single .table-felt{top:33%;width:40%;max-width:none;height:44%;padding:5px}
.bar-tables--single .table-wordmark{height:24px;max-width:88%}
.bar-tables--single .table-felt-name{font-size:11px;letter-spacing:1px}
.bar-tables--single .table-seat{width:17.5%;height:60px;gap:1px}
.bar-tables--single .table-seat-number{font-size:15px}
.bar-tables--single .table-seat-label{font-size:11px;line-height:1.3}
.bar-tables--single .table-seat-occupied{font-size:10px}
.bar-tables--single .table-chair{width:24px;height:18px;margin:0}
.bar-tables--single .table-seat-avatar{width:18px;height:18px;line-height:18px;font-size:11px}
.bar-tables--single .table-legend{flex-shrink:0;min-height:18px;margin-top:2px;gap:8px;row-gap:0;font-size:10px}
.bar-tables--single .table-legend-note{font-size:10px}
.bar-tables--single .table-seat-detail{flex-shrink:0;min-height:26px;margin:2px 0 2px;font-size:11px;line-height:1.3}
.bar-tables--single .table-scan-button{flex-shrink:0;min-height:44px;padding:10px 12px;font-size:16px}
.bar-tables--single .table-admission-note{flex-shrink:0;margin-top:4px;font-size:10px;line-height:1.3;text-align:center}
@media(max-height:740px){.bar-tables--single .table-seat{height:50px}.bar-tables--single .table-chair,.bar-tables--single .table-seat-avatar{display:none}}
.bar-tables--single .table-tabs--grid .table-tab{padding:4px 6px}
.bar-tables--single .table-seat-grid{flex:1;min-height:0;overflow-y:auto;align-content:start;grid-template-columns:repeat(4,minmax(0,1fr))}
.bar-tables--single .table-seat-grid .table-seat{width:100%;height:auto;min-height:44px;padding:6px 4px}
</style>
