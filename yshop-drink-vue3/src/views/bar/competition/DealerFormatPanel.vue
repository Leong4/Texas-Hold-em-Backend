<template>
  <section aria-label="赛制与奖励管理">
    <el-alert v-if="!hasPermission('bar:format:write')" title="赛制、名次积分与奖励规则的读取和写入需要店主授予「赛制与奖励」权限，请配置后再操作。" type="info" :closable="false" show-icon />
    <template v-else>
      <el-alert title="赛制维护名次积分，奖励按「赛制×名次×资产类型」配置。保存会启用规则并覆盖同范围已有记录；已创建赛事继续使用原冻结快照，不重算。" type="info" :closable="false" show-icon />
      <el-button class="mt-12px" :loading="loading" :disabled="busy || !shopId" @click="loadAll">刷新赛制与奖励</el-button>
      <p v-if="loadError" role="alert">{{ loadError }}</p>

      <el-table v-if="ready" class="mt-12px" :data="formats" empty-text="暂无赛制">
        <el-table-column type="expand">
          <template #default="{ row }">
            <div class="reward-block">
              <el-table :data="row.rewards" size="small" empty-text="该赛制暂无奖励规则（结算时只记积分不发奖）">
                <el-table-column label="名次"><template #default="{ row: reward }">第{{ reward.rank }}名</template></el-table-column>
                <el-table-column label="资产类型"><template #default="{ row: reward }">{{ assetLabels[reward.assetType] || reward.assetType }}</template></el-table-column>
                <el-table-column label="券种ID"><template #default="{ row: reward }">{{ reward.assetType === 'TICKET' ? reward.assetItemId : '—' }}</template></el-table-column>
                <el-table-column label="数量"><template #default="{ row: reward }">{{ reward.assetAmount }}</template></el-table-column>
                <el-table-column label="状态"><template #default="{ row: reward }">{{ reward.status === 0 ? '启用' : '停用' }}</template></el-table-column>
                <el-table-column label="操作">
                  <template #default="{ row: reward }">
                    <el-button link :disabled="busy || !hasPermission('bar:format:write')" @click="editReward(row, reward)">编辑</el-button>
                    <el-button type="warning" link :disabled="busy || !hasPermission('bar:format:write')" @click="removeReward(row, reward)">删除</el-button>
                  </template>
                </el-table-column>
              </el-table>
              <h4 class="reward-form-title">新增/修改奖励（{{ row.rule.formatName }}）</h4>
              <p>同一赛制、名次、资产类型已有规则会覆盖并启用。数量按账本单位：余额为分、存酒卡为 0.1 张、其余为个。</p>
              <el-form label-width="90px" class="reward-form" @submit.prevent="saveReward(row)">
                <el-form-item label="名次">
                  <el-select v-model="rewardFormOf(row).rank" :disabled="busy">
                    <el-option v-for="rank in [1, 2, 3]" :key="rank" :label="`第${rank}名`" :value="rank" />
                  </el-select>
                </el-form-item>
                <el-form-item label="资产类型">
                  <el-select v-model="rewardFormOf(row).assetType" :disabled="busy" @change="onRewardAssetTypeChange(row)">
                    <el-option v-for="item in assetOptions" :key="item.value" :label="item.label" :value="item.value" />
                  </el-select>
                </el-form-item>
                <el-form-item label="券种ID">
                  <el-input-number v-model="rewardFormOf(row).itemId" :min="0" :max="999999999" :precision="0" :disabled="busy || rewardFormOf(row).assetType !== 'TICKET'" />
                  <small>{{ rewardFormOf(row).assetType === 'TICKET' ? '入场券必填，须为本店有效券种编号' : '仅入场券需要券种编号，其余资产固定为 0' }}</small>
                </el-form-item>
                <el-form-item label="数量">
                  <el-input-number v-model="rewardFormOf(row).amount" :min="1" :max="999999999" :precision="0" :disabled="busy" />
                </el-form-item>
                <el-form-item>
                  <el-button type="primary" native-type="submit" :disabled="busy || !shopId || !hasPermission('bar:format:write')">确认保存奖励</el-button>
                </el-form-item>
              </el-form>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="赛制名"><template #default="{ row }">{{ row.rule.formatName }}</template></el-table-column>
        <el-table-column label="赛制代码"><template #default="{ row }">{{ row.rule.formatCode }}</template></el-table-column>
        <el-table-column label="范围">
          <template #default="{ row }">{{ row.rule.seasonId === 0 ? '本店默认' : seasons.find(s => s.id === row.rule.seasonId)?.name || `赛季${row.rule.seasonId}` }}</template>
        </el-table-column>
        <el-table-column label="参赛分"><template #default="{ row }">{{ row.rule.seatPoint }}</template></el-table-column>
        
        <el-table-column label="第一名"><template #default="{ row }">{{ row.rule.firstPoint }}</template></el-table-column>
        <el-table-column label="第二名"><template #default="{ row }">{{ row.rule.secondPoint }}</template></el-table-column>
        <el-table-column label="第三名"><template #default="{ row }">{{ row.rule.thirdPoint }}</template></el-table-column>
        <el-table-column label="首胜分"><template #default="{ row }">{{ row.rule.firstWinPoint }}</template></el-table-column>
        <el-table-column label="状态"><template #default="{ row }">{{ row.rule.status === 0 ? '启用' : '停用' }}</template></el-table-column>
        <el-table-column label="操作">
          <template #default="{ row }">
            <el-button link :disabled="busy || !hasPermission('bar:format:write')" @click="editFormat(row)">编辑</el-button>
          </template>
        </el-table-column>
      </el-table>

      <h3>新增/覆盖赛制</h3>
      <p>同门店、同范围、同赛制代码会覆盖已有规则并重新启用；已创建赛事继续使用原冻结快照。</p>
      <el-alert v-if="!canReadSeasons" title="读取赛季列表需要酒馆赛季查询权限，当前只能配置本店默认范围。" type="warning" :closable="false" show-icon />
      <el-form label-width="110px" class="format-form" @submit.prevent="saveFormat">
        <el-form-item label="生效范围">
          <el-select v-model="formatForm.seasonId" :disabled="busy">
            <el-option label="本店默认" :value="0" />
            <el-option v-for="season in seasons" :key="season.id" :label="season.name" :value="season.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="赛制代码"><el-input v-model="formatForm.formatCode" maxlength="50" :disabled="busy" /></el-form-item>
        <el-form-item label="赛制名称"><el-input v-model="formatForm.formatName" maxlength="50" :disabled="busy" /></el-form-item>
        <el-form-item v-for="field in pointFields" :key="field.key" :label="field.label">
          <el-input-number v-model="formatForm[field.key]" :min="0" :max="10000" :precision="0" :disabled="busy" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" native-type="submit" :disabled="busy || !shopId || !hasPermission('bar:format:write')">确认保存赛制</el-button>
        </el-form-item>
      </el-form>
    </template>
  </section>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useBarContext } from '../useBarContext'
import { listSeasons, type Season } from '@/api/bar/competition'
import * as api from '@/api/bar/dealer'

const { shopId, hasPermission, loadContext } = useBarContext()

// 本页资产类型中文口径独立维护，不复用全局映射：平台审核对 UI 文案有红线要求，按安全口径命名。
const assetOptions = [
  { value: 'BALANCE', label: '余额' },
  { value: 'DRINK_CARD', label: '存酒卡' },
  { value: 'TICKET', label: '入场券' },
  { value: 'CHIP', label: '游戏币' },
  { value: 'FRAGMENT', label: '碎片' }
] as const
const assetLabels: Record<string, string> = Object.fromEntries(assetOptions.map(item => [item.value, item.label]))
type DealerAssetType = (typeof assetOptions)[number]['value']

const pointFields = [{ key: 'seatPoint', label: '参赛分' }, { key: 'rebuyPoint', label: '再入场分' }, { key: 'firstPoint', label: '第一名' }, { key: 'secondPoint', label: '第二名' }, { key: 'thirdPoint', label: '第三名' }, { key: 'firstWinPoint', label: '首胜分' }] as const
const defaultPoints = { seatPoint: 0, rebuyPoint: 0, firstPoint: 0, secondPoint: 0, thirdPoint: 0, firstWinPoint: 0 }

const loading = ref(false), busy = ref(false), ready = ref(false), loadError = ref('')
const formats = ref<api.DealerFormatVO[]>([])
const seasons = ref<Season[]>([])
const canReadSeasons = ref(false)
const formatForm = reactive({ seasonId: 0, formatCode: '', formatName: '', ...defaultPoints })

interface RewardFormState { rank: number; assetType: DealerAssetType; itemId: number; amount: number }
const rewardForms = reactive<Record<string, RewardFormState>>({})
const rewardKey = (seasonId: number, formatCode: string) => `${seasonId}:${formatCode}`
// 展开行渲染前已按列表预置默认表单，此处直接取用
function rewardFormOf(row: api.DealerFormatVO): RewardFormState {
  return rewardForms[rewardKey(row.rule.seasonId, row.rule.formatCode)]
}
function onRewardAssetTypeChange(row: api.DealerFormatVO) {
  const form = rewardFormOf(row)
  // 非入场券固定券种为 0，避免误带旧值提交
  if (form.assetType !== 'TICKET') form.itemId = 0
}

function resetForms() {
  Object.assign(formatForm, { seasonId: 0, formatCode: '', formatName: '', ...defaultPoints })
  for (const key of Object.keys(rewardForms)) delete rewardForms[key]
}

function seedRewardForms(rows: api.DealerFormatVO[]) {
  const validKeys = new Set<string>()
  for (const row of rows) {
    const key = rewardKey(row.rule.seasonId, row.rule.formatCode)
    validKeys.add(key)
    if (!rewardForms[key]) rewardForms[key] = { rank: 1, assetType: 'BALANCE', itemId: 0, amount: 1 }
  }
  for (const key of Object.keys(rewardForms)) if (!validKeys.has(key)) delete rewardForms[key]
}

let loadVersion = 0
async function loadAll() {
  const shop = shopId.value, version = ++loadVersion
  ready.value = false
  formats.value = []
  loadError.value = ''
  if (!shop) return
  loading.value = true
  const results = await Promise.allSettled([
    api.listDealerFormats(shop),
    hasPermission('bar:season:read') ? listSeasons(shop) : Promise.reject(Error('no-permission'))
  ])
  if (version !== loadVersion || shop !== shopId.value) return
  const [f, s] = results
  if (f.status === 'fulfilled' && Array.isArray(f.value) && f.value.every(x => x.rule?.shopId === shop)) {
    formats.value = f.value
    seedRewardForms(f.value)
    ready.value = true
  } else {
    loadError.value = '赛制读取失败或无权限，请核对后重试。'
  }
  if (s.status === 'fulfilled' && Array.isArray(s.value) && s.value.every(x => x.shopId === shop)) {
    seasons.value = s.value
    canReadSeasons.value = true
  } else {
    seasons.value = []
    canReadSeasons.value = false
  }
  loading.value = false
}

/** 确认框与请求同置于 try 内：取消不打扰，接口失败统一提示 */
async function performWrite(confirmText: string, action: () => Promise<unknown>, successText: string) {
  const shop = shopId.value
  if (busy.value || !shop) return
  busy.value = true
  try {
    await ElMessageBox.confirm(confirmText, '请核对后确认', { type: 'warning' })
    if (shop !== shopId.value) return
    await action()
    ElMessage.success(successText)
    await loadAll()
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') ElMessage.error('写入失败或无权限，请核对后重试。')
  } finally {
    busy.value = false
  }
}

function editFormat(row: api.DealerFormatVO) {
  if (busy.value || !hasPermission('bar:format:write') || row.rule.shopId !== shopId.value) return
  Object.assign(formatForm, {
    seasonId: row.rule.seasonId,
    formatCode: row.rule.formatCode,
    formatName: row.rule.formatName,
    seatPoint: row.rule.seatPoint,
    rebuyPoint: row.rule.rebuyPoint,
    firstPoint: row.rule.firstPoint,
    secondPoint: row.rule.secondPoint,
    thirdPoint: row.rule.thirdPoint,
    firstWinPoint: row.rule.firstWinPoint
  })
}

async function saveFormat() {
  const shop = shopId.value
  const code = formatForm.formatCode.trim(), name = formatForm.formatName.trim()
  if (!shop || !code || code.length > 50 || !name || name.length > 50 ||
      pointFields.some(f => !Number.isInteger(formatForm[f.key]) || formatForm[f.key] < 0 || formatForm[f.key] > 10000) ||
      (formatForm.seasonId !== 0 && !seasons.value.some(s => s.id === formatForm.seasonId))) {
    ElMessage.warning('请完整填写赛制代码、名称、有效范围及 0–10000 的整数积分'); return
  }
  const scopeText = formatForm.seasonId === 0 ? '本店默认' : seasons.value.find(s => s.id === formatForm.seasonId)?.name || `赛季${formatForm.seasonId}`
  const data = { shopId: shop, seasonId: formatForm.seasonId, formatCode: code, formatName: name,
    seatPoint: formatForm.seatPoint, rebuyPoint: formatForm.rebuyPoint, firstPoint: formatForm.firstPoint,
    secondPoint: formatForm.secondPoint, thirdPoint: formatForm.thirdPoint, firstWinPoint: formatForm.firstWinPoint }
  await performWrite(
    `确认保存赛制 ${name}（${code}，范围：${scopeText}）？同范围已有规则会覆盖并重新启用，已创建赛事不重算。`,
    () => api.upsertDealerFormat(data), '赛制已保存')
}

function editReward(row: api.DealerFormatVO, reward: api.DealerRewardRule) {
  if (busy.value || !hasPermission('bar:format:write') || reward.shopId !== shopId.value) return
  const form = rewardFormOf(row)
  form.rank = reward.rank
  form.assetType = (reward.assetType in assetLabels ? reward.assetType : 'BALANCE') as DealerAssetType
  form.itemId = reward.assetItemId
  form.amount = reward.assetAmount
}

async function saveReward(row: api.DealerFormatVO) {
  const shop = shopId.value, form = rewardFormOf(row)
  if (!shop || row.rule.shopId !== shop) return
  // 与后端注解对齐：TICKET 必带正券种编号，其余资产券种固定 0；数量为正整数
  const itemIdValid = form.assetType === 'TICKET' ? Number.isInteger(form.itemId) && form.itemId > 0 : form.itemId === 0
  if (!Number.isInteger(form.rank) || form.rank < 1 || form.rank > 3 ||
      !(assetOptions.some(o => o.value === form.assetType)) || !itemIdValid ||
      !Number.isInteger(form.amount) || form.amount < 1 || form.amount > 999999999) {
    ElMessage.warning('请核对名次、资产类型、券种编号与数量（入场券券种必填，其余券种为 0）'); return
  }
  const data = { shopId: shop, seasonId: row.rule.seasonId, formatCode: row.rule.formatCode,
    rank: form.rank, assetType: form.assetType, itemId: form.itemId, amount: form.amount }
  await performWrite(
    `确认保存 ${row.rule.formatName} 第${form.rank}名的${assetLabels[form.assetType]}奖励 ${form.amount}（账本单位）？同赛制同名次同资产类型已有规则会覆盖并启用。`,
    () => api.upsertDealerReward(data), '奖励规则已保存')
}

async function removeReward(row: api.DealerFormatVO, reward: api.DealerRewardRule) {
  const shop = shopId.value
  if (!shop || reward.shopId !== shop || !formats.value.some(f => f.rule.id === row.rule.id)) return
  await performWrite(
    `确认删除 ${row.rule.formatName} 第${reward.rank}名的${assetLabels[reward.assetType] || reward.assetType}奖励规则？删除后该名次不再发放此奖励。`,
    () => api.deleteDealerReward({ id: reward.id, shopId: shop }), '奖励规则已删除')
}

watch(shopId, () => {
  loadVersion++
  loading.value = false
  ready.value = false
  formats.value = []
  seasons.value = []
  canReadSeasons.value = false
  loadError.value = ''
  resetForms()
  if (shopId.value) loadAll()
}, { flush: 'sync' })

onMounted(async () => {
  await loadContext()
  if (shopId.value) await loadAll()
})
</script>

<style scoped>
.mt-12px { margin-top: 12px; }
.reward-block { padding: 8px 24px 16px 48px; }
.reward-form-title { margin: 16px 0 4px; }
.reward-form { max-width: 620px; }
.format-form { max-width: 620px; }
small { color: var(--el-text-color-secondary); display: block; }
</style>
