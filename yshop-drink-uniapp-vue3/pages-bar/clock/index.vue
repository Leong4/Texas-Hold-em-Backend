<template>
  <view class="clock-page">
    <view v-if="item" class="clock-body">
      <view class="clock-head river-box">
        <text class="clock-table river-box">{{ item.tableName || item.tableCode || '赛场' }}</text>
        <text class="clock-format river-box">{{ item.templateName || item.templateCode }} · v{{ item.templateVersion }}</text>
        <text class="clock-status river-box" :class="{ 'is-paused': item.status === 2, 'is-ended': item.status === 3 }">
          {{ item.status === 3 ? '刚结束' : item.status === 2 ? '已暂停' : '进行中' }}
        </text>
      </view>
      <view class="clock-elapsed river-box">
        <text class="clock-elapsed-label river-box">已进行</text>
        <text class="clock-elapsed-value river-box">{{ fmtSec(item.elapsedSec) }}</text>
        <text class="clock-elapsed-minute river-box">（第 {{ item.minuteNo }} 分钟）</text>
      </view>

      <view class="clock-level river-box" :class="{ 'is-break': item.isBreak }">
        <text class="clock-level-no river-box">第 {{ item.levelIndex + 1 }} 级{{ item.isBreak ? ' · 休息' : '' }}</text>
        <text v-if="!item.isBreak" class="clock-blinds river-box">{{ item.smallBlind }} / {{ item.bigBlind }}<text v-if="item.ante" class="clock-ante river-box"> · 前注 {{ item.ante }}</text></text>
        <text class="clock-remaining river-box">本级剩余 {{ fmtSec(item.levelRemainingSec) }}</text>
        <text class="clock-updated river-box" :class="{ stale: staleSec > 60 }">数据更新于 {{ staleSec < 5 ? '刚刚' : staleSec + ' 秒前' }}<template v-if="staleSec > 60"> · 可能已断线</template></text>
      </view>

      <view class="clock-levels river-box">
        <view
          v-for="(level, index) in levelRows" :key="index"
          class="clock-level-row river-box"
          :class="{ current: index === item.levelIndex, past: index < item.levelIndex }"
        >
          <text class="level-no river-box">{{ index + 1 }}</text>
          <text class="level-blinds river-box">{{ level.isBreak ? '休息' : (level.smallBlind + ' / ' + level.bigBlind + (level.ante ? ' / ' + level.ante : '')) }}</text>
          <text class="level-minutes river-box">{{ Math.round(level.durationSec / 60) }} 分钟</text>
        </view>
      </view>
    </view>

    <view v-else class="clock-empty river-box">
      <text class="river-box">{{ loaded ? '当前没有正在进行的赛事' : '正在加载…' }}</text>
    </view>
  </view>
</template>
<script setup>
import { computed, onUnmounted, ref } from 'vue'
import { onShow, onHide, onPullDownRefresh } from '@dcloudio/uni-app'
import { getClockLive } from '../../api/bar.js'

const item = ref(null)
const loaded = ref(false)
const fetchedAt = ref(0)
const staleSec = ref(0)
let pollTimer = null
let staleTimer = null
const shopId = ref(null)
const tableId = ref(null)

const fmtSec = (sec) => {
  const total = Math.max(0, Math.floor(Number(sec) || 0))
  return String(Math.floor(total / 60)).padStart(2, '0') + ':' + String(total % 60).padStart(2, '0')
}
const levelRows = computed(() => item.value?.levels || [])

const load = async () => {
  if (!shopId.value || !tableId.value) return
  try {
    const res = await getClockLive({ shopId: shopId.value, tableId: tableId.value })
    item.value = res?.item || null
    loaded.value = true
    fetchedAt.value = Date.now()
  } catch (err) {
    loaded.value = true // 断线保持旧数据，仅更新「数据更新于」
  }
}
const startPoll = () => {
  stopPoll()
  load()
  pollTimer = setInterval(load, 10000)
  staleTimer = setInterval(() => {
    staleSec.value = fetchedAt.value ? Math.floor((Date.now() - fetchedAt.value) / 1000) : 0
  }, 1000)
}
const stopPoll = () => {
  if (pollTimer) { clearInterval(pollTimer); pollTimer = null }
  if (staleTimer) { clearInterval(staleTimer); staleTimer = null }
}

onShow(() => {
  const pages = getCurrentPages()
  const current = pages[pages.length - 1]
  const options = current?.$page?.options || current?.options || {}
  shopId.value = options.shopId ? decodeURIComponent(options.shopId) : null
  tableId.value = options.tableId ? decodeURIComponent(options.tableId) : null
  startPoll()
})
onHide(stopPoll)
onUnmounted(stopPoll)
onPullDownRefresh(() => { load().finally(() => uni.stopPullDownRefresh()) })
</script>
<style>
.clock-page { min-height: 100vh; background: var(--ink, #19090d); padding: 16px 12px calc(32px + env(safe-area-inset-bottom)); }
.clock-page .river-box { border-radius: 8px; }
.clock-head { display: flex; flex-direction: column; gap: 6px; padding: 20px 16px; background: var(--panel, #291018); border: 1px solid var(--copper, #b98550); }
.clock-table { font-size: 26px; color: var(--gold, #f1d99a); letter-spacing: 2px; }
.clock-format { font-size: 13px; color: rgba(241, 217, 154, 0.72); }
.clock-status { align-self: flex-start; font-size: 12px; padding: 3px 10px; border-radius: 999px; background: rgba(88, 196, 140, 0.15); color: #58c48c; border: 1px solid rgba(88, 196, 140, 0.4); }
.clock-status.is-paused { background: rgba(224, 180, 92, 0.15); color: #e0b45c; border-color: rgba(224, 180, 92, 0.4); }
.clock-status.is-ended { background: rgba(160, 160, 160, 0.12); color: #9a9a9a; border-color: rgba(160, 160, 160, 0.35); }
.clock-elapsed { display: flex; align-items: baseline; gap: 10px; padding: 18px 16px; margin-top: 12px; background: linear-gradient(165deg, #33202a, #251318); border: 1px solid var(--line, rgba(185, 133, 80, 0.3)); }
.clock-elapsed-label { font-size: 12px; color: var(--muted, #a58168); }
.clock-elapsed-value { font-family: Georgia, serif; font-size: 42px; color: var(--gold, #f1d99a); }
.clock-elapsed-minute { font-size: 13px; color: rgba(241, 217, 154, 0.7); }
.clock-level { display: flex; flex-direction: column; gap: 8px; padding: 18px 16px; margin-top: 12px; background: var(--wine-deep, #4b101e); border: 1px solid var(--copper, #b98550); }
.clock-level.is-break { background: var(--panel, #291018); }
.clock-level-no { font-size: 17px; color: var(--gold, #f1d99a); }
.clock-blinds { font-family: Georgia, serif; font-size: 30px; color: #f4ead2; }
.clock-ante { font-size: 14px; color: rgba(244, 234, 210, 0.7); }
.clock-remaining { font-size: 14px; color: rgba(241, 217, 154, 0.85); }
.clock-updated { font-size: 11px; color: var(--muted, #a58168); }
.clock-updated.stale { color: #d05a4e; }
.clock-levels { margin-top: 12px; background: var(--panel, #291018); border: 1px solid var(--line, rgba(185, 133, 80, 0.3)); overflow: hidden; }
.clock-level-row { display: flex; align-items: center; gap: 14px; padding: 12px 16px; border-bottom: 1px solid var(--line, rgba(185, 133, 80, 0.2)); }
.clock-level-row:last-child { border-bottom: none; }
.clock-level-row.current { background: var(--active, #633021); }
.clock-level-row.past { opacity: 0.45; }
.level-no { width: 28px; font-family: Georgia, serif; font-size: 16px; color: var(--highlight, #d8883e); }
.level-blinds { flex: 1; font-size: 14px; color: #f4ead2; }
.level-minutes { font-size: 12px; color: var(--muted, #a58168); }
.clock-empty { padding: 80px 0; text-align: center; color: var(--muted, #a58168); font-size: 14px; letter-spacing: 2px; }
</style>
