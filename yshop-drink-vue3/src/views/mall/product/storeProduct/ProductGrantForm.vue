<template>
  <el-drawer v-model="visible" :title="`套餐自动赠送 · ${product?.storeName || ''}`" size="660px" @closed="handleDrawerClosed">
    <div v-loading="initialLoading" class="grant-drawer">
      <el-alert
        title="配置按商品生效，商品的全部规格共用同一份权益。"
        type="info"
        :closable="false"
        show-icon
      />

      <el-card shadow="never" class="grant-settings">
        <div class="settings-row">
          <div>
            <div class="settings-title">本店套餐自动赠送</div>
            <div class="settings-description">
              此开关覆盖本店全部商品的配置权益；已冻结的旧订单计划不会因开关或配置变化而重算。
            </div>
          </div>
          <el-switch
            v-if="settingsReady"
            v-model="autoEnabled"
            :disabled="!canWrite || settingsSaving"
            :loading="settingsSaving"
            active-text="开启"
            inactive-text="关闭"
            @change="handleAutoEnabledChange"
          />
          <el-button v-else-if="settingsError" link type="primary" @click="loadSettings">
            重新读取
          </el-button>
          <span v-else class="muted">读取中…</span>
        </div>
        <div v-if="!canWrite" class="muted permission-note">当前账号只有读取权限。</div>
      </el-card>

      <el-alert
        v-if="settingsError"
        title="无法确认门店状态，商品权益变更已禁用。请重试；若持续失败，请检查门店营业状态和账号权限。"
        type="error"
        :closable="false"
        show-icon
      />

      <div class="section-heading">
        <div>
          <h3>套餐赠送内容</h3>
          <div class="muted">门店：{{ product?.shopName || product?.shopId }} · 商品 ID：{{ product?.id }}</div>
        </div>
        <el-button
          v-if="canWrite"
          type="primary"
          plain
          :disabled="!canWriteGrants()"
          @click="startCreate"
        >
          添加权益
        </el-button>
      </div>

      <el-alert
        v-if="grantsError"
        title="权益配置读取失败，请重试后再进行修改。"
        type="error"
        :closable="false"
        show-icon
      >
        <el-button link type="primary" @click="loadGrants">重试</el-button>
      </el-alert>

      <el-table v-else v-loading="grantsLoading" :data="grants" empty-text="暂无商品权益配置">
        <el-table-column label="权益类型" min-width="110">
          <template #default="scope">{{ assetTypeLabel(scope.row.assetType) }}</template>
        </el-table-column>
        <el-table-column label="券种" min-width="120">
          <template #default="scope">
            {{ scope.row.assetType === 'TICKET' ? ticketName(scope.row.itemId) : '—' }}
          </template>
        </el-table-column>
        <el-table-column label="每件发放" min-width="120">
          <template #default="scope">{{ formatGrantQty(scope.row) }}</template>
        </el-table-column>
        <el-table-column v-if="canWrite" label="操作" width="115" fixed="right">
          <template #default="scope">
            <el-button
              link
              type="primary"
              :disabled="!canWriteGrants()"
              @click="startEdit(scope.row)"
            >
              改数量
            </el-button>
            <el-button
              link
              type="danger"
              :loading="deletingGrantIds.includes(scope.row.id)"
              :disabled="!canWriteGrants() || deletingGrantIds.includes(scope.row.id)"
              @click="removeGrant(scope.row)"
            >
              删除
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-card v-if="canWrite && editorVisible" shadow="never" class="grant-editor">
        <template #header>
          <div class="editor-title">{{ editingGrant ? '修改发放数量' : '添加商品权益' }}</div>
        </template>
        <el-form label-width="100px" @submit.prevent>
          <el-form-item label="权益类型">
            <el-select
              v-model="editForm.assetType"
              class="full-width"
              :disabled="!!editingGrant || !canWriteGrants()"
              @change="handleAssetTypeChange"
            >
              <el-option
                v-for="item in assetTypes"
                :key="item.value"
                :label="item.label"
                :value="item.value"
              />
            </el-select>
          </el-form-item>
          <el-form-item v-if="editForm.assetType === 'TICKET'" label="券种">
            <el-select
              v-model="editForm.itemId"
              class="full-width"
              placeholder="请选择本店启用的券种"
              :loading="ticketItemsLoading"
              :disabled="!!editingGrant || !canWriteGrants()"
              @visible-change="ensureTicketItems"
            >
              <el-option v-for="item in ticketItems" :key="item.id" :label="item.name" :value="item.id" />
            </el-select>
            <div v-if="ticketItemsError" class="field-error">券种读取失败，请重新打开券种列表重试。</div>
          </el-form-item>
          <el-form-item label="每件发放" required>
            <el-input
              v-model.trim="editForm.qtyInput"
              class="qty-input"
              :placeholder="qtyPlaceholder"
              :disabled="!canWriteGrants()"
              autocomplete="off"
            >
              <template #append>{{ qtyUnit }}</template>
            </el-input>
            <div class="field-help">{{ qtyHelp }}</div>
          </el-form-item>
          <el-form-item>
            <el-button type="primary" :loading="saving" :disabled="!canWriteGrants()" @click="saveGrant">保存</el-button>
            <el-button :disabled="saving" @click="cancelEdit">取消</el-button>
          </el-form-item>
        </el-form>
      </el-card>
    </div>
  </el-drawer>
</template>

<script setup lang="ts">
import * as BarOperationsApi from '@/api/bar/operations'
import type { BarAssetType, SkuGrantVO, TicketItemVO } from '@/api/bar/operations'
import { getManagementContext } from '@/api/bar/management'
import { useUserStore } from '@/store/modules/user'

interface ProductRow {
  id: number
  shopId: number
  shopName?: string
  storeName?: string
}

const message = useMessage()
const userStore = useUserStore()
const canWrite = computed(
  () => userStore.permissions.includes('*:*:*') || userStore.permissions.includes('bar:asset:write')
)
const visible = ref(false)
const product = ref<ProductRow | null>(null)
const barShopId = ref<number | null>(null)
const grants = ref<SkuGrantVO[]>([])
const initialLoading = ref(false)
const grantsLoading = ref(false)
const grantsReady = ref(false)
const grantsError = ref(false)
const settingsReady = ref(false)
const settingsError = ref(false)
const settingsSaving = ref(false)
const autoEnabled = ref(false)
const savedAutoEnabled = ref(false)
const editorVisible = ref(false)
const editingGrant = ref<SkuGrantVO | null>(null)
const saving = ref(false)
const deletingGrantIds = ref<number[]>([])
const ticketItems = ref<TicketItemVO[]>([])
const ticketItemsLoading = ref(false)
const ticketItemsError = ref(false)
const ticketItemsShopId = ref<number | null>(null)

const assetTypes: { value: BarAssetType; label: string }[] = [
  { value: 'BALANCE', label: '店内余额' },
  { value: 'DRINK_CARD', label: '水卡' },
  { value: 'TICKET', label: '酒水券' },
  { value: 'CHIP', label: '游戏币' },
  { value: 'FRAGMENT', label: '道具碎片' }
]

const editForm = reactive({
  assetType: 'BALANCE' as BarAssetType,
  itemId: 0,
  qtyInput: ''
})

const qtyUnit = computed(() => {
  if (editForm.assetType === 'BALANCE') return '元'
  if (editForm.assetType === 'DRINK_CARD') return '张'
  return '个'
})
const qtyPlaceholder = computed(() => {
  if (editForm.assetType === 'BALANCE') return '例如 12.50'
  if (editForm.assetType === 'DRINK_CARD') return '例如 1.5'
  return '请输入整数'
})
const qtyHelp = computed(() => {
  if (editForm.assetType === 'BALANCE') return '按元填写，最多两位小数；保存时精确换算为分。'
  if (editForm.assetType === 'DRINK_CARD') return '水卡按 0.5 张为步长；保存为 0.1 张单位的 5 倍数。'
  if (editForm.assetType === 'TICKET') return '按整数张填写，数量将发放给所选券种。'
  return '按整数填写；非券种权益的券种 ID 固定为 0。'
})

interface GrantContext {
  generation: number
  shopId: number
  mallShopId: number
  productId: number
}

let contextGeneration = 0
let editorGeneration = 0

function captureContext(): GrantContext | null {
  if (!product.value || barShopId.value == null) return null
  return {
    generation: contextGeneration,
    shopId: barShopId.value,
    mallShopId: product.value.shopId,
    productId: product.value.id
  }
}

function isCurrentContext(context: GrantContext) {
  return (
    visible.value &&
    context.generation === contextGeneration &&
    product.value?.shopId === context.mallShopId &&
    barShopId.value === context.shopId &&
    product.value?.id === context.productId
  )
}

function canWriteGrants() {
  return (
    canWrite.value &&
    settingsReady.value &&
    !settingsError.value &&
    grantsReady.value &&
    !grantsLoading.value &&
    !grantsError.value
  )
}

function assetTypeLabel(type: BarAssetType) {
  return assetTypes.find((item) => item.value === type)?.label || type
}

function formatGrantQty(grant: SkuGrantVO) {
  if (grant.assetType === 'BALANCE') {
    return `${Math.floor(grant.qty / 100)}.${String(grant.qty % 100).padStart(2, '0')} 元`
  }
  if (grant.assetType === 'DRINK_CARD') {
    const whole = Math.floor(grant.qty / 10)
    const tenth = grant.qty % 10
    return `${whole}${tenth ? `.${tenth}` : ''} 张`
  }
  return `${grant.qty} 个`
}

function formatQtyInput(grant: SkuGrantVO) {
  if (grant.assetType === 'BALANCE') {
    return `${Math.floor(grant.qty / 100)}.${String(grant.qty % 100).padStart(2, '0')}`
  }
  if (grant.assetType === 'DRINK_CARD') {
    const whole = Math.floor(grant.qty / 10)
    const tenth = grant.qty % 10
    return `${whole}${tenth ? `.${tenth}` : ''}`
  }
  return String(grant.qty)
}

function ticketName(itemId: number) {
  return ticketItems.value.find((item) => item.id === itemId)?.name || `券种 #${itemId}`
}

function parseQtyInput(assetType = editForm.assetType, rawInput = editForm.qtyInput): number | null {
  const input = rawInput.trim()
  if (assetType === 'BALANCE') {
    const match = /^(\d+)(?:\.(\d{1,2}))?$/.exec(input)
    if (!match) return null
    const qty = Number(match[1]) * 100 + Number((match[2] || '').padEnd(2, '0') || 0)
    return Number.isSafeInteger(qty) && qty > 0 ? qty : null
  }
  if (assetType === 'DRINK_CARD') {
    const match = /^(\d+)(?:\.([05]))?$/.exec(input)
    if (!match) return null
    const qty = Number(match[1]) * 10 + (match[2] === '5' ? 5 : 0)
    return Number.isSafeInteger(qty) && qty > 0 && qty % 5 === 0 ? qty : null
  }
  if (!/^\d+$/.test(input)) return null
  const qty = Number(input)
  return Number.isSafeInteger(qty) && qty > 0 ? qty : null
}

async function loadGrants() {
  const context = captureContext()
  if (!context) return false
  grantsLoading.value = true
  grantsReady.value = false
  grantsError.value = false
  try {
    const rows = await BarOperationsApi.getSkuGrantList({
      shopId: context.shopId,
      productId: context.productId
    })
    if (!isCurrentContext(context)) return false
    if (!Array.isArray(rows)) throw new Error('Invalid grant list')
    grants.value = rows
    if (rows.some((grant) => grant.assetType === 'TICKET')) {
      await ensureTicketItems(true, context)
      if (!isCurrentContext(context)) return false
    }
    grantsReady.value = true
    return true
  } catch {
    if (isCurrentContext(context)) {
      grants.value = []
      grantsError.value = true
      message.error('商品权益读取失败')
    }
    return false
  } finally {
    if (isCurrentContext(context)) grantsLoading.value = false
  }
}

async function loadSettings() {
  const context = captureContext()
  if (!context) return false
  settingsReady.value = false
  settingsError.value = false
  try {
    const settings = await BarOperationsApi.getOrderGrantSettings(context.shopId)
    if (!isCurrentContext(context)) return false
    if (typeof settings?.autoEnabled !== 'boolean') throw new Error('Missing autoEnabled')
    savedAutoEnabled.value = settings.autoEnabled
    autoEnabled.value = settings.autoEnabled
    settingsReady.value = true
    return true
  } catch {
    if (isCurrentContext(context)) {
      settingsError.value = true
      message.error('本店套餐自动赠送设置读取失败')
    }
    return false
  }
}

async function open(row: ProductRow) {
  const generation = ++contextGeneration
  const current = () => visible.value && generation === contextGeneration &&
    product.value?.shopId === row.shopId && product.value?.id === row.id
  visible.value = true
  product.value = { ...row }
  barShopId.value = null
  editorVisible.value = false
  editingGrant.value = null
  grants.value = []
  grantsReady.value = false
  grantsLoading.value = false
  grantsError.value = false
  settingsReady.value = false
  settingsError.value = false
  settingsSaving.value = false
  autoEnabled.value = false
  savedAutoEnabled.value = false
  saving.value = false
  deletingGrantIds.value = []
  initialLoading.value = false
  ticketItems.value = []
  ticketItemsLoading.value = false
  ticketItemsShopId.value = null
  ticketItemsError.value = false

  if (!Number.isSafeInteger(row.id) || row.id <= 0 || !Number.isSafeInteger(row.shopId) || row.shopId <= 0) {
    grants.value = []
    grantsError.value = true
    settingsReady.value = false
    settingsError.value = true
    message.error('商品或门店 ID 缺失，无法读取权益配置')
    return
  }

  initialLoading.value = true
  try {
    // Product rows carry mall ids; every Bar request requires the explicit authorized mapping.
    const management = await getManagementContext()
    if (!current()) return
    const matches = Array.isArray(management?.shops)
      ? management.shops.filter(shop => shop.mallShopId === row.shopId) : []
    if (matches.length !== 1 || !Number.isSafeInteger(matches[0].id) || matches[0].id <= 0) {
      throw new Error('Missing or ambiguous Bar mapping')
    }
    barShopId.value = matches[0].id
    await Promise.all([loadGrants(), loadSettings()])
  } catch {
    if (current()) {
      grantsError.value = true
      settingsError.value = true
      message.error('无法确认商品所属酒馆，权益配置已禁用，请核对门店映射与权限')
    }
  } finally {
    if (current()) initialLoading.value = false
  }
}

function handleDrawerClosed() {
  if (visible.value) return
  contextGeneration++
  product.value = null
  barShopId.value = null
  grantsReady.value = false
}

function startCreate() {
  if (!canWriteGrants() || saving.value) return
  editorGeneration++
  editingGrant.value = null
  editForm.assetType = 'BALANCE'
  editForm.itemId = 0
  editForm.qtyInput = ''
  editorVisible.value = true
}

function startEdit(grant: SkuGrantVO) {
  if (!canWriteGrants() || saving.value) return
  editorGeneration++
  editingGrant.value = grant
  editForm.assetType = grant.assetType
  editForm.itemId = grant.assetType === 'TICKET' ? grant.itemId : 0
  editForm.qtyInput = formatQtyInput(grant)
  editorVisible.value = true
}

function cancelEdit() {
  editorGeneration++
  editorVisible.value = false
  editingGrant.value = null
}

async function ensureTicketItems(opened = true, requestedContext = captureContext()) {
  const context = requestedContext
  if (!opened || !context || !isCurrentContext(context)) return false
  if (ticketItemsShopId.value === context.shopId && !ticketItemsError.value) return true
  if (ticketItemsLoading.value) return false
  ticketItemsLoading.value = true
  ticketItemsError.value = false
  try {
    const items = await BarOperationsApi.getTicketItems(context.shopId)
    if (!isCurrentContext(context)) return false
    if (!Array.isArray(items)) throw new Error('Invalid ticket list')
    ticketItems.value = items
    ticketItemsShopId.value = context.shopId
    return true
  } catch {
    if (isCurrentContext(context)) {
      ticketItems.value = []
      ticketItemsError.value = true
      message.error('本店启用券种读取失败')
    }
    return false
  } finally {
    if (isCurrentContext(context)) ticketItemsLoading.value = false
  }
}

function handleAssetTypeChange(type: BarAssetType) {
  editForm.itemId = 0
  editForm.qtyInput = ''
  if (type === 'TICKET') void ensureTicketItems()
}

async function saveGrant() {
  const context = captureContext()
  if (!context || !canWriteGrants() || !editorVisible.value || saving.value) return
  const editorVersion = editorGeneration
  const assetType = editForm.assetType
  const itemId = assetType === 'TICKET' ? editForm.itemId : 0
  const input = editForm.qtyInput
  const qty = parseQtyInput(assetType, input)
  if (qty === null) {
    message.warning(`请输入有效的${qtyUnit.value}数量`)
    return
  }

  saving.value = true
  try {
    if (assetType === 'TICKET') {
      if (!ticketItemsShopId.value || ticketItemsShopId.value !== context.shopId || ticketItemsError.value) {
        const loaded = await ensureTicketItems(true, context)
        if (!isCurrentContext(context)) return
        if (!loaded) {
          message.warning('券种列表尚未读取成功，请重试后再保存')
          return
        }
      }
      if (!ticketItems.value.some((item) => item.id === itemId)) {
        message.warning('请选择本店当前启用的券种')
        return
      }
    }

    if (!isCurrentContext(context) || !canWriteGrants() || !editorVisible.value || editorGeneration !== editorVersion) return
    const savedId = await BarOperationsApi.upsertSkuGrant({
      shopId: context.shopId,
      productId: context.productId,
      assetType,
      itemId,
      qty
    })
    if (!Number.isSafeInteger(savedId) || savedId <= 0) throw new Error('Invalid grant response')
    if (!isCurrentContext(context)) return
    message.success('商品权益已保存')
    cancelEdit()
    await loadGrants()
  } catch {
    if (isCurrentContext(context)) message.error('商品权益保存失败')
  } finally {
    if (isCurrentContext(context)) saving.value = false
  }
}

async function removeGrant(grant: SkuGrantVO) {
  const context = captureContext()
  if (!context || !canWriteGrants() || deletingGrantIds.value.includes(grant.id)) return
  deletingGrantIds.value = [...deletingGrantIds.value, grant.id]
  try {
    try {
      await message.delConfirm()
    } catch {
      return
    }
    if (!isCurrentContext(context) || !canWriteGrants()) return
    const deleted = await BarOperationsApi.deleteSkuGrant({ id: grant.id, shopId: context.shopId })
    if (deleted !== true) throw new Error('Delete was not confirmed')
    if (!isCurrentContext(context)) return
    message.success('商品权益已删除')
    await loadGrants()
  } catch {
    if (isCurrentContext(context)) message.error('商品权益删除失败')
  } finally {
    if (isCurrentContext(context)) {
      deletingGrantIds.value = deletingGrantIds.value.filter((id) => id !== grant.id)
    }
  }
}

async function handleAutoEnabledChange(value: boolean | string | number) {
  const context = captureContext()
  if (
    !context ||
    !canWrite.value ||
    !settingsReady.value ||
    settingsError.value ||
    typeof value !== 'boolean' ||
    settingsSaving.value
  ) {
    autoEnabled.value = savedAutoEnabled.value
    return
  }
  const previous = savedAutoEnabled.value
  settingsSaving.value = true
  try {
    const saved = await BarOperationsApi.setOrderGrantSettings({ shopId: context.shopId, autoEnabled: value })
    if (saved !== true) throw new Error('Settings save was not confirmed')
    if (!isCurrentContext(context)) return
    savedAutoEnabled.value = value
    autoEnabled.value = value
    message.success('本店套餐自动赠送设置已保存')
  } catch {
    if (isCurrentContext(context)) {
      autoEnabled.value = previous
      message.error('自动发放设置保存失败，已恢复原状态')
    }
  } finally {
    if (isCurrentContext(context)) settingsSaving.value = false
  }
}

defineExpose({ open })
</script>

<style scoped>
.grant-drawer {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.grant-settings {
  border: 1px solid var(--el-border-color-lighter);
}

.settings-row,
.section-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}

.settings-title,
.editor-title {
  font-weight: 600;
}

.settings-description,
.muted,
.field-help {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.6;
}

.permission-note {
  margin-top: 8px;
}

.section-heading h3 {
  margin: 0 0 4px;
  font-size: 16px;
}

.grant-editor {
  margin-top: 4px;
}

.full-width {
  width: 100%;
}

.qty-input {
  max-width: 260px;
}

.field-help {
  margin-top: 4px;
}

.field-error {
  width: 100%;
  margin-top: 4px;
  color: var(--el-color-danger);
  font-size: 12px;
}
</style>
