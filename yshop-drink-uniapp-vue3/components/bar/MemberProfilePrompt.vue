<template>
  <view v-if="visible" class="mpp-mask" @click="stay">
    <view class="mpp-card" :class="{ 'mpp-card--lift': keyboardLift }" role="dialog" aria-modal="true" aria-label="完善资料" @click.stop>
      <view class="mpp-head">
        <text class="mpp-title">{{ fromPrompt ? '欢迎加入上水' : '完善资料' }}</text>
        <button class="mpp-close" aria-label="关闭" @click="skip">×</button>
      </view>
      <view class="mpp-body">
        <text class="mpp-lead">{{ fromPrompt ? '一次确认，头像昵称都帮你填好' : '设置头像与昵称，让每次相聚都有名字' }}</text>

        <view class="mpp-avatar-row">
          <view class="mpp-avatar-wrap">
            <image class="mpp-avatar" :src="displayAvatar(avatarDraft || memberProfile.avatar)" mode="aspectFill" alt="" />
            <view class="mpp-avatar-badge" :class="{ 'mpp-avatar-badge--done': avatarState === 'done' }">
              {{ avatarState === 'uploading' ? '…' : avatarState === 'done' ? '✓' : '＋' }}
            </view>
          </view>
          <view class="mpp-avatar-copy">
            <text class="mpp-avatar-title">{{ avatarState === 'failed' ? '头像上传失败' : '微信头像' }}</text>
            <text class="mpp-avatar-note">{{ avatarNoteText }}</text>
          </view>
        </view>

        <view class="mpp-field">
          <view class="mpp-field-head">
            <text class="mpp-field-label">微信昵称</text>
            <text class="mpp-field-state">{{ nicknameStateText }}</text>
          </view>
          <input
            ref="nicknameInputRef"
            class="mpp-input"
            type="nickname"
            v-model="nicknameDraft"
            maxlength="20"
            :focus="nicknameFocus"
            :adjust-position="false"
            placeholder="选完头像会自动带入"
            placeholder-class="mpp-placeholder"
            @focus="onNicknameFocus"
            @blur="onNicknameBlur"
            @nicknamereview="onNicknameReview"
          />
          <text class="mpp-field-hint">在键盘上方点「用微信昵称」即可带入，无需手输</text>
        </view>
      </view>
      <view class="mpp-foot">
        <button
          class="mpp-main"
          :class="{ 'mpp-main--retry': avatarState === 'failed', 'mpp-main--busy': avatarState === 'uploading' }"
          :disabled="busy"
          open-type="chooseAvatar"
          @chooseavatar="onChooseAvatar"
          @click="onMainTap"
        >{{ mainButtonText }}</button>
        <button class="mpp-skip" :disabled="busy" @click="skip">以后再说</button>
      </view>
    </view>
  </view>
</template>
<script setup>
import { computed, onUnmounted, ref, watch } from 'vue'
import { useMainStore } from '../../store/store'
import { updateMemberProfile } from '../../api/member.js'
import { displayAvatar, isPhoneLike } from '../../utils/identity.js'
import { VUE_APP_UPLOAD_URL } from '../../config/index.js'

/**
 * #030 新客一键建资料（升 GOAL）：
 * 主按钮本身 open-type=chooseAvatar（第 1 次点击直接唤微信头像面板）→ 选完自动上传 →
 * 自动聚焦昵称（第 2 次点击「用微信昵称」）→ 400ms 防抖自动提交，无保存按钮。
 * 3 秒未填昵称 → 自动补「会员+手机尾号4位」提交。首屏不弹键盘。
 * 双实例（shell 自动 / 我的页手动）经模块级 owner 与 river_profile_prompted:{uid} 去重。
 */
const props = defineProps({
  /** auto=shell 自动弹出（含 3s 兜底补昵称）；manual=我的页手动完善 */
  mode: { type: String, default: 'manual' },
})
const fromPrompt = computed(() => props.mode === 'auto')

const main = useMainStore()
const visible = ref(false)
const avatarDraft = ref('')
const avatarState = ref('none') // none | uploading | done | failed
const nicknameDraft = ref('')
const nicknameFocus = ref(false)
const keyboardLift = ref(false)
const submitting = ref(false)
const submitted = ref(false)
const memberProfile = computed(() => {
  const live = main.member
  if (live && typeof live === 'object' && Object.keys(live).length) return live
  try { const stored = uni.getStorageSync('userinfo'); return stored && typeof stored === 'object' ? stored : {} } catch (_e) { return {} }
})
const busy = computed(() => avatarState.value === 'uploading' || submitting.value)
const mainButtonText = computed(() => {
  if (avatarState.value === 'uploading') return '上传中…'
  if (avatarState.value === 'failed') return '重试上传头像'
  if (avatarState.value === 'done') return '已选好头像 · 点下方填昵称'
  return '用微信头像和昵称'
})
const avatarNoteText = computed(() => {
  if (avatarState.value === 'uploading') return '正在上传头像…'
  if (avatarState.value === 'failed') return '点上方按钮重试，已选内容不丢失'
  if (avatarState.value === 'done') return '头像已就绪 · 等你点「用微信昵称」'
  return '点头像可换微信头像'
})
const nicknameStateText = computed(() => {
  if (submitting.value) return '提交中…'
  if (nicknameDraft.value.trim()) return '已带入'
  if (avatarState.value === 'done') return '待带入'
  return '待带入'
})

// ---- 双实例去重：同一时刻全局只允许一个卡片打开（模块级，双实例共享） ----
let ownerToken = null
const instanceId = Math.random().toString(36).slice(2)

function profileCompleteNow() {
  const p = memberProfile.value || {}
  const avatar = typeof p.avatar === 'string' ? p.avatar.trim() : ''
  const nick = typeof p.nickname === 'string' ? p.nickname.trim() : ''
  return Boolean(avatar) && Boolean(nick) && !isPhoneLike(nick)
}
function markPrompted() {
  const uid = memberProfile.value && memberProfile.value.id
  if (!uid) return
  try { uni.setStorageSync(`river_profile_prompted:${uid}`, '1') } catch (_e) { /* 记账失败不阻断 */ }
  main.SET_PROFILE_PROMPT_AT(0)
}

/** 自动弹出（shell 触发）：newMember 记账 120s 内 + 资料未完善 + 未记账才弹。 */
function tryAutoOpen() {
  if (props.mode !== 'auto' || visible.value) return
  const ts = Number(main.profilePromptAt) || 0
  if (!ts || Date.now() - ts > 120000) return
  if (profileCompleteNow()) { markPrompted(); return }
  const uid = memberProfile.value && memberProfile.value.id
  if (uid) {
    try { if (uni.getStorageSync(`river_profile_prompted:${uid}`)) return } catch (_e) { /* 视为未记账 */ }
  }
  open()
}

/** 手动打开（我的页入口）。 */
function open() {
  if (visible.value) return
  if (ownerToken && ownerToken !== instanceId) return // 另一实例已打开
  ownerToken = instanceId
  nicknameDraft.value = ''
  avatarDraft.value = ''
  avatarState.value = 'none'
  submitted.value = false
  nicknameFocus.value = false
  keyboardLift.value = false
  visible.value = true
  markPrompted() // 打开即记账：本次会话不重复弹
  uni.reportAnalytics && uni.reportAnalytics('profile_prompt_show', { mode: props.mode })
  scheduleFallbackGuard()
}

function stay() { /* 遮罩点击不关闭：防误触丢资料 */ }

function skip() {
  if (submitting.value) return
  close()
}

function close() {
  visible.value = false
  if (ownerToken === instanceId) ownerToken = null
  clearTimers()
  try { uni.offKeyboardHeightChange(onKeyboard) } catch (_e) { /* 忽略 */ }
  keyboardLift.value = false
  nicknameFocus.value = false
}

function onMainTap() {
  // chooseAvatar 由 open-type 触发；这里只处理「重试」语义（上次失败）
  if (avatarState.value === 'failed' && !avatarDraft.value) {
    uni.showToast({ title: '请在微信头像面板重新选择', icon: 'none' })
  }
}

// ---- 第 3 步：选完头像 → 上传 → 聚焦昵称 ----
function onChooseAvatar(event) {
  const filePath = event && event.detail ? event.detail.avatarUrl : ''
  if (!filePath || avatarState.value === 'uploading' || submitting.value) return
  let token = ''
  try { token = uni.getStorageSync('accessToken') || '' } catch (_error) { token = '' }
  if (!token) { uni.showToast({ title: '登录状态已失效，请重新登录', icon: 'none' }); return }
  if (!VUE_APP_UPLOAD_URL) { uni.showToast({ title: '头像上传服务未配置', icon: 'none' }); return }
  avatarState.value = 'uploading'
  uni.uploadFile({
    url: VUE_APP_UPLOAD_URL,
    filePath,
    name: 'file',
    header: { Authorization: 'Bearer ' + token },
    success(res) {
      let body = null
      try { body = typeof res.data === 'string' ? JSON.parse(res.data) : res.data } catch (_error) { body = null }
      const code = body && Number(body.code)
      if (!body || code !== 0 || typeof body.data !== 'string' || !body.data) {
        avatarState.value = 'failed'
        uni.showToast({ title: (body && body.msg) || '头像上传失败，可重试', icon: 'none' })
        return
      }
      avatarDraft.value = body.data
      avatarState.value = 'done'
      uni.reportAnalytics && uni.reportAnalytics('profile_avatar_done', {})
      focusNickname()
      scheduleNicknameFallback()
    },
    fail(err) {
      avatarState.value = 'failed'
      uni.showToast({ title: (err && err.errMsg) || '头像上传失败，请重试', icon: 'none' })
    },
  })
}

function focusNickname() {
  // 双保险：focus 属性 + 下一拍仍 true（部分机型需要二次置位）
  setTimeout(() => { nicknameFocus.value = true }, 120)
  setTimeout(() => { nicknameFocus.value = true }, 360)
}

// ---- 第 4 步：昵称带入 → 400ms 防抖自动提交 ----
let debounceTimer = null
watch(() => nicknameDraft.value, (value) => {
  if (debounceTimer) clearTimeout(debounceTimer)
  const nick = String(value || '').trim()
  if (!nick || submitted.value || submitting.value) return
  if (avatarState.value !== 'done') return // 头像未就绪不自动提交
  debounceTimer = setTimeout(() => { autoSubmit(nick) }, 400)
})

function onNicknameFocus() {
  keyboardLift.value = true
  try { uni.onKeyboardHeightChange(onKeyboard) } catch (_e) { /* 低版本无此 API */ }
}
function onNicknameBlur() {
  keyboardLift.value = false
}
function onKeyboard(res) {
  keyboardLift.value = Number(res && res.height) > 0
}
function onNicknameReview(event) {
  const detail = event && event.detail
  if (detail && detail.pass === false) {
    uni.showToast({ title: '昵称未通过审核，请换一个', icon: 'none' })
    nicknameDraft.value = ''
  }
}

// ---- 3 秒兜底：头像好了但用户没点昵称 → 自动补「会员+尾号4位」 ----
let fallbackTimer = null
function scheduleFallbackGuard() {
  clearTimers()
  if (props.mode !== 'auto') return
  // 卡片弹出 15s 内什么都不做也留在原处（不强制关闭）
}
function scheduleNicknameFallback() {
  if (fallbackTimer) clearTimeout(fallbackTimer)
  if (props.mode !== 'auto') return
  fallbackTimer = setTimeout(() => {
    if (!visible.value || submitted.value || submitting.value) return
    if (!nicknameDraft.value.trim()) autoSubmit('')
  }, 3000)
}
function clearTimers() {
  if (debounceTimer) { clearTimeout(debounceTimer); debounceTimer = null }
  if (fallbackTimer) { clearTimeout(fallbackTimer); fallbackTimer = null }
}

async function autoSubmit(nick) {
  if (submitting.value || submitted.value) return
  const avatar = avatarDraft.value
  let nickname = String(nick || '').trim()
  if (!avatar && !nickname) return
  if (nickname && isPhoneLike(nickname)) {
    uni.showToast({ title: '昵称不能是手机号，请换一个', icon: 'none' })
    return
  }
  if (!nickname) {
    const mobile = String(memberProfile.value.mobile || '')
    const tail = mobile.length >= 4 ? mobile.slice(-4) : String(memberProfile.value.id || '').slice(-4)
    nickname = tail ? `会员${tail}` : '上水会员'
  }
  submitting.value = true
  const patch = { nickname }
  if (avatar) patch.avatar = avatar
  let ok = false
  try {
    const saved = await updateMemberProfile(patch)
    ok = Boolean(saved)
  } catch (_error) { ok = false }
  submitting.value = false
  if (!ok) {
    // 保留卡片与内容可重试；同值重复提交幂等（服务端按 patch 更新）
    uni.showToast({ title: '提交失败，请重试', icon: 'none' })
    return
  }
  submitted.value = true
  main.SET_MEMBER(Object.assign({}, memberProfile.value, patch))
  markPrompted()
  uni.reportAnalytics && uni.reportAnalytics('profile_prompt_done', { autoNickname: !nick })
  const wasPrompt = fromPrompt.value
  close()
  uni.showToast({ title: wasPrompt ? '欢迎加入上水' : '资料已更新', icon: 'none' })
}

onUnmounted(() => {
  clearTimers()
  try { uni.offKeyboardHeightChange(onKeyboard) } catch (_e) { /* 忽略 */ }
})

defineExpose({ open, tryAutoOpen })
</script>
<style>
.mpp-mask{position:fixed;inset:0;z-index:1200;display:flex;align-items:center;justify-content:center;padding:24px;background:rgba(10,4,7,.66)}
.mpp-card{width:100%;max-width:340px;max-height:80vh;display:flex;flex-direction:column;overflow:hidden;background:radial-gradient(120% 100% at 12% 0%,rgba(216,136,62,.18) 0%,rgba(216,136,62,0) 56%),linear-gradient(165deg,#3a222c 0%,#2b1821 58%,#251318 100%);border:1px solid rgba(185,133,80,.5);border-radius:18px;box-shadow:0 24px 60px rgba(0,0,0,.62),inset 0 1px 0 rgba(241,217,154,.1);transition:transform .22s ease-out}
.mpp-card--lift{transform:translateY(-96px)}
.mpp-head{display:flex;align-items:center;justify-content:space-between;padding:16px 16px 6px;flex-shrink:0}
.mpp-title{font-size:18px;line-height:1.3;letter-spacing:1px;color:#f1d99a}
.mpp-close{min-width:32px;min-height:32px;line-height:32px;padding:0;text-align:center;color:rgba(241,217,154,.7);font-size:18px;background:transparent}
.mpp-body{flex:1;min-height:0;overflow-y:auto;padding:0 16px 8px}
.mpp-lead{display:block;margin:2px 2px 14px;font-size:13px;line-height:1.5;color:rgba(241,217,154,.87)}
.mpp-avatar-row{display:flex;align-items:center;gap:16px;margin:0 0 16px}
.mpp-avatar-wrap{position:relative;flex:0 0 88px;width:88px;height:88px}
.mpp-avatar{width:88px;height:88px;border-radius:50%;display:block;object-fit:cover;border:2px solid rgba(216,136,62,.55);background:rgba(216,136,62,.1)}
.mpp-avatar-badge{position:absolute;right:-2px;bottom:-2px;width:24px;height:24px;border-radius:50%;display:flex;align-items:center;justify-content:center;background:#d8883e;color:#2a1019;font-size:13px;line-height:1;font-weight:700;border:2px solid #2b1821}
.mpp-avatar-badge--done{background:#58c48c}
.mpp-avatar-copy{display:flex;flex-direction:column;gap:6px;min-width:0}
.mpp-avatar-title{font-size:15px;line-height:1.3;color:#f1d99a}
.mpp-avatar-note{font-size:11.5px;line-height:1.45;color:#a58168}
.mpp-field{margin:0 0 12px;padding:10px 16px 10px;background:rgba(25,9,13,.5);border:1px solid rgba(185,133,80,.42);border-radius:14px}
.mpp-field-head{display:flex;align-items:center;justify-content:space-between;gap:8px}
.mpp-field-label{font-size:11.5px;line-height:1.45;letter-spacing:1px;color:#b98550}
.mpp-field-state{font-size:11.5px;line-height:1.45;color:rgba(241,217,154,.87)}
.mpp-input{height:40px;font-size:16px;line-height:1.5;color:#f1d99a}
.mpp-placeholder{color:#b89f91}
.mpp-field-hint{display:block;margin-top:4px;font-size:11.5px;line-height:1.45;color:#a58168}
.mpp-foot{display:flex;flex-direction:column;gap:10px;padding:14px 16px calc(16px + env(safe-area-inset-bottom));border-top:1px solid rgba(185,133,80,.25);background:rgba(25,9,13,.35);flex-shrink:0}
.mpp-main{min-height:44px;display:flex;align-items:center;justify-content:center;border-radius:12px;background:linear-gradient(180deg,#e0b070,#c08a45);color:#2a1019;font-size:15px;font-weight:600}
.mpp-main--busy{opacity:.75}
.mpp-main--retry{background:linear-gradient(180deg,#d8883e,#b96a2e)}
.mpp-main::after{border:none}
.mpp-skip{min-height:36px;display:flex;align-items:center;justify-content:center;color:#a58168;font-size:13px;line-height:1.45;background:transparent}
.mpp-skip::after{border:none}
</style>
