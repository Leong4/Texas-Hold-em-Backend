<template>
  <ContentWrap title="水卡管理">
    <p class="grant-intro">先查找会员并核对钱包，再选择发放水卡或入场券。抵扣优惠券在「发券管理」单独处理。</p>
    <div class="watercard-actions"><section><h2>人工发放</h2><p>选择会员，核对当前水卡和流水后发放。每次调整保留原因和请求号。</p></section><section><h2>买套餐自动送水卡</h2><p>在套餐商品中配置赠送数量，付款成功后按冻结计划发放。赠送数量与水卡兑换价格分别配置。</p><router-link v-if="productEntry" :to="productEntry.path">配置套餐自动赠送 →</router-link><router-link v-if="autoGrantEntry" :to="autoGrantEntry.path">查看自动赠送记录 →</router-link><p v-if="!productEntry">当前账号未开放商品配置，请联系店主。</p></section></div>
    <BarShopPanel />
    <el-alert title="这里展示酒馆独立账本。酒馆余额与商城余额分开记账。" type="info" :closable="false" show-icon />

    <el-alert v-if="grantAttempt" :title="`门店:会员 ${grantAttempt.key} 有待核对的资产调整。保留原请求号；切回原门店和会员、重新读取钱包与流水后再按原请求处理。`" type="warning" :closable="false" show-icon class="form-alert" />
    <section class="bar-section">
      <h2>发放给哪位会员</h2>
      <el-alert v-if="!canReadAssets" title="当前账号没有会员资产读取权限，无法查询或核对会员。" type="warning" :closable="false" show-icon />
      <MemberPicker v-model="selectedMember" :shop-id="shopId" :disabled="!canReadAssets || !shopId" />
    </section>

    <el-alert v-if="canReadAssets && !hasPermission('bar:asset:write')" title="当前账号只能查询。发放水卡或入场券需要店主授予资产写入权限。" type="info" :closable="false" show-icon />
    <el-empty v-if="!selectedMember" description="选择会员后，显示水卡与入场券发放窗口。" :image-size="64" />
    <template v-if="selectedMember">
      <div class="section-heading">
        <h2>会员资产</h2>
        <el-button :loading="refreshing" :disabled="!canReadAssets || refreshing" @click="refreshMemberData">刷新会员数据</el-button>
      </div>

      <section class="bar-section">
        <el-alert v-if="walletState === 'error'" :title="walletError" type="error" :closable="false" show-icon />
        <el-skeleton v-else-if="walletState === 'loading'" :rows="2" animated />
        <el-descriptions v-else-if="walletState === 'success' && wallet" :column="3" border>
          <el-descriptions-item label="酒馆余额">{{ formatFen(wallet.balanceFen) }} 元</el-descriptions-item>
          <el-descriptions-item label="水卡">{{ formatTenths(wallet.drinkCardTenths) }} 张</el-descriptions-item>
          <el-descriptions-item label="游戏币">{{ formatCount(wallet.chip) }} 个</el-descriptions-item>
          <el-descriptions-item label="碎片">{{ formatCount(wallet.fragment) }} 个</el-descriptions-item>
          <el-descriptions-item label="券种" :span="2">
            <span v-if="wallet.tickets?.length">{{ wallet.tickets.map(ticket => `${ticket.name}：${formatCount(ticket.qty)} 张`).join('；') }}</span>
            <span v-else>暂无可用券</span>
          </el-descriptions-item>
        </el-descriptions>
        <el-empty v-else description="选择会员后读取钱包；尚未取得真实数据。" :image-size="64" />
      </section>

      <section v-if="canReadAssets && hasPermission('bar:asset:write')" class="bar-section">
        <div class="section-heading"><h2>发放水卡 / 入场券</h2><div class="grant-actions"><el-button :disabled="Boolean(grantAttempt) || grantSaving || grantConfirming" @click="selectGrantAsset('DRINK_CARD')">发放水卡</el-button><el-button :disabled="Boolean(grantAttempt) || grantSaving || grantConfirming" @click="selectGrantAsset('TICKET')">发放入场券</el-button></div></div>
        <el-alert title="调整前必须成功读取钱包和资产流水。水卡以张输入、按 0.5 张步进，账本单位为 0.1 张；入场券按整数张发放。其他资产手工调整暂未启用。" type="warning" :closable="false" show-icon />
        <el-alert v-if="grantError" :title="grantError" type="error" :closable="false" show-icon class="form-alert" />
        <p v-if="grantAttempt && grantAttempt.key === selectionKey() && walletState === 'success' && assetRecordsState === 'success'" class="field-hint">原请求：{{ formatAssetQty(grantAttempt.payload.assetType, grantAttempt.payload.qty) }}；原因：{{ grantAttempt.payload.remark }}；请求号：{{ grantAttempt.payload.requestId }}</p>
        <el-form label-width="110px" class="grant-form">
          <el-form-item label="资产类型">
            <el-select v-model="grantForm.assetType" :disabled="Boolean(grantAttempt) || grantSaving">
              <el-option v-if="tavernFeatures.nonCardManualAdjustment" label="酒馆余额" value="BALANCE" />
              <el-option label="水卡" value="DRINK_CARD" />
              <el-option label="入场券" value="TICKET" />
              <el-option v-if="tavernFeatures.nonCardManualAdjustment" label="游戏币（仅后台账本）" value="CHIP" />
              <el-option v-if="tavernFeatures.nonCardManualAdjustment" label="碎片" value="FRAGMENT" />
            </el-select>
          </el-form-item>
          <el-form-item v-if="grantForm.assetType === 'TICKET'" label="券种">
            <el-select v-model="grantForm.itemId" :loading="ticketItemsState === 'loading'" :disabled="Boolean(grantAttempt) || grantSaving || ticketItemsState !== 'success'" placeholder="选择本店启用券种">
              <el-option v-for="ticket in ticketItems" :key="ticket.id" :label="`${ticket.name}（ID ${ticket.id}）`" :value="ticket.id" />
            </el-select>
            <p v-if="ticketItemsState === 'error'" class="field-error">券种读取失败，暂不能调整入场券。{{ ticketItemsError }}</p>
            <p v-else-if="ticketItemsState === 'success' && !ticketItems.length" class="field-error">本店没有可用券种。</p>
          </el-form-item>
          <el-form-item label="方向">
            <el-radio-group v-model="grantForm.direction" :disabled="Boolean(grantAttempt) || grantSaving">
              <el-radio-button label="add">发放 / 增加</el-radio-button>
              <el-radio-button label="deduct">扣减</el-radio-button>
            </el-radio-group>
          </el-form-item>
          <el-form-item label="数量">
            <el-input v-model="grantForm.quantity" :disabled="Boolean(grantAttempt) || grantSaving" :placeholder="quantityPlaceholder" inputmode="decimal" />
            <span class="field-hint">{{ quantityHint }}</span>
          </el-form-item>
          <el-form-item label="调整原因">
            <el-input v-model="grantForm.remark" type="textarea" maxlength="200" show-word-limit :disabled="Boolean(grantAttempt) || grantSaving" placeholder="填写可追溯的调整原因" />
          </el-form-item>
          <el-form-item>
            <el-button type="primary" :loading="grantSaving || grantConfirming" :disabled="!canSubmitGrant" @click="submitGrant">
              {{ grantAttempt ? '按相同请求重试' : '确认资产调整' }}
            </el-button>
            <span v-if="grantAttempt" class="field-hint">失败重试会使用同一请求号和原参数，避免重复入账。</span>
          </el-form-item>
        </el-form>
      </section>

      <section v-if="hasPermission('bar:asset:read')" class="bar-section">
        <div class="section-heading">
          <h2>资产流水</h2>
          <el-button :loading="assetRecordsState === 'loading'" :disabled="assetRecordsState === 'loading'" @click="loadAssetRecords">刷新流水</el-button>
        </div>
        <el-alert v-if="assetRecordsState === 'error'" :title="assetRecordsError" type="error" :closable="false" show-icon />
        <el-skeleton v-else-if="assetRecordsState === 'loading'" :rows="3" animated />
        <template v-else-if="assetRecordsState === 'success'">
          <el-table v-if="assetRows.length" :data="assetRows" stripe>
            <el-table-column prop="createTime" label="时间" min-width="160">
              <template #default="scope">{{ formatTime(scope.row.createTime) }}</template>
            </el-table-column>
            <el-table-column label="资产" min-width="150">
              <template #default="scope">{{ assetLabel(scope.row) }}</template>
            </el-table-column>
            <el-table-column label="变动" min-width="120">
              <template #default="scope">{{ formatAssetQty(scope.row.assetType, scope.row.delta) }}</template>
            </el-table-column>
            <el-table-column label="变动后" min-width="120">
              <template #default="scope">{{ formatAssetQty(scope.row.assetType, scope.row.afterQty) }}</template>
            </el-table-column>
            <el-table-column prop="bizType" label="业务类型" width="110" />
            <el-table-column prop="remark" label="备注" min-width="160" show-overflow-tooltip />
            <el-table-column prop="requestId" label="请求号" min-width="180" show-overflow-tooltip />
          </el-table>
          <el-empty v-else description="暂无资产流水" :image-size="64" />
          <div class="pager">
            <span>第 {{ assetPage }} 页 · 共 {{ formatCount(assetTotal) }} 条</span>
            <el-button :disabled="assetPage <= 1 || assetRecordsState !== 'success'" @click="changeAssetPage(-1)">上一页</el-button>
            <el-button :disabled="assetPage * pageSize >= assetTotal || assetRecordsState !== 'success'" @click="changeAssetPage(1)">下一页</el-button>
          </div>
        </template>
      </section>

      <section v-if="hasPermission('bar:score:read')" class="bar-section">
        <div class="section-heading">
          <h2>积分流水</h2>
          <el-button :loading="scoreRecordsState === 'loading'" :disabled="scoreRecordsState === 'loading'" @click="loadScoreRecords">刷新流水</el-button>
        </div>
        <el-alert v-if="scoreRecordsState === 'error'" :title="scoreRecordsError" type="error" :closable="false" show-icon />
        <el-skeleton v-else-if="scoreRecordsState === 'loading'" :rows="3" animated />
        <template v-else-if="scoreRecordsState === 'success'">
          <p class="field-hint">查询该会员全部赛季流水；此页不提供手工调分入口，因为没有可验证的赛季选择项。</p>
          <el-table v-if="scoreRows.length" :data="scoreRows" stripe>
            <el-table-column label="营业日" min-width="130">
              <template #default="scope">{{ formatTime(scope.row.bizDate) }}</template>
            </el-table-column>
            <el-table-column prop="seasonId" label="赛季 ID" width="100" />
            <el-table-column label="积分变动" width="110">
              <template #default="scope">{{ signed(scope.row.delta) }}</template>
            </el-table-column>
            <el-table-column prop="afterScore" label="变动后积分" width="110" />
            <el-table-column prop="bizType" label="业务类型" width="110" />
            <el-table-column prop="reason" label="原因" min-width="180" show-overflow-tooltip />
          </el-table>
          <el-empty v-else description="暂无积分流水" :image-size="64" />
          <div class="pager">
            <span>第 {{ scorePage }} 页 · 共 {{ formatCount(scoreTotal) }} 条</span>
            <el-button :disabled="scorePage <= 1 || scoreRecordsState !== 'success'" @click="changeScorePage(-1)">上一页</el-button>
            <el-button :disabled="scorePage * pageSize >= scoreTotal || scoreRecordsState !== 'success'" @click="changeScorePage(1)">下一页</el-button>
          </div>
        </template>
      </section>
    </template>
  </ContentWrap>
</template>

<script setup lang="ts">
import { tavernFeatures, canManuallyGrantAsset } from '@/layout/console/tavernFeatures'
import { useConsoleNavigation } from '@/layout/console/useConsoleNavigation'
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import * as MemberApi from '@/api/bar/members'
import BarShopPanel from '../BarShopPanel.vue'
import { useBarContext } from '../useBarContext'
import { formatBarDateTime } from '../format'
import MemberPicker from './MemberPicker.vue'
import type { BarAssetFlow, BarAssetType, BarMember, BarScoreFlow, BarTicketItem, BarWallet } from '@/api/bar/members'

type LoadState = 'idle' | 'loading' | 'success' | 'error' | 'denied'
type GrantPayload = Parameters<typeof MemberApi.grantMemberAsset>[0]
interface GrantAttempt { key: string; payload: GrantPayload }

const { visibleGroups } = useConsoleNavigation()
const productEntry = computed(() => visibleGroups.value.flatMap(group => group.entries).find(entry => entry.path === '/mall/product/store-product'))
const autoGrantEntry = computed(() => visibleGroups.value.flatMap(group => group.entries).find(entry => entry.path === '/bar/fulfillment'))
const { shopId, permissions, loadContext, hasPermission } = useBarContext()
const selectedMember = ref<BarMember | null>(null)
const pageSize = 10
const memberGeneration = ref(0)
const refreshing = ref(false)
const wallet = ref<BarWallet | null>(null)
const walletState = ref<LoadState>('idle')
const walletError = ref('')
const assetRows = ref<BarAssetFlow[]>([])
const assetRecordsState = ref<LoadState>('idle')
const assetRecordsError = ref('')
const assetPage = ref(1)
const assetTotal = ref(0)
const scoreRows = ref<BarScoreFlow[]>([])
const scoreRecordsState = ref<LoadState>('idle')
const scoreRecordsError = ref('')
const scorePage = ref(1)
const scoreTotal = ref(0)
const ticketItems = ref<BarTicketItem[]>([])
const ticketItemsState = ref<LoadState>('idle')
const ticketItemsError = ref('')
const grantSaving = ref(false)
const grantConfirming = ref(false)
const grantAttempt = ref<GrantAttempt | null>(null)
const grantError = ref('')
const grantForm = reactive({
  assetType: 'DRINK_CARD' as BarAssetType,
  itemId: 0,
  direction: 'add' as 'add' | 'deduct',
  quantity: '',
  remark: ''
})
let walletRequest = 0
let assetRequest = 0
let scoreRequest = 0
let ticketRequest = 0

const canReadAssets = computed(() => hasPermission('bar:asset:read'))
const canSubmitGrant = computed(() => canManuallyGrantAsset(grantForm.assetType) && canReadAssets.value && hasPermission('bar:asset:write') &&
  Number.isSafeInteger(shopId.value) && Boolean(selectedMember.value) &&
  walletState.value === 'success' && assetRecordsState.value === 'success' &&
  !grantSaving.value && !grantConfirming.value && ticketSelectionReady() &&
  (grantAttempt.value ? grantAttempt.value.key === selectionKey() : grantForm.quantity.trim().length > 0))
const quantityPlaceholder = computed(() => grantForm.assetType === 'BALANCE' ? '例如 20.00' : grantForm.assetType === 'DRINK_CARD' ? '例如 1.5' : '请输入正整数')
const quantityHint = computed(() => grantForm.assetType === 'BALANCE' ? '单位：元，最多两位小数。' : grantForm.assetType === 'DRINK_CARD' ? '单位：张，最多一位小数；服务端要求以 0.5 张递增。' : '单位：个，只接受正整数；扣减方向会自动记为负数。')

function ticketSelectionReady() {
  return grantForm.assetType !== 'TICKET' || (ticketItemsState.value === 'success' && ticketItems.value.length > 0)
}

function selectionKey() {
  return shopId.value && selectedMember.value ? `${shopId.value}:${selectedMember.value.id}` : ''
}

function isActive(generation: number, key: string, permission = 'bar:asset:read') {
  return generation === memberGeneration.value && key !== '' && key === selectionKey() && hasPermission(permission)
}

function selectGrantAsset(assetType: 'DRINK_CARD' | 'TICKET') {
  if (!canReadAssets.value || !hasPermission('bar:asset:write') || grantAttempt.value || grantSaving.value || grantConfirming.value) return
  grantForm.assetType = assetType
  grantForm.direction = 'add'
  grantForm.itemId = 0
  grantForm.quantity = ''
  grantForm.remark = ''
}

function resetGrantForm() {
  grantForm.assetType = 'DRINK_CARD'
  grantForm.itemId = 0
  grantForm.direction = 'add'
  grantForm.quantity = ''
  grantForm.remark = ''
  if (!grantAttempt.value) grantError.value = ''
  else grantError.value = '原资产调整结果待核对；不得改用新请求号重发。'
  grantConfirming.value = false
}

function clearMemberData() {
  walletRequest++
  assetRequest++
  scoreRequest++
  ticketRequest++
  wallet.value = null
  walletState.value = 'idle'
  walletError.value = ''
  assetRows.value = []
  assetRecordsState.value = 'idle'
  assetRecordsError.value = ''
  assetPage.value = 1
  assetTotal.value = 0
  scoreRows.value = []
  scoreRecordsState.value = 'idle'
  scoreRecordsError.value = ''
  scorePage.value = 1
  scoreTotal.value = 0
  ticketItems.value = []
  ticketItemsState.value = 'idle'
  ticketItemsError.value = ''
  resetGrantForm()
}

watch(shopId, () => {
  memberGeneration.value++
  selectedMember.value = null
  clearMemberData()
}, { flush: 'sync' })

watch(selectedMember, () => {
  memberGeneration.value++
  clearMemberData()
  if (selectedMember.value && Number.isSafeInteger(shopId.value) && canReadAssets.value) void loadMemberData()
}, { flush: 'sync' })

watch(permissions, () => {
  memberGeneration.value++
  clearMemberData()
  if (selectedMember.value && Number.isSafeInteger(shopId.value) && canReadAssets.value) void loadMemberData()
}, { flush: 'sync' })

onMounted(() => loadContext())

function validPage<T>(data: { list?: unknown; total?: unknown }): data is { list: T[]; total: number } {
  return Boolean(data && Array.isArray(data.list) && Number.isSafeInteger(data.total) && Number(data.total) >= 0)
}

async function loadWallet(generation: number, key: string, shop: number, user: number) {
  const request = ++walletRequest
  wallet.value = null
  walletError.value = ''
  walletState.value = hasPermission('bar:asset:read') ? 'loading' : 'denied'
  if (walletState.value !== 'loading') return
  try {
    const data = await MemberApi.getMemberWallet(shop, user)
    if (request !== walletRequest || !isActive(generation, key)) return
    if (!data || ![data.balanceFen, data.drinkCardTenths, data.chip, data.fragment].every(value => Number.isSafeInteger(value) && value >= 0) ||
        !Array.isArray(data.tickets) || !data.tickets.every(ticket => Number.isSafeInteger(ticket.itemId) && ticket.itemId > 0 && Number.isSafeInteger(ticket.qty) && ticket.qty >= 0 && typeof ticket.name === 'string')) throw new Error('钱包返回数据格式异常。')
    wallet.value = data
    walletState.value = 'success'
  } catch (error) {
    if (request !== walletRequest || !isActive(generation, key)) return
    walletError.value = errorMessage(error, '钱包读取失败，请重试。')
    walletState.value = 'error'
  }
}

async function loadAssetRecords() {
  const key = selectionKey()
  const generation = memberGeneration.value
  const shop = shopId.value
  const user = selectedMember.value?.id
  if (!key || !Number.isSafeInteger(shop) || !Number.isSafeInteger(user)) return
  const request = ++assetRequest
  assetRows.value = []
  assetRecordsError.value = ''
  assetRecordsState.value = hasPermission('bar:asset:read') ? 'loading' : 'denied'
  if (assetRecordsState.value !== 'loading') return
  try {
    const data = await MemberApi.getMemberAssetRecords({ shopId: shop!, userId: user!, pageNo: assetPage.value, pageSize })
    if (request !== assetRequest || !isActive(generation, key)) return
    if (!validPage<BarAssetFlow>(data)) throw new Error('资产流水返回数据格式异常。')
    assetRows.value = data.list
    assetTotal.value = data.total
    assetRecordsState.value = 'success'
  } catch (error) {
    if (request !== assetRequest || !isActive(generation, key)) return
    assetRecordsError.value = errorMessage(error, '资产流水读取失败，请重试。')
    assetRecordsState.value = 'error'
  }
}

async function loadScoreRecords() {
  const key = selectionKey()
  const generation = memberGeneration.value
  const shop = shopId.value
  const user = selectedMember.value?.id
  if (!key || !Number.isSafeInteger(shop) || !Number.isSafeInteger(user)) return
  const request = ++scoreRequest
  scoreRows.value = []
  scoreRecordsError.value = ''
  scoreRecordsState.value = hasPermission('bar:score:read') ? 'loading' : 'denied'
  if (scoreRecordsState.value !== 'loading') return
  try {
    const data = await MemberApi.getMemberScoreRecords({ shopId: shop!, userId: user!, pageNo: scorePage.value, pageSize })
    if (request !== scoreRequest || !isActive(generation, key, 'bar:score:read')) return
    if (!validPage<BarScoreFlow>(data)) throw new Error('积分流水返回数据格式异常。')
    scoreRows.value = data.list
    scoreTotal.value = data.total
    scoreRecordsState.value = 'success'
  } catch (error) {
    if (request !== scoreRequest || !isActive(generation, key, 'bar:score:read')) return
    scoreRecordsError.value = errorMessage(error, '积分流水读取失败，请重试。')
    scoreRecordsState.value = 'error'
  }
}

async function loadTicketItems(generation: number, key: string, shop: number) {
  const request = ++ticketRequest
  ticketItems.value = []
  ticketItemsError.value = ''
  ticketItemsState.value = hasPermission('bar:asset:write') ? 'loading' : 'denied'
  if (ticketItemsState.value !== 'loading') return
  try {
    const data = await MemberApi.listBarTicketItems(shop)
    if (request !== ticketRequest || !isActive(generation, key, 'bar:asset:write')) return
    if (!Array.isArray(data) || data.some(item => !Number.isSafeInteger(item?.id) || item.id <= 0 || typeof item.name !== 'string')) {
      throw new Error('券种返回数据格式异常。')
    }
    ticketItems.value = data
    ticketItemsState.value = 'success'
  } catch (error) {
    if (request !== ticketRequest || !isActive(generation, key, 'bar:asset:write')) return
    ticketItemsError.value = errorMessage(error, '券种读取失败。')
    ticketItemsState.value = 'error'
  }
}

async function loadMemberData() {
  const key = selectionKey()
  const generation = memberGeneration.value
  const shop = shopId.value
  const user = selectedMember.value?.id
  if (!key || !Number.isSafeInteger(shop) || !Number.isSafeInteger(user) || !hasPermission('bar:asset:read')) return
  refreshing.value = true
  await Promise.all([
    loadWallet(generation, key, shop!, user!),
    loadAssetRecords(),
    hasPermission('bar:score:read') ? loadScoreRecords() : Promise.resolve(),
    hasPermission('bar:asset:write') ? loadTicketItems(generation, key, shop!) : Promise.resolve()
  ])
  if (generation === memberGeneration.value && key === selectionKey()) refreshing.value = false
}

async function refreshMemberData() {
  if (refreshing.value || !selectedMember.value || !canReadAssets.value) return
  assetPage.value = 1
  scorePage.value = 1
  await loadMemberData()
}

async function changeAssetPage(delta: number) {
  const next = assetPage.value + delta
  if (next < 1 || (next - 1) * pageSize >= assetTotal.value) return
  assetPage.value = next
  await loadAssetRecords()
}

async function changeScorePage(delta: number) {
  const next = scorePage.value + delta
  if (next < 1 || (next - 1) * pageSize >= scoreTotal.value) return
  scorePage.value = next
  await loadScoreRecords()
}

function parseGrantUnits(type: BarAssetType, value: string): number | null {
  const input = value.trim()
  let units: number
  if (type === 'BALANCE') {
    if (!/^\d+(?:\.\d{1,2})?$/.test(input)) return null
    const [major, fraction = ''] = input.split('.')
    units = Number(major) * 100 + Number(fraction.padEnd(2, '0'))
  } else if (type === 'DRINK_CARD') {
    if (!/^\d+(?:\.\d)?$/.test(input)) return null
    const [major, fraction = '0'] = input.split('.')
    units = Number(major) * 10 + Number(fraction)
    if (units % 5 !== 0) return null
  } else {
    if (!/^\d+$/.test(input)) return null
    units = Number(input)
  }
  return Number.isSafeInteger(units) && units > 0 ? units : null
}

function requestId() {
  const uuid = globalThis.crypto?.randomUUID?.()
  return uuid || `asset-${Date.now()}-${Math.random().toString(36).slice(2, 14)}`
}

function buildGrantPayload() {
  const user = selectedMember.value
  const shop = shopId.value
  if (!user || !Number.isSafeInteger(user.id) || user.id <= 0 || !Number.isSafeInteger(shop) || shop! <= 0) return null
  if (!canManuallyGrantAsset(grantForm.assetType)) return null
  const units = parseGrantUnits(grantForm.assetType, grantForm.quantity)
  const remark = grantForm.remark.trim()
  if (units === null || !remark || remark.length > 200) return null
  let itemId = 0
  if (grantForm.assetType === 'TICKET') {
    itemId = grantForm.itemId
    if (!Number.isSafeInteger(itemId) || itemId <= 0 || !ticketItems.value.some(item => item.id === itemId)) return null
  }
  return {
    shopId: shop!, userId: user.id, assetType: grantForm.assetType, itemId,
    qty: grantForm.direction === 'deduct' ? -units : units,
    bizType: 'ADJUST' as const, remark, requestId: requestId()
  }
}

function contextStillMatches(key: string, generation: number) {
  return key !== '' && key === selectionKey() && generation === memberGeneration.value
}

function errorMessage(error: unknown, fallback: string) {
  const candidate = error as { response?: { data?: { msg?: unknown } }; message?: unknown } | null
  const serverMessage = candidate?.response?.data?.msg
  if (typeof serverMessage === 'string' && serverMessage) return `${fallback} ${serverMessage}`
  return typeof candidate?.message === 'string' && candidate.message ? `${fallback} ${candidate.message}` : fallback
}

async function sendGrantAttempt() {
  const attempt = grantAttempt.value
  if (!attempt || grantSaving.value || !canReadAssets.value || !hasPermission('bar:asset:write') ||
      walletState.value !== 'success' || assetRecordsState.value !== 'success') return
  const generation = memberGeneration.value
  if (!contextStillMatches(attempt.key, generation)) return
  grantSaving.value = true
  grantError.value = ''
  try {
    await MemberApi.grantMemberAsset(attempt.payload)
    if (!contextStillMatches(attempt.key, generation)) { grantError.value = '原资产调整已返回，请切回原会员回读并按同一请求号核对。'; return }
    grantAttempt.value = null
    grantForm.quantity = ''
    grantForm.remark = ''
    ElMessage.success('资产调整已提交，正在回读钱包和流水。')
  } catch (error) {
    if (!contextStillMatches(attempt.key, generation)) { grantError.value = '原资产调整结果未确认，请切回原会员按同一请求号核对。'; return }
    grantError.value = `${errorMessage(error, '资产调整未确认成功。')} 请按相同参数和请求号重试；失败期间表单已锁定。`
  } finally {
    grantSaving.value = false
  }
  if (contextStillMatches(attempt.key, generation) && !grantAttempt.value) await loadMemberData()
}

async function submitGrant() {
  if (grantAttempt.value) return sendGrantAttempt()
  if (grantConfirming.value || grantSaving.value || !canReadAssets.value || !hasPermission('bar:asset:write') ||
      walletState.value !== 'success' || assetRecordsState.value !== 'success') return
  const payload = buildGrantPayload()
  if (!payload) {
    ElMessage.error(grantForm.assetType === 'DRINK_CARD'
      ? '请填写有效数量、调整原因；水卡只接受 0.5 张的倍数。'
      : '请填写有效数量和调整原因，并选择有效券种。')
    return
  }
  const key = selectionKey()
  const generation = memberGeneration.value
  const direction = payload.qty > 0 ? '发放' : '扣减'
  const display = formatAssetQty(payload.assetType, payload.qty)
  grantConfirming.value = true
  try {
    await ElMessageBox.confirm(
      `将为 ${selectedMember.value?.nickname}（ID ${payload.userId}）${direction}${display}。原因：${payload.remark}。提交后会写入酒馆账本和不可修改的资产流水。`,
      '请确认人工资产调整', { type: 'warning', confirmButtonText: '确认调整', cancelButtonText: '返回修改' }
    )
  } catch {
    grantConfirming.value = false
    return
  }
  grantConfirming.value = false
  if (!contextStillMatches(key, generation) || !canReadAssets.value || !hasPermission('bar:asset:write') ||
      walletState.value !== 'success' || assetRecordsState.value !== 'success') return
  grantAttempt.value = { key, payload }
  await sendGrantAttempt()
}

function formatCount(value: number | null | undefined) {
  if (value === null || value === undefined) return '—'
  return Number.isSafeInteger(value) ? value.toLocaleString('zh-CN') : '超出精确范围'
}

function formatFen(value: number | null | undefined) {
  if (value === null || value === undefined || !Number.isSafeInteger(value)) return '—'
  const sign = value < 0 ? '-' : ''
  const absolute = Math.abs(value)
  return `${sign}${Math.floor(absolute / 100).toLocaleString('zh-CN')}.${String(absolute % 100).padStart(2, '0')}`
}

function formatTenths(value: number | null | undefined) {
  if (value === null || value === undefined || !Number.isSafeInteger(value)) return '—'
  const sign = value < 0 ? '-' : ''
  const absolute = Math.abs(value)
  return `${sign}${Math.floor(absolute / 10).toLocaleString('zh-CN')}.${absolute % 10}`
}

function formatAssetQty(type: BarAssetType, value: number | null | undefined) {
  if (type === 'BALANCE') return `${formatFen(value)} 元`
  if (type === 'DRINK_CARD') return `${formatTenths(value)} 张`
  return `${formatCount(value)} 个`
}

function assetLabel(row: BarAssetFlow) {
  if (row.assetType === 'BALANCE') return '酒馆余额'
  if (row.assetType === 'DRINK_CARD') return '水卡'
  if (row.assetType === 'TICKET') return row.itemName || `入场券（ID ${row.itemId}）`
  return row.assetType === 'CHIP' ? '游戏币' : row.assetType === 'FRAGMENT' ? '碎片' : row.assetType
}

function signed(value: number | null | undefined) {
  if (!Number.isSafeInteger(value)) return '—'
  return Number(value) > 0 ? `+${value}` : String(value)
}

function formatTime(value: string | number | number[] | null | undefined) {
  return formatBarDateTime(value)
}

watch(() => grantForm.assetType, (type) => {
  if (type !== 'TICKET') grantForm.itemId = 0
})

defineExpose({
  parseGrantUnits, formatFen, formatTenths, formatAssetQty, buildGrantPayload, submitGrant,
  loadMemberData, loadAssetRecords, loadScoreRecords, refreshMemberData, changeAssetPage,
  selectedMember, wallet, walletState, assetRows, assetRecordsState, assetPage, scoreRows,
  scoreRecordsState, grantForm, grantAttempt, grantError, canSubmitGrant, ticketItemsState,
  memberGeneration
})
</script>

<style scoped>
.watercard-actions{display:grid;grid-template-columns:1fr 1fr;gap:16px;margin-bottom:22px}.watercard-actions section{padding:18px;border:1px solid var(--el-border-color);border-radius:10px;min-width:0}.watercard-actions h2{margin:0 0 10px;font-size:17px}.watercard-actions p{line-height:1.8;color:var(--el-text-color-secondary);margin:0 0 12px}.watercard-actions a{display:block;color:var(--el-color-primary);padding:6px 0}@media(max-width:800px){.watercard-actions{grid-template-columns:1fr}}

.grant-intro { color:var(--el-text-color-secondary);line-height:1.8;margin:0 0 18px; }
.grant-actions { display:flex;gap:8px;flex-wrap:wrap; }
.grant-actions .el-button+.el-button{margin-left:0}

.bar-section { padding: 18px; margin-top: 18px; border: 1px solid var(--el-border-color); border-radius: 8px; background: var(--el-bg-color); }
.bar-section h2, .section-heading h2 { margin: 0; font-size: 17px; }
.section-heading { display: flex; justify-content: space-between; align-items: center; gap: 12px; margin: 22px 0 12px; }
.bar-section .section-heading { margin: 0 0 12px; }
.grant-form { max-width: 760px; margin-top: 18px; }
.grant-form .el-select, .grant-form .el-input { width: min(100%, 420px); }
.field-hint, .field-error { display: block; margin: 6px 0 0; color: var(--el-text-color-secondary); font-size: 13px; }
.field-error { color: var(--el-color-danger); }
.form-alert { margin-top: 12px; }
.pager { display: flex; flex-wrap: wrap; justify-content: flex-end; align-items: center; gap: 8px; margin-top: 14px; }
.pager span { margin-right: auto; color: var(--el-text-color-secondary); font-size: 13px; }
@media (max-width: 640px) {
  .bar-section { padding: 14px; }
  .section-heading { align-items: flex-start; }
  .pager { justify-content: flex-start; }
}
</style>
