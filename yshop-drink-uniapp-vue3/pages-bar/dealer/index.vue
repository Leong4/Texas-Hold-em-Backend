<template>
  <view class="river-app river-box dealer-page" :style="brandStyle(riverTheme)">
    <!-- #ifdef MP-WEIXIN -->
    <uv-status-bar :bg-color="riverTheme.colors.ink" />
    <!-- #endif -->
    <view class="river-header river-box">
      <button class="icon-button river-box river-button" aria-label="返回" @click="goBack">‹</button>
      <image class="river-logo river-box" :src="riverTheme.assets.logo" mode="aspectFit" :alt="riverTheme.name" />
      <text class="dealer-header-label muted river-box">工作台</text>
    </view>

    <view class="river-content river-box">
      <view class="page-heading river-box">
        <text class="page-title river-box">工作台</text>
        <text class="muted river-box">桌游竞技现场主持：开局、下位与名次结算。</text>
      </view>

      <view v-if="!loggedIn" class="empty river-box">
        <text class="empty-symbol river-box">♧</text>
        <text class="section-title river-box">先登录，再上岗</text>
        <text class="muted river-box">工作台需要店员账号登录后使用。</text>
        <button class="primary-button river-box river-button" @click="goLogin">登录 / 注册</button>
      </view>

      <template v-else-if="view === 'idle'">
        <view class="dealer-panel river-box">
          <text class="section-title river-box">扫码上岗</text>
          <text class="muted river-box">扫描桌边的工作码上岗，一桌一位工作人员；换人须先由在岗人员下岗。</text>
          <text class="small muted river-box">桌游竞技口径：现场对局、名次与赛季积分，与点单消费无关。</text>
          <button class="primary-button river-box river-button" :disabled="busy" :class="{ 'river-button--disabled': busy }" @click="camera">{{ busy ? '正在核对…' : '扫码上岗' }}</button>
        </view>
        <view class="dealer-panel river-box">
          <text class="muted river-box">也可以粘贴工作码内容</text>
          <input class="dealer-input river-box" v-model="pasteRaw" aria-label="工作码内容" placeholder="粘贴 R2 工作码" maxlength="2048" />
          <button class="text-button river-box river-button" :disabled="busy" :class="{ 'river-button--disabled': busy }" @click="readCode(pasteRaw)">识别桌码 →</button>
        </view>
      </template>

      <template v-else-if="view === 'standby'">
        <view class="dealer-panel river-box">
          <view class="section-top river-box"><text class="section-title river-box">在岗桌位</text><text class="small muted river-box">已上岗</text></view>
          <view class="dealer-meta river-box"><text class="river-box">桌号</text><text class="dealer-meta__value river-box">{{ duty?.tableCode || '—' }}</text></view>
          <view class="dealer-meta river-box"><text class="river-box">桌名</text><text class="dealer-meta__value river-box">{{ duty?.tableName || '—' }}</text></view>
        </view>
        <view v-if="settleSummary" class="dealer-panel dealer-panel--ok river-box">
          <text class="section-title river-box">结算已完成</text>
          <text class="river-box">本局 {{ settleSummary.playerCount ?? '—' }} 位玩家参与，共发放 {{ settleSummary.totalPoints ?? '—' }} 积分。</text>
          <text class="small muted river-box">名次与积分已按奖励规则入账，可在荣誉榜查看。</text>
        </view>
        <view class="dealer-panel river-box">
          <view class="section-top river-box"><text class="section-title river-box">开始游戏</text></view>
          <text class="small muted river-box">选择赛制后开局；开局会按当前占用座位自动入局。</text>
          <picker mode="selector" :range="formatOptions" range-key="formatName" :value="formatIndex" :disabled="busy" @change="onFormatChange">
            <view class="dealer-field river-box" role="button" aria-label="选择赛制">
              <text class="river-box">{{ currentFormat?.formatName || '娱乐赛（默认）' }}</text>
              <text class="muted river-box">▾</text>
            </view>
          </picker>
          <button class="primary-button river-box river-button" :disabled="busy" :class="{ 'river-button--disabled': busy }" @click="startRound">{{ busy ? '正在开局…' : '开始游戏' }}</button>
        </view>
        <button class="text-button dealer-release river-box river-button" :disabled="busy" :class="{ 'river-button--disabled': busy }" @click="requestRelease">下岗 ↩</button>
      </template>

      <template v-else-if="view === 'live' || view === 'rejected'">
        <view v-if="view === 'rejected'" class="dealer-panel dealer-panel--pending river-box" role="alert">
          <text class="section-title river-box">店长已驳回本次名次</text>
          <text class="muted river-box">已恢复提交时的名次，请核对后修改并重新结算。</text>
        </view>
        <view class="dealer-panel river-box">
          <view class="section-top river-box"><text class="section-title river-box">{{ liveRound?.name || '当前局' }}</text><text class="small dealer-live-tag river-box">进行中</text></view>
          <view class="dealer-meta river-box"><text class="river-box">赛制</text><text class="dealer-meta__value river-box">{{ liveRound?.formatCode || '—' }}</text></view>
          <view class="dealer-meta river-box"><text class="river-box">开局时间</text><text class="dealer-meta__value river-box">{{ formatTimestamp(liveRound?.startTime) }}</text></view>
        </view>
        <view class="dealer-panel river-box">
          <view class="section-top river-box"><text class="section-title river-box">局内玩家</text><text class="small muted river-box">{{ roundPlayers.length }} 位</text></view>
          <view v-if="!roundPlayers.length" class="dealer-quiet river-box">暂无玩家入局</view>
          <view v-for="player in roundPlayers" :key="player.userId" class="dealer-player river-box">
            <view class="dealer-player-main river-box">
              <text class="dealer-player-name river-box">{{ player.seatNo ?? '—' }}号座 · {{ player.nickname || '会员' }}</text>
              <view class="dealer-player-tags river-box">
                <text class="dealer-tag river-box">{{ joinTypeLabel(player.joinType) }}</text>
                <text class="dealer-tag dealer-tag--state river-box">{{ playerStatusLabel(player.status) }}</text>
              </view>
            </view>
            <button v-if="isPlayerKickable(player)" class="dealer-kick river-box river-button" :disabled="busy" @click="kick(player)">下位</button>
          </view>
        </view>
        <view class="dealer-panel river-box">
          <view class="section-top river-box"><text class="section-title river-box">结束本局</text></view>
          <text class="small muted river-box">为第一、二、三名各选择一位玩家后确认结算；名次与积分按奖励规则发放。</text>
          <picker v-for="(rank, index) in [1, 2, 3]" :key="rank" mode="selector" :range="pickRange" :value="pickIndexOf(index)" :disabled="busy" @change="event => onPickChange(index, event)">
            <view class="dealer-field river-box" role="button" :aria-label="`选择第${rank}名`">
              <text class="river-box">{{ pickLabel(index) || `请选择第${rank}名` }}</text>
              <text class="muted river-box">▾</text>
            </view>
          </picker>
          <button class="primary-button river-box river-button" :disabled="busy || roundPlayers.length < 3" :class="{ 'river-button--disabled': busy || roundPlayers.length < 3 }" @click="settle">{{ busy ? '正在提交…' : '确认结算' }}</button>
        </view>
        <button class="text-button dealer-release river-box river-button" :disabled="busy" :class="{ 'river-button--disabled': busy }" @click="requestRelease">下岗 ↩</button>
      </template>

      <template v-else>
        <view class="dealer-panel dealer-panel--pending river-box">
          <text class="section-title river-box">名次已提交，待店长审批</text>
          <text class="muted river-box">结算已进入店长审批流程，局保持进行中；审批通过后本局自动结束。</text>
          <text class="small muted river-box">可继续等待审批，也可以先下岗，审批不影响已提交的名次。</text>
          <button class="primary-button river-box river-button" :disabled="busy" :class="{ 'river-button--disabled': busy }" @click="reload">刷新局状态 ↻</button>
        </view>
        <button class="text-button dealer-release river-box river-button" :disabled="busy" :class="{ 'river-button--disabled': busy }" @click="requestRelease">下岗 ↩</button>
      </template>

      <view v-if="message" class="notice river-box" role="alert">{{ message }}</view>
    </view>
  </view>
</template>

<script setup>
import { computed, ref } from 'vue'
import { onHide, onShow, onUnload } from '@dcloudio/uni-app'
import { riverTheme, brandStyle } from '../../config/brand-theme.js'
import { useBrandNavigation } from '../../composables/useBrandNavigation.js'
useBrandNavigation()
import cookie from '../../utils/cookie.js'
import { rememberLoginRedirect } from '../../utils/index.js'
import { formatTimestamp } from '../../utils/bar-format.js'
import { parseScanEntry } from '../utils/scan-entry.js'
import { BAR_API_URL } from '../../config/index.js'
import {
  claimDealerDuty,
  getDealerDuty,
  getDealerFormats,
  getDealerRoundCurrent,
  kickDealerSeat,
  releaseDealerDuty,
  settleDealerRound,
  startDealerRound,
} from '../../api/bar.js'
import {
  dealerUiState,
  isPlayerKickable,
  joinTypeLabel,
  playerStatusLabel,
  normalizeApprovalState,
  approvalRankUserIds,
  isDealerRoundPollable,
  settleFailure,
  validateRanks,
} from './state.js'

const message = ref('')
const busy = ref(false)
const visible = ref(false)
const pasteRaw = ref('')
const entry = ref(null)
const duty = ref(null)
const round = ref(null)
const approvalState = ref('NONE')
const approvalRevision = ref(null)
const approvalRanks = ref([])
const settleSummary = ref(null)
const formats = ref([])
const formatIndex = ref(0)
const pickedUserId = ref([null, null, null])
let reloadGeneration = 0

function currentToken() {
  try {
    const value = cookie.get('accessToken')
    return value === null || value === undefined ? '' : String(value)
  } catch (_error) {
    return ''
  }
}
const authLostFor = ref('')
const sessionToken = ref(currentToken())
const loggedIn = computed(() => Boolean(sessionToken.value) && authLostFor.value !== sessionToken.value)

const view = computed(() => dealerUiState({ duty: duty.value, round: round.value, approvalState: approvalState.value }))
const liveRound = computed(() => (round.value && round.value.round) || null)
const roundPlayers = computed(() => (round.value && Array.isArray(round.value.players) ? round.value.players : []))

const formatOptions = computed(() => {
  const rows = formats.value.filter(row => row && row.formatCode)
  if (!rows.length) return [{ formatCode: '', formatName: '娱乐赛（默认）' }]
  const hasDefault = rows.some(row => String(row.formatCode).toUpperCase() === 'ENTERTAINMENT')
  return hasDefault ? rows : [{ formatCode: '', formatName: '娱乐赛（默认）' }, ...rows]
})
const currentFormat = computed(() => formatOptions.value[formatIndex.value] || formatOptions.value[0])

const pickRange = computed(() => roundPlayers.value.map(player =>
  `${player.seatNo ?? '—'}号座 · ${player.nickname || '会员'}（${playerStatusLabel(player.status)}）`))
function pickIndexOf(index) {
  const userId = pickedUserId.value[index]
  const found = roundPlayers.value.findIndex(player => Number(player.userId) === Number(userId))
  return found >= 0 ? found : 0
}
function pickLabel(index) {
  const userId = pickedUserId.value[index]
  const found = roundPlayers.value.findIndex(row => Number(row.userId) === Number(userId))
  return found >= 0 ? pickRange.value[found] : ''
}

function applyRound(current) {
  const next = current && current.round ? current : null
  const previousRoundId = liveRound.value && liveRound.value.tournamentId
  const previousApprovalState = approvalState.value
  const previousApprovalRevision = approvalRevision.value
  round.value = next
  approvalState.value = next ? normalizeApprovalState(current.approvalState) : 'NONE'
  approvalRevision.value = next && typeof current.revision === 'string' ? current.revision : null
  approvalRanks.value = next && Array.isArray(current.approvalRanks) ? current.approvalRanks : []

  const nextRoundId = next && next.round && next.round.tournamentId
  if (!next || String(previousRoundId ?? '') !== String(nextRoundId ?? '')) {
    pickedUserId.value = [null, null, null]
  }
  if (approvalState.value === 'REJECTED') {
    if (previousApprovalState !== 'REJECTED'
      || previousApprovalRevision !== approvalRevision.value
      || String(previousRoundId ?? '') !== String(nextRoundId ?? '')) {
      pickedUserId.value = approvalRankUserIds(approvalRanks.value)
    }
    message.value = '店长已驳回本次名次，请核对后重新提交'
  } else if (approvalState.value === 'PENDING') {
    if (previousApprovalState !== 'PENDING') message.value = '名次已提交，待店长审批，局保持进行中'
  } else if (previousApprovalState === 'PENDING') {
    if (!next || Number(next.round.status) !== 1) {
      settleSummary.value = null
      message.value = '服务端当前没有进行中的牌局'
    } else if (String(previousRoundId ?? '') !== String(nextRoundId ?? '')) {
      settleSummary.value = null
      message.value = '牌局已变化，请核对当前局'
    } else {
      message.value = '待审批状态已解除，请重新核对名次'
    }
  } else if (previousApprovalState === 'REJECTED') {
    message.value = ''
  }
}

function handleLoadError(error) {
  if (error && Number(error.code) === 401) {
    authLostFor.value = currentToken()
    stopRoundPolling()
    return
  }
  message.value = (error && error.message) || '工作台状态加载失败，请稍后重试'
}

function roundContextCurrent(generation, onDuty, token) {
  return visible.value && generation === reloadGeneration
    && currentToken() === token && duty.value?.id === onDuty.id
}

async function reloadRound(expectedGeneration = reloadGeneration) {
  const onDuty = duty.value
  if (!onDuty) return
  const token = currentToken()
  try {
    const current = await getDealerRoundCurrent(onDuty.tableId)
    if (!roundContextCurrent(expectedGeneration, onDuty, token)) return
    applyRound(current)
  } catch (error) {
    if (!roundContextCurrent(expectedGeneration, onDuty, token)) return
    handleLoadError(error)
  }
}

async function reload() {
  const generation = ++reloadGeneration
  if (!loggedIn.value) {
    duty.value = null
    round.value = null
    approvalState.value = 'NONE'
    approvalRevision.value = null
    approvalRanks.value = []
    formats.value = []
    return
  }
  try {
    const onDuty = await getDealerDuty()
    if (!visible.value || generation !== reloadGeneration) return
    duty.value = onDuty || null
    if (onDuty) await Promise.all([loadFormats(generation), reloadRound(generation)])
    else {
      round.value = null
      approvalState.value = 'NONE'
      approvalRevision.value = null
      approvalRanks.value = []
      formats.value = []
    }
  } catch (error) {
    if (generation !== reloadGeneration) return
    handleLoadError(error)
  }
}

// ---------------- idle：扫 R2 上岗 ----------------

function readCode(raw, pendingScanRaw = '') {
  if (busy.value) return
  try {
    entry.value = parseScanEntry(String(raw || ''))
    pasteRaw.value = ''
    message.value = ''
  } catch (error) {
    entry.value = null
    message.value = error.message
    if (pendingScanRaw && pendingScanInFlight === pendingScanRaw) pendingScanInFlight = ''
    return
  }
  void claim(pendingScanRaw)
}

function camera() {
  if (busy.value) return
  uni.scanCode({ onlyFromCamera: true, success: response => readCode(response.result), fail: () => { message.value = '扫码未完成，也可粘贴工作码内容' } })
}

async function claim(pendingScanRaw = '') {
  if (busy.value) {
    if (pendingScanRaw && pendingScanInFlight === pendingScanRaw) pendingScanInFlight = ''
    return
  }
  if (!loggedIn.value) {
    if (pendingScanRaw && pendingScanInFlight === pendingScanRaw) pendingScanInFlight = ''
    goLogin()
    return
  }
  const parsed = entry.value
  if (!parsed || parsed.kind !== 'dealer') { message.value = '请先扫描或粘贴工作码'; return }
  busy.value = true
  const generation = ++reloadGeneration
  const token = currentToken()
  try {
    const onDuty = await claimDealerDuty({ shopId: parsed.shopId, token: parsed.qr })
    if (pendingScanRaw) removePendingScan(pendingScanRaw)
    if (!visible.value || generation !== reloadGeneration || currentToken() !== token) return
    entry.value = null
    duty.value = onDuty || null
    settleSummary.value = null
    message.value = onDuty && (onDuty.tableCode || onDuty.tableName) ? `已上岗 · ${onDuty.tableCode || onDuty.tableName}` : '已上岗'
    await loadFormats(generation)
    await reloadRound(generation)
  } catch (error) {
    if (!visible.value || generation !== reloadGeneration || currentToken() !== token) return
    if (error && Number(error.code) === 401) authLostFor.value = currentToken()
    else message.value = (error && error.message) || '上岗失败，请稍后重试'
  } finally {
    busy.value = false
    if (pendingScanRaw && pendingScanInFlight === pendingScanRaw) pendingScanInFlight = ''
  }
}

// ---------------- standby：赛制 + 开局 ----------------

async function loadFormats(expectedGeneration = null) {
  if (expectedGeneration !== null && expectedGeneration !== reloadGeneration) return
  formats.value = []
  formatIndex.value = 0
  const shopId = duty.value && duty.value.shopId
  if (shopId === null || shopId === undefined || shopId === '') {
    formats.value = []
    formatIndex.value = 0
    return
  }
  let rows = []
  try {
    const result = await getDealerFormats(shopId)
    rows = Array.isArray(result) ? result : []
  } catch (_error) {
    // 赛制接口未上线或失败：降级为「娱乐赛（默认）」，formatCode 置空由后端兜底。
  }
  if (expectedGeneration !== null && expectedGeneration !== reloadGeneration) return
  formats.value = rows
  formatIndex.value = 0
  const defaultIndex = formatOptions.value.findIndex(row => String(row.formatCode).toUpperCase() === 'ENTERTAINMENT')
  formatIndex.value = defaultIndex >= 0 ? defaultIndex : 0
}

function onFormatChange(event) {
  const index = Number(event && event.detail && event.detail.value)
  if (Number.isInteger(index) && index >= 0 && index < formatOptions.value.length) formatIndex.value = index
}

async function startRound() {
  if (busy.value || !duty.value) return
  busy.value = true
  const generation = ++reloadGeneration
  const onDuty = duty.value
  const token = currentToken()
  try {
    await startDealerRound({ tableId: onDuty.tableId, formatCode: currentFormat.value ? currentFormat.value.formatCode : '' })
    if (!roundContextCurrent(generation, onDuty, token)) return
    message.value = ''
    await reloadRound(generation)
  } catch (error) {
    if (!roundContextCurrent(generation, onDuty, token)) return
    message.value = (error && error.message) || '开局失败，请稍后重试'
  } finally {
    busy.value = false
  }
}

// ---------------- live：下位 + 结算 ----------------

function kick(player) {
  if (busy.value || !player) return
  const current = liveRound.value
  const onDuty = duty.value
  if (!current || !onDuty) return
  const generation = reloadGeneration
  const token = currentToken()
  uni.showModal({
    title: '确认下位',
    content: '下位后释放该座位；已消耗的入场券不退。',
    confirmText: '确认下位',
    success: response => {
      if (response.confirm && roundContextCurrent(generation, onDuty, token)
        && liveRound.value?.tournamentId === current.tournamentId) void doKick(player)
    },
  })
}

async function doKick(player) {
  const current = liveRound.value
  if (busy.value || !current || !duty.value) return
  busy.value = true
  const generation = ++reloadGeneration
  const onDuty = duty.value
  const token = currentToken()
  try {
    await kickDealerSeat({ tournamentId: current.tournamentId, userId: player.userId })
    if (!roundContextCurrent(generation, onDuty, token)) return
    message.value = `已将 ${player.nickname || '玩家'} 下位并释放座位`
    await reloadRound(generation)
  } catch (error) {
    if (!roundContextCurrent(generation, onDuty, token)) return
    message.value = (error && error.message) || '下位失败，请稍后重试'
  } finally {
    busy.value = false
  }
}

function onPickChange(index, event) {
  const position = Number(event && event.detail && event.detail.value)
  const player = roundPlayers.value[position]
  if (!player) return
  const next = [...pickedUserId.value]
  next[index] = player.userId
  pickedUserId.value = next
}

async function settle() {
  if (busy.value) return
  const current = liveRound.value
  if (!current || !duty.value) return
  const picks = [1, 2, 3].map((rank, index) => ({ userId: pickedUserId.value[index], rank }))
  try {
    validateRanks(roundPlayers.value, picks)
  } catch (error) {
    message.value = error.message
    return
  }
  busy.value = true
  const generation = ++reloadGeneration
  const onDuty = duty.value
  const token = currentToken()
  try {
    const result = await settleDealerRound({ tournamentId: current.tournamentId, ranks: picks })
    if (!roundContextCurrent(generation, onDuty, token)) return
    settleSummary.value = {
      playerCount: result && result.playerCount !== undefined ? result.playerCount : null,
      totalPoints: result && result.totalPoints !== undefined ? result.totalPoints : null,
    }
    pickedUserId.value = [null, null, null]
    approvalState.value = 'NONE'
    approvalRevision.value = null
    approvalRanks.value = []
    message.value = ''
    await reloadRound(generation)
  } catch (error) {
    if (!roundContextCurrent(generation, onDuty, token)) return
    const failure = settleFailure(error)
    if (failure.pending) {
      approvalState.value = 'PENDING'
      approvalRevision.value = null
      approvalRanks.value = []
      pickedUserId.value = [null, null, null]
    }
    message.value = failure.message
    if (failure.pending) await reloadRound(generation)
  } finally {
    busy.value = false
  }
}

// ---------------- 下岗 ----------------

function requestRelease() {
  if (busy.value || !duty.value) return
  const onDuty = duty.value
  const generation = reloadGeneration
  const token = currentToken()
  uni.showModal({
    title: '确认下岗',
    content: '确认后当前上岗状态结束，操作权限将立即失效。',
    success: response => {
      if (response.confirm && roundContextCurrent(generation, onDuty, token)) void doRelease()
    },
  })
}

async function doRelease() {
  if (busy.value || !duty.value) return
  busy.value = true
  const generation = ++reloadGeneration
  const onDuty = duty.value
  const token = currentToken()
  try {
    await releaseDealerDuty()
    if (!roundContextCurrent(generation, onDuty, token)) return
    duty.value = null
    round.value = null
    approvalState.value = 'NONE'
    approvalRevision.value = null
    approvalRanks.value = []
    settleSummary.value = null
    formats.value = []
    pickedUserId.value = [null, null, null]
    message.value = '已下岗'
  } catch (error) {
    if (!roundContextCurrent(generation, onDuty, token)) return
    if (error && Number(error.code) === 401) authLostFor.value = currentToken()
    else message.value = (error && error.message) || '下岗失败，请稍后重试'
  } finally {
    busy.value = false
  }
}

// ---------------- 页面流转 ----------------

function goBack() {
  if (typeof uni === 'undefined') return
  if (typeof uni.navigateBack === 'function') {
    uni.navigateBack({ delta: 1, fail: () => uni.reLaunch({ url: '/pages/shell/shell' }) })
    return
  }
  uni.reLaunch({ url: '/pages/shell/shell' })
}

function goLogin() {
  rememberLoginRedirect()
  uni.navigateTo({ url: '/pages-user/login/login' })
}

const POLL_INTERVAL_MS = 15000
let pollTimer = null
let roundPollInFlight = false
function stopRoundPolling() {
  if (pollTimer) {
    clearInterval(pollTimer)
    pollTimer = null
  }
}
async function pollRound() {
  if (!visible.value || busy.value || roundPollInFlight || !isDealerRoundPollable(view.value) || !duty.value) return
  const generation = reloadGeneration
  const onDuty = duty.value
  const token = currentToken()
  roundPollInFlight = true
  try {
    const current = await getDealerRoundCurrent(onDuty.tableId)
    if (!roundContextCurrent(generation, onDuty, token)) return
    applyRound(current)
  } catch (_error) {
    // 轮询失败静默不打扰；下一次轮询或手动刷新兜底。
  } finally {
    roundPollInFlight = false
  }
}

const DEALER_SCAN_KEY = `river_dealer_scan_v1:${encodeURIComponent(BAR_API_URL || '')}`
let pendingScanInFlight = ''

function removePendingScan(raw) {
  try {
    if (uni.getStorageSync(DEALER_SCAN_KEY) === raw) uni.removeStorageSync(DEALER_SCAN_KEY)
  } catch (_error) { /* keep the durable intent when storage cannot be confirmed */ }
}

/** 接收共享扫码页移交的 R2 码（登录前后都可存，登录恢复后 onShow 再消费）。 */
function consumePendingScan() {
  try {
    const raw = uni.getStorageSync(DEALER_SCAN_KEY)
    if (typeof raw === 'string' && raw && loggedIn.value && !busy.value && pendingScanInFlight !== raw) {
      pendingScanInFlight = raw
      readCode(raw, raw)
    }
  } catch (_error) { /* 存储异常按无码处理 */ }
}

onShow(() => {
  sessionToken.value = currentToken()
  if (authLostFor.value && authLostFor.value !== sessionToken.value) authLostFor.value = ''
  visible.value = true
  void reload()
  consumePendingScan()
  if (!pollTimer) pollTimer = setInterval(() => { void pollRound() }, POLL_INTERVAL_MS)
})

onHide(() => {
  reloadGeneration += 1
  visible.value = false
  stopRoundPolling()
})

onUnload(() => {
  reloadGeneration += 1
  visible.value = false
  stopRoundPolling()
})
</script>

<style scoped>
@import '../../components/bar/bar-shell.css';

.dealer-page {
  min-height: 100vh;
  padding-bottom: calc(28px + env(safe-area-inset-bottom));
  color: var(--gold, #f1d99a);
  background: var(--ink, #19090d);
}

.dealer-page .river-header {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 22px 16px;
  border-bottom: 1px solid var(--line, #69412f);
}

.dealer-page .river-header .icon-button {
  width: 38px;
  height: 44px;
  border: 1px solid var(--line, #69412f);
  border-radius: var(--brand-button-radius, 10px);
  font-size: 28px;
  text-align: center;
}

.dealer-page .river-logo {
  width: 144px;
  max-width: 100%;
  height: 40px;
  object-fit: contain;
  filter: var(--brand-logo-filter, invert(1) sepia(0.45));
  mix-blend-mode: var(--brand-logo-blend, screen);
}

.dealer-header-label {
  margin-left: auto;
  font-size: 11px;
  letter-spacing: 2px;
}

/* #ifdef MP-WEIXIN */
.dealer-page .river-header {
  justify-content: flex-start;
  padding-right: 118px;
}

.dealer-page .river-logo {
  min-width: 0;
  flex-shrink: 1;
}

.dealer-page .dealer-header-label {
  display: none;
}
/* #endif */

.dealer-panel {
  display: flex;
  flex-direction: column;
  gap: 12px;
  margin-top: 14px;
  padding: 18px 14px;
  border: 1px solid var(--line, #69412f);
  border-radius: var(--brand-card-radius, 12px);
  background: var(--panel, #291018);
}

.dealer-panel--ok {
  border-color: var(--selectedLine, #a67349);
}

.dealer-panel--pending {
  border-color: var(--highlight, #d8883e);
}

.dealer-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  min-height: 32px;
  color: var(--muted, #c3a794);
  font-size: 12px;
}

.dealer-meta__value {
  max-width: 70%;
  color: var(--gold, #f1d99a);
  text-align: right;
  overflow-wrap: anywhere;
}

.dealer-input {
  display: block;
  width: 100%;
  min-height: 46px;
  padding: 10px;
  border: 1px solid var(--line, #69412f);
  border-radius: 8px;
  background: var(--ink, #19090d);
  color: var(--gold, #f1d99a);
  font: inherit;
  font-size: 13px;
}

.dealer-field {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  min-height: 48px;
  padding: 8px 12px;
  border: 1px solid var(--line, #69412f);
  border-radius: var(--brand-button-radius, 10px);
  background: var(--ink, #19090d);
  color: var(--gold, #f1d99a);
  font-size: 13px;
}

.dealer-quiet {
  color: var(--muted, #c3a794);
  font-size: 12px;
}

.dealer-player {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  min-height: 56px;
  padding: 8px 0;
  border-bottom: 1px solid var(--line, #69412f);
}

.dealer-player:last-child {
  border-bottom: 0;
}

.dealer-player-main {
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
}

.dealer-player-name {
  overflow-wrap: anywhere;
  font-size: 13px;
}

.dealer-player-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.dealer-tag {
  padding: 2px 8px;
  border: 1px solid var(--line, #69412f);
  border-radius: 999px;
  color: var(--muted, #c3a794);
  font-size: 10px;
}

.dealer-tag--state {
  border-color: var(--highlight, #d8883e);
  color: var(--highlight, #d8883e);
}

.dealer-page .dealer-kick.river-button {
  flex: 0 0 auto;
  min-width: 64px;
  min-height: 44px;
  padding: 0 12px;
  border: 1px solid var(--line, #69412f);
  border-radius: var(--brand-button-radius, 10px);
  color: var(--gold, #f1d99a);
  font-size: 12px;
  text-align: center;
}

.dealer-live-tag {
  color: var(--highlight, #d8883e);
}

.dealer-page .dealer-release.river-button {
  margin-top: 20px;
  min-height: 44px;
  color: var(--muted, #c3a794);
  text-align: center;
}
</style>
