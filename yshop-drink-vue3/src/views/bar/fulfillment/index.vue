<template>
  <ContentWrap title="订单权益">
    <BarShopPanel />
    <el-alert title="自动发放只针对已配置的商品；修改开关不会重算已冻结订单。手动补发使用原冻结清单，可能执行原先因关闭自动发放而暂停的权益。" type="info" :closable="false" show-icon />
    <el-card shadow="never" class="mt-16px">
      <template #header>本店自动发放</template>
      <p v-if="settingsError" role="alert">读取设置失败，修改已禁用。<el-button @click="loadSettings">重试</el-button></p>
      <el-skeleton v-else-if="settingsLoading" :rows="1" animated />
      <template v-else-if="settingsReady">
        <el-switch v-model="autoEnabled" :disabled="busy || !hasPermission('bar:asset:write')" active-text="开启" inactive-text="关闭" />
        <el-button class="ml-16px" :loading="savingSettings" :disabled="busy || !hasPermission('bar:asset:write') || autoEnabled === savedEnabled" @click="saveSettings">确认修改</el-button>
      </template>
    </el-card>
    <el-card shadow="never" class="mt-16px">
      <template #header>查询发放结果</template>
      <el-form inline @submit.prevent="queryOrder()">
        <el-form-item label="商城订单号"><el-input v-model="orderInput" maxlength="32" placeholder="粘贴订单号，最长32位" :disabled="busy" /></el-form-item>
        <el-form-item><el-button type="primary" native-type="submit" :loading="querying" :disabled="busy || !shopId || !hasPermission('bar:asset:read')">查询</el-button></el-form-item>
      </el-form>
      <p v-if="queryError" role="alert">{{ queryError }}</p>
      <template v-if="queriedOrder">
        <el-descriptions :column="1" border>
          <el-descriptions-item label="已核对订单">{{ queriedOrder }}</el-descriptions-item>
          <el-descriptions-item label="发放状态">{{ row ? statusLabels[row.status] || row.status : '尚无发放记录（订单资格已由后端检查）' }}</el-descriptions-item>
          <el-descriptions-item v-if="row" label="会员ID">{{ row.userId }}</el-descriptions-item>
          <el-descriptions-item v-if="row" label="首次自动策略">{{ row.autoAllowed == null ? '未确认' : row.autoAllowed ? '允许' : '暂停' }}</el-descriptions-item>
          <el-descriptions-item v-if="row" label="更新时间">{{ formatBarDateTime(row.updateTime) }}</el-descriptions-item>
          <el-descriptions-item v-if="row?.lastError" label="结果说明">{{ row.lastError }}</el-descriptions-item>
        </el-descriptions>
        <h3>冻结权益清单</h3>
        <p v-if="!row">首次处理时由后端冻结配置；不是当前商品配置的预估。</p>
        <el-alert v-else-if="plan === null" title="没有可识别的冻结清单，请先核对订单与流水。" type="warning" :closable="false" />
        <el-table v-else :data="plan" empty-text="冻结清单为空，不代表应按今天的商品配置补发">
          <el-table-column prop="productId" label="商品ID" />
          <el-table-column label="资产"><template #default="{row: item}">{{ assetLabels[item.assetType] || item.assetType }}</template></el-table-column>
          <el-table-column prop="itemId" label="券种ID（0为通用）" />
          <el-table-column label="总数量"><template #default="{row: item}">{{ formatAssetQty(item.assetType, item.qty) }}</template></el-table-column>
        </el-table>
        <p v-if="row?.status === 'LEGACY_REVIEW'">此旧订单缺少原始快照，禁止自动按当前套餐补发，请人工核对历史流水。</p>
        <el-button type="primary" class="mt-16px" :loading="triggering" :disabled="busy || !canTrigger" @click="trigger">确认幂等补发</el-button>
        <p v-if="operationNotice" role="status">{{ operationNotice }}</p>
      </template>
    </el-card>
  </ContentWrap>
</template>
<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import BarShopPanel from '../BarShopPanel.vue'
import { useBarContext } from '../useBarContext'
import * as api from '@/api/bar/management'
import * as settingsApi from '@/api/bar/operations'
import { assetLabels, formatAssetQty, formatBarDateTime, parseFrozenPlan } from '../format'

const { shopId, hasPermission, loadContext } = useBarContext()
const settingsLoading = ref(false), settingsReady = ref(false), settingsError = ref(false)
const autoEnabled = ref(false), savedEnabled = ref(false), savingSettings = ref(false)
const orderInput = ref(''), queriedOrder = ref(''), row = ref<api.BarOrderGrant | null>(null)
const queryError = ref(''), querying = ref(false), triggering = ref(false), confirming = ref(false)
const operationNotice = ref('')
let generation = 0, queryGeneration = 0, settingsRequest = 0
const busy = computed(() => savingSettings.value || triggering.value || confirming.value)
const plan = computed(() => parseFrozenPlan(row.value?.planJson ?? null))
const canTrigger = computed(() => !!shopId.value && !!queriedOrder.value && !querying.value && !queryError.value && hasPermission('bar:asset:read') && hasPermission('bar:asset:write') && row.value?.status !== 'SUCCESS' && row.value?.status !== 'LEGACY_REVIEW')
const statusLabels: Record<string, string> = { PENDING: '待发放', SUCCESS: '已发放', FAILED: '发放失败', DISABLED: '首次自动发放已暂停', LEGACY_REVIEW: '旧订单需人工复核' }

async function loadSettings() {
  const shop = shopId.value, version = generation, request = ++settingsRequest
  settingsReady.value = false; settingsError.value = false
  if (!shop || !hasPermission('bar:asset:read')) return
  settingsLoading.value = true
  try {
    const data = await settingsApi.getOrderGrantSettings(shop)
    if (version !== generation || request !== settingsRequest) return
    if (data.shopId !== shop || typeof data.autoEnabled !== 'boolean') throw Error()
    autoEnabled.value = savedEnabled.value = data.autoEnabled
    settingsReady.value = true
  } catch { if (version === generation && request === settingsRequest) settingsError.value = true }
  finally { if (version === generation && request === settingsRequest) settingsLoading.value = false }
}
async function saveSettings() {
  if (busy.value || !settingsReady.value || !shopId.value || !hasPermission('bar:asset:write')) return
  const shop = shopId.value, enabled = autoEnabled.value, version = generation
  confirming.value = true
  try {
    await ElMessageBox.confirm(`确认${enabled ? '开启' : '关闭'}当前门店全部已配置商品的自动权益发放？已冻结订单不重算。`, '确认自动发放策略', { type: 'warning' })
    if (version !== generation || shopId.value !== shop || !hasPermission('bar:asset:write')) return
    savingSettings.value = true
    if (await settingsApi.setOrderGrantSettings({ shopId: shop, autoEnabled: enabled }) !== true) throw Error()
    if (version !== generation) {
      operationNotice.value = `门店${shop}的策略保存请求已返回，请切回原门店重新读取核对。`
      if (shop === shopId.value) await loadSettings()
      return
    }
    ElMessage.success('已保存，正在回读确认')
    await loadSettings()
  } catch (e) {
    if (version !== generation && e !== 'cancel' && e !== 'close') {
      operationNotice.value = `门店${shop}的策略保存结果未确认，请切回原门店读取核对。`
      if (shop === shopId.value) await loadSettings()
    }
    if (version === generation) {
      autoEnabled.value = savedEnabled.value
      if (e !== 'cancel' && e !== 'close') { ElMessage.error('保存结果未确认，请重新读取设置后核对'); settingsReady.value = false; settingsError.value = true }
    }
  } finally { savingSettings.value = false; confirming.value = false }
}
async function queryOrder(target = orderInput.value.trim()) {
  if (busy.value || querying.value || !shopId.value || !hasPermission('bar:asset:read')) return
  if (!/^[A-Za-z0-9_-]{1,32}$/.test(target)) { ElMessage.warning('请输入有效的商城订单号'); return }
  const shop = shopId.value, version = ++queryGeneration, context = generation
  queriedOrder.value = ''; row.value = null; queryError.value = ''; operationNotice.value = ''; querying.value = true
  try {
    const data = await api.getOrderGrant(target, shop)
    if (context !== generation || version !== queryGeneration) return
    if (data && (data.shopId !== shop || data.orderId !== target)) { queryError.value = '订单不属于当前管理门店，请切换门店后查询。'; return }
    row.value = data; queriedOrder.value = target
  } catch { if (context === generation && version === queryGeneration) queryError.value = '无法查询发放结果，请核对订单资格、门店权限后重试。' }
  finally { if (context === generation && version === queryGeneration) querying.value = false }
}
async function trigger() {
  if (!canTrigger.value || busy.value) return
  const shop = shopId.value, order = queriedOrder.value, version = generation
  confirming.value = true
  try {
    await ElMessageBox.confirm(`确认处理订单 ${order} 的权益？将按原冻结清单幂等执行；若首次未生成快照，将由后端冻结当前配置。自动开关关闭的权益也可能发放。`, '确认订单补发', { type: 'warning' })
    if (version !== generation || shop !== shopId.value || order !== queriedOrder.value || !hasPermission('bar:asset:write')) return
    triggering.value = true
    const count = await api.triggerOrderGrant(order, shop!)
    if (version !== generation) { operationNotice.value = `门店${shop}订单${order}的补发请求已返回，请切回原门店查询冻结清单和流水核对。`; return }
    triggering.value = false; confirming.value = false
    await queryOrder(order)
    if (version !== generation) operationNotice.value = `门店${shop}订单${order}的补发请求已返回，请切回原门店查询核对。`
    if (version === generation) operationNotice.value = `后端返回新发放项数：${count}。${queryError.value ? '结果回读失败，请重新查询，勿将本提示当成入账确认。' : '请结合上方状态和冻结清单核对。'}`
  } catch (e) {
    if (version !== generation && e !== 'cancel' && e !== 'close') operationNotice.value = `门店${shop}订单${order}的补发结果未确认，请切回原门店查询后再决定；保持原订单幂等处理。`
    if (version === generation && e !== 'cancel' && e !== 'close') { queryError.value = '补发结果未确认，请先重新查询；相同订单重试保持后端幂等。'; queriedOrder.value = ''; ElMessage.error('补发结果未确认') }
  } finally { triggering.value = false; confirming.value = false }
}
watch(shopId, () => {
  generation++; queryGeneration++; settingsRequest++; settingsReady.value = false; settingsError.value = false; settingsLoading.value = false
  orderInput.value = ''; queriedOrder.value = ''; row.value = null; queryError.value = ''; querying.value = false
  loadSettings()
})
onMounted(async () => { await loadContext(); if (!settingsReady.value && !settingsLoading.value) await loadSettings() })
</script>
