<template>
  <view v-if="visible" class="staff-entry-wrap river-box">
    <button class="staff-entry river-box river-button" @click="openWorkbench">
      <view class="staff-entry__copy river-box">
        <text class="staff-entry__eyebrow river-box">STAFF ACCESS</text>
        <text class="staff-entry__title river-box">店员工作台</text>
        <text class="staff-entry__note river-box">{{ permissionText }} · 只读</text>
      </view>
      <text class="staff-entry__arrow river-box">↗</text>
    </button>
    <text v-if="nativeUnavailable" class="staff-entry__notice river-box">请在微信小程序中打开员工工作台</text>
  </view>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { BAR_API_URL } from '../../config/index.js'
import { getStaffContext } from '../../api/bar-staff.js'
import { hasStaffWorkbenchAccess, parseStaffContext, STAFF_CAPABILITIES, staffSessionKey } from '../../utils/staff-context.js'

const props = defineProps({
  loggedIn: { type: Boolean, default: false },
  loading: { type: Boolean, default: false },
})

const context = ref(null)
const nativeUnavailable = ref(false)
let owner = ''
let version = 0

const visible = computed(() => props.loggedIn && hasStaffWorkbenchAccess(context.value))
const permissionText = computed(() => {
  const labels = []
  if (context.value?.capabilities?.includes(STAFF_CAPABILITIES.orders)) labels.push('订单查询')
  if (context.value?.capabilities?.includes(STAFF_CAPABILITIES.inventory)) labels.push('SKU库存')
  return labels.join(' · ')
})

function currentOwner() {
  return props.loggedIn ? staffSessionKey({ apiScope: BAR_API_URL || '' }) : ''
}

async function refreshContext(force = false) {
  const key = currentOwner()
  if (!key) {
    nativeUnavailable.value = false
    if (owner || context.value) {
      owner = ''
      version += 1
      context.value = null
    }
    return
  }
  if (!force && key === owner) return
  owner = key
  const requestVersion = ++version
  context.value = null
  nativeUnavailable.value = false
  if (!key) return

  try {
    const next = parseStaffContext(await getStaffContext())
    if (requestVersion !== version || owner !== key || currentOwner() !== key) return
    context.value = next
  } catch (_error) {
    // An unavailable or unauthorized staff service keeps the entry hidden.
    if (requestVersion === version && owner === key && currentOwner() === key) context.value = null
  }
}

function openWorkbench() {
  const api = typeof uni !== 'undefined' ? uni : null
  if (api && typeof api.navigateTo === 'function') {
    api.navigateTo({ url: '/pages-bar/staff/index' })
    return
  }
  nativeUnavailable.value = true
}

watch(() => [props.loggedIn, props.loading], ([loggedIn, loading]) => {
  if (!loggedIn) {
    void refreshContext()
    return
  }
  void refreshContext(loading)
}, { immediate: true })
</script>

<style scoped>
.staff-entry {
  display: flex;
  align-items: center;
  justify-content: space-between;
  width: 100%;
  min-height: 88px;
  margin-top: 24px;
  padding: 14px 0;
  border-top: 1px solid var(--line,#69412f);
  border-bottom: 1px solid var(--line,#69412f);
  text-align: left;
}

.staff-entry__copy {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.staff-entry__eyebrow {
  color: var(--price,#d2a572);
  font-size: 9px;
  letter-spacing: 2px;
}

.staff-entry__title {
  color: var(--gold,#f1d99a);
  font-size: 16px;
}

.staff-entry__note {
  color: var(--muted,#c3a794);
  font-size: 11px;
}

.staff-entry__arrow {
  color: var(--highlight,#d8883e);
  font-size: 22px;
}
</style>
