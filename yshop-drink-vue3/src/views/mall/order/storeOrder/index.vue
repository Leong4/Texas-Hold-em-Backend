<template>
  <div class="river-order-workspace">
    <header class="workspace-heading">
      <div>
        <div class="workspace-eyebrow">商城运营 / 订单</div>
        <h1>订单处理</h1>
        <p>按订单状态和顾客信息定位订单，查看商品、商城支付与履约记录。</p>
      </div>
      <div class="heading-count">
        <span class="heading-count__value">{{ total }}</span>
        <span>条符合条件</span>
      </div>
    </header>

    <ContentWrap class="workspace-panel">
      <div class="filter-block status-block">
        <div class="filter-label">订单状态</div>
        <el-radio-group
          v-model="orderStatusFilter"
          class="status-options"
          size="default"
          @change="queryOrderStatus"
        >
          <el-radio-button
            v-for="item in orderStatusOptions"
            :key="item.value || 'all'"
            :label="item.value"
          >
            {{ item.label }}
          </el-radio-button>
        </el-radio-group>
      </div>

      <el-form
        ref="queryFormRef"
        :model="queryParams"
        class="search-form"
        label-position="top"
        @submit.prevent
      >
        <div class="search-grid">
          <el-form-item label="订单号" prop="orderId">
            <el-input
              v-model="queryParams.orderId"
              placeholder="搜索订单号"
              clearable
              @keyup.enter="handleQuery"
            />
          </el-form-item>
          <el-form-item label="顾客姓名" prop="realName">
            <el-input
              v-model="queryParams.realName"
              placeholder="搜索顾客姓名"
              clearable
              @keyup.enter="handleQuery"
            />
          </el-form-item>
          <el-form-item label="联系电话" prop="userPhone">
            <el-input
              v-model="queryParams.userPhone"
              placeholder="搜索联系电话"
              clearable
              @keyup.enter="handleQuery"
            />
          </el-form-item>
          <el-form-item label="下单时间" prop="createTime">
            <el-date-picker
              v-model="queryParams.createTime"
              value-format="YYYY-MM-DD HH:mm:ss"
              type="daterange"
              start-placeholder="开始日期"
              end-placeholder="结束日期"
              :default-time="[new Date('1 00:00:00'), new Date('1 23:59:59')]"
              class="date-range"
            />
          </el-form-item>
          <el-form-item label="支付渠道" class="pay-filter">
            <el-select
              v-model="payStatusFilter"
              placeholder="全部渠道"
              clearable
              @change="queryPayStatus"
            >
              <el-option label="全部渠道" value="" />
              <el-option label="微信支付" value="weixin" />
              <el-option label="支付宝支付" value="alipay" />
              <el-option label="商城余额支付" value="yue" />
            </el-select>
          </el-form-item>
        </div>
        <div class="search-actions">
          <el-button type="primary" @click="handleQuery">
            <Icon icon="ep:search" class="mr-5px" />
            搜索订单
          </el-button>
          <el-button @click="resetQuery">
            <Icon icon="ep:refresh" class="mr-5px" />
            重置条件
          </el-button>
        </div>
      </el-form>
    </ContentWrap>

    <el-alert
      v-if="queryError"
      class="query-error"
      title="订单读取失败，当前列表已清空。请检查网络或权限后重试。"
      type="error"
      show-icon
      :closable="false"
    >
      <el-button link type="primary" @click="getList">重新读取</el-button>
    </el-alert>

    <ContentWrap class="workspace-panel table-panel">
      <div class="table-heading">
        <div>
          <h2>订单列表</h2>
          <span>金额按商城订单字段展示；水卡用量按 0.1 张为单位展示。</span>
        </div>
        <el-button :loading="loading" @click="getList">
          <Icon icon="ep:refresh" class="mr-5px" />
          刷新
        </el-button>
      </div>

      <p class="order-scroll-hint">左右滑动表格，查看商品、金额、状态及操作。</p>
      <div class="orders-table-scroll" role="region" aria-label="订单表，可左右滑动查看全部列" tabindex="0">
      <el-table
        v-loading="loading"
        :data="list"
        class="orders-table"
        row-key="id"
        empty-text="暂无符合条件的订单"
      >
        <el-table-column label="订单" min-width="205">
          <template #default="{ row }">
            <div class="order-primary">
              <el-tag size="small" effect="plain">{{ orderTypeLabel(row.orderType) }}</el-tag>
              <span class="order-id">{{ row.orderId || '订单号待确认' }}</span>
            </div>
            <div class="order-secondary">
              <span v-if="row.shopName">{{ row.shopName }}</span>
              <span v-if="row.id != null">ID {{ row.id }}</span>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="顾客信息" min-width="185">
          <template #default="{ row }">
            <div class="info-secondary">
              {{ row.userRespVO?.nickname || (row.uid != null ? '会员 ' + row.uid : '顾客信息待确认') }}
            </div>
          </template>
        </el-table-column>

        <el-table-column label="商品" min-width="280">
          <template #default="{ row }">
            <div
              v-for="(item, index) in row.storeOrderCartInfoDOList || []"
              :key="item.id || item.cartId || index"
              class="order-item"
            >
              <el-image
                v-if="item.image"
                :src="item.image"
                :preview-src-list="[item.image]"
                :initial-index="0"
                :preview-teleported="true"
                fit="cover"
                class="order-item__image"
              />
              <div class="order-item__detail">
                <span class="order-item__name">{{ item.title || '商品信息待确认' }}</span>
                <span class="order-item__meta">
                  {{ item.spec || '默认规格' }} · {{ item.price == null ? '价格待确认' : '￥' + item.price }} × {{ item.number == null ? '数量待确认' : item.number }}
                </span>
              </div>
            </div>
            <span v-if="!row.storeOrderCartInfoDOList?.length" class="muted-text">商品明细待确认</span>
          </template>
        </el-table-column>

        <el-table-column label="订单金额 / 支付" min-width="170">
          <template #default="{ row }">
            <div class="amount-primary">{{ orderAmountLabel(row) }}</div>
            <div class="info-secondary">{{ paymentMethodLabel(row) }}</div>
            <div v-if="row.totalNum != null" class="info-secondary">共 {{ row.totalNum }} 件</div>
          </template>
        </el-table-column>

        <el-table-column label="状态 / 时间" min-width="175">
          <template #default="{ row }">
            <el-tag :type="statusTagType(row)" effect="light" class="status-tag">
              {{ orderStatusLabel(row) }}
            </el-tag>
            <div class="info-secondary time-line">
              <span>下单 {{ formatDateValue(row.createTime) }}</span>
              <span v-if="row.payTime">支付 {{ formatDateValue(row.payTime) }}</span>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="操作" fixed="right" width="205" class-name="action-column">
          <template #default="{ row }">
            <div class="action-area">
              <el-button
                v-if="statusCodeOf(row) === 'UNPAID' && row.payAsset !== 'DRINK_CARD'"
                link
                type="primary"
                @click="openForm('updateOrder', row.id)"
                v-hasPermi="['order:store-order:update']"
              >
                编辑
              </el-button>
              <el-button
                v-if="statusCodeOf(row) === 'PAID_UNSHIPPED' && row.orderType === 'takein'"
                link
                type="primary"
                @click="handleTake(row.id)"
                v-hasPermi="['order:store-order:delete']"
              >
                确认履约
              </el-button>
              <el-button
                v-if="statusCodeOf(row) === 'REFUNDING'"
                link
                type="primary"
                @click="openForm('refundOrder', row.id)"
                v-hasPermi="['order:store-order:refund']"
              >
                确认退款
              </el-button>
              <el-button
                v-if="canRefund(row)"
                link
                type="danger"
                plain
                @click="openForm('refundOrder', row.id)"
                v-hasPermi="['order:store-order:refund']"
              >
                退款
              </el-button>
              <el-dropdown trigger="click">
                <el-button link type="primary" class="more-action">
                  更多 <Icon icon="ep:arrow-down" />
                </el-button>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item
                      v-if="statusCodeOf(row) === 'UNPAID' && row.payAsset !== 'DRINK_CARD'"
                      v-hasPermi="['order:store-order:delete']"
                      @click="handlePay(row.id)"
                    >
                      确认付款
                    </el-dropdown-item>
                    <el-dropdown-item
                      v-hasPermi="['order:store-order:query']"
                      @click="openForm('orderDetail', row.id)"
                    >订单详情</el-dropdown-item>
                    <el-dropdown-item
                      v-hasPermi="['order:store-order:query']"
                      @click="openForm('orderRecord', row.id)"
                    >订单记录</el-dropdown-item>
                    <el-dropdown-item
                      v-if="row.paid === 1"
                      v-hasPermi="['order:store-order:query']"
                      @click="openForm('refundLogs', row.id)"
                    >退款记录</el-dropdown-item>
                    <el-dropdown-item
                      v-hasPermi="['order:store-order:delete']"
                      @click="handleDelete(row.id)"
                    >删除订单</el-dropdown-item>
                    <el-dropdown-item
                      v-if="statusCodeOf(row) !== 'UNPAID'"
                      v-hasPermi="['order:store-order:update']"
                      @click="openForm('remark', row.id)"
                    >
                      订单备注
                    </el-dropdown-item>
                    <el-dropdown-item
                      v-if="statusCodeOf(row) === 'SHIPPED'"
                      v-hasPermi="['order:store-order:delete']"
                      @click="handleTake(row.id)"
                    >
                      后台收货
                    </el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
            </div>
          </template>
        </el-table-column>
      </el-table>
      </div>

      <Pagination
        :total="total"
        v-model:page="queryParams.pageNo"
        v-model:limit="queryParams.pageSize"
        @pagination="getList"
      />
    </ContentWrap>

    <StoreOrderForm ref="formRef" @success="getList" />
    <OrderSendInfo ref="formRef2" @success="getList" />
    <StoreOrderRemark ref="formRef3" @success="getList" />
    <OrderDetail ref="formRef4" />
    <OrderRecord ref="formRef5" />
    <StoreOrderRefund ref="formRef6" @success="getList" />
    <StoreOrderRefundLogs ref="formRef7" />
  </div>
</template>

<script setup lang="ts" name="StoreOrder">
import { checkPermi } from '@/utils/permission'
import { statusCodeOf } from '@/utils/orderStatus'
import { formatDate } from '@/utils/formatTime'
import * as StoreOrderApi from '@/api/mall/order/storeOrder'
import StoreOrderForm from './StoreOrderForm.vue'
import OrderSendInfo from './OrderSendInfo.vue'
import StoreOrderRemark from './StoreOrderRemark.vue'
import StoreOrderRefund from './StoreOrderRefund.vue'
import StoreOrderRefundLogs from './StoreOrderRefundLogs.vue'
import OrderDetail from './OrderDetail.vue'
import OrderRecord from './OrderRecord.vue'
import { watch } from 'vue'
import { useRoute } from 'vue-router'

const message = useMessage()
const { t } = useI18n()
const route = useRoute()
const loading = ref(true)
const queryError = ref(false)
const total = ref(0)
const list = ref<StoreOrderApi.StoreOrderVO[]>([])
const allowedOrderStatusFilters = new Set(['', '0', '1', '2', '4', '5', '6'])
const allowedPayStatusFilters = new Set(['', 'weixin', 'alipay', 'yue'])
const normalizeOrderStatusFilter = (value: unknown): string => {
  const raw = Array.isArray(value) ? value[0] : value
  const candidate = typeof raw === 'number' ? String(raw) : raw
  return typeof candidate === 'string' && allowedOrderStatusFilters.has(candidate) ? candidate : ''
}
const orderStatusFilter = ref(normalizeOrderStatusFilter(route.query.orderStatus))
const payStatusFilter = ref('')
type StoreOrderSearchParams = Omit<StoreOrderApi.StoreOrderPageReqVO, 'createTime' | 'orderType'> & {
  createTime?: [string, string]
}
const queryParams = reactive<StoreOrderSearchParams>({
  pageNo: 1,
  pageSize: 10,
  orderId: '',
  realName: '',
  userPhone: '',
  createTime: undefined,
  orderStatus: orderStatusFilter.value,
  payStatus: payStatusFilter.value
})
const queryFormRef = ref()

const orderStatusOptions = [
  { label: '全部', value: '' },
  { label: '未支付', value: '0' },
  { label: '待履约', value: '1' },
  { label: '待收货', value: '2' },
  { label: '已完成', value: '4' },
  { label: '退款单', value: '5' },
  { label: '已删除', value: '6' }
] as const

const orderStatusLabels: Record<string, string> = {
  DELETED: '已删除',
  UNPAID: '未支付',
  PAID_UNSHIPPED: '待履约',
  SHIPPED: '待收货',
  TO_REVIEW: '待评价',
  COMPLETED: '已完成',
  REFUNDING: '退款中',
  PARTIAL_REFUNDED: '部分退款',
  REFUNDED: '已退款',
  UNKNOWN: '未知状态'
}

let requestVersion = 0

/** 已支付且未退完的订单可发起退款（部分/全额；水卡单整单退卡，后端分流） */
const canRefund = (row: StoreOrderApi.StoreOrderVO) => {
  if (row.paid !== 1) return false
  const code = statusCodeOf(row)
  return ['PAID_UNSHIPPED', 'SHIPPED', 'TO_REVIEW', 'COMPLETED', 'PARTIAL_REFUNDED'].indexOf(code) >= 0
}
const orderStatusLabel = (row: StoreOrderApi.StoreOrderVO) => orderStatusLabels[statusCodeOf(row)] || '未知状态'
const statusTagType = (row: StoreOrderApi.StoreOrderVO) => {
  const code = statusCodeOf(row)
  if (code === 'COMPLETED' || code === 'REFUNDED') return 'success'
  if (code === 'REFUNDING' || code === 'PAID_UNSHIPPED' || code === 'PARTIAL_REFUNDED') return 'warning'
  if (code === 'UNPAID' || code === 'DELETED') return 'info'
  if (code === 'SHIPPED' || code === 'TO_REVIEW') return 'primary'
  return 'info'
}
const orderTypeLabel = (value?: string | null) => {
  if (value === 'takein') return '店内订单'
  if (value === 'desk' || value === 'takeout') return '历史类型待核对'
  return '类型待确认'
}
const moneyLabel = (value: unknown) => {
  if (typeof value === 'number' && Number.isFinite(value)) return '￥' + value.toFixed(2)
  if (typeof value === 'string' && value.trim() !== '') {
    const parsed = Number(value)
    if (Number.isFinite(parsed)) return '￥' + parsed.toFixed(2)
  }
  return '金额待确认'
}
const formatDateValue = (value: unknown) => {
  if (value == null || value === '') return '时间待确认'
  const date = value instanceof Date ? value : new Date(value as string | number)
  if (Number.isNaN(date.getTime())) return '时间待确认'
  return formatDate(date)
}
const cardPayLabel = (tenths: unknown) => {
  if (typeof tenths !== 'number' || !Number.isSafeInteger(tenths) || tenths < 0) return '水卡用量待确认'
  return (tenths / 10).toFixed(1).replace(/\.0$/, '') + ' 张水卡'
}
const orderAmountLabel = (row: StoreOrderApi.StoreOrderVO) => {
  const settled = row.paid === 1 ? '已支付' : row.paid === 0 ? '待支付' : '支付状态待确认'
  if (row.payAsset === 'DRINK_CARD') return settled + ' · ' + cardPayLabel(row.drinkCardTenthsPayable)
  return settled + ' · ' + moneyLabel(row.payPrice)
}
const paymentMethodLabel = (row: StoreOrderApi.StoreOrderVO) => {
  if (row.paid !== 1) return '商城支付尚未确认'
  if (row.payAsset === 'DRINK_CARD') return '水卡支付'
  if (row.payType === 'yue') return '商城余额支付'
  if (row.payType === 'weixin') return '微信支付'
  if (row.payType === 'alipay') return '支付宝支付'
  return '支付方式待确认'
}

const queryOrderStatus = (value: unknown) => {
  const next = normalizeOrderStatusFilter(value)
  orderStatusFilter.value = next
  queryParams.orderStatus = next
  queryParams.pageNo = 1
  return getList()
}
const queryPayStatus = (value: unknown) => {
  const next = typeof value === 'string' && allowedPayStatusFilters.has(value) ? value : ''
  payStatusFilter.value = next
  queryParams.payStatus = next
  queryParams.pageNo = 1
  return getList()
}

/** 查询列表。较新的筛选/分页请求拥有写入权，失败时清空旧结果。 */
const getList = async () => {
  const currentVersion = ++requestVersion
  const params: StoreOrderApi.StoreOrderPageReqVO = {
    ...queryParams,
    createTime: queryParams.createTime ? [...queryParams.createTime] : undefined
  }
  loading.value = true
  queryError.value = false
  try {
    const data = await StoreOrderApi.getStoreOrderPage(params)
    if (currentVersion !== requestVersion) return
    if (!data || !Array.isArray(data.list) || typeof data.total !== 'number') {
      throw new Error('订单列表响应格式无效')
    }
    list.value = data.list
    total.value = data.total
  } catch {
    if (currentVersion === requestVersion) {
      list.value = []
      total.value = 0
      queryError.value = true
    }
  } finally {
    if (currentVersion === requestVersion) loading.value = false
  }
}

watch(
  () => route.query.orderStatus,
  (value) => {
    const next = normalizeOrderStatusFilter(value)
    if (next === orderStatusFilter.value) return
    orderStatusFilter.value = next
    queryParams.orderStatus = next
    queryParams.pageNo = 1
    void getList()
  }
)

const handleQuery = () => {
  queryParams.pageNo = 1
  return getList()
}
const resetQuery = () => {
  queryFormRef.value?.resetFields()
  return handleQuery()
}

const formRef = ref()
const formRef2 = ref()
const formRef3 = ref()
const formRef4 = ref()
const formRef5 = ref()
const formRef6 = ref()
const formRef7 = ref()
const formPermissions: Record<string, string> = {
  updateOrder: 'order:store-order:update',
  sendInfo: 'order:store-order:update',
  remark: 'order:store-order:update',
  orderDetail: 'order:store-order:query',
  orderRecord: 'order:store-order:query',
  refundOrder: 'order:store-order:refund',
  refundLogs: 'order:store-order:query'
}
const openForm = (type: string, id?: number) => {
  const permission = formPermissions[type]
  if (permission && !checkPermi([permission])) return
  if (type === 'updateOrder') formRef.value.open(type, id)
  else if (type === 'sendInfo') formRef2.value.open(type, id)
  else if (type === 'remark') formRef3.value.open(type, id)
  else if (type === 'orderDetail') formRef4.value.open(type, id)
  else if (type === 'orderRecord') formRef5.value.open(type, id)
  else if (type === 'refundOrder') formRef6.value.open(type, id)
  else if (type === 'refundLogs') formRef7.value.open(id)
}

const handleDelete = async (id: number) => {
  if (!checkPermi(['order:store-order:delete'])) return
  try {
    await message.delConfirm()
    await StoreOrderApi.deleteStoreOrder(id)
    message.success(t('common.delSuccess'))
    await getList()
  } catch {}
}
const handlePay = async (id: number) => {
  if (!checkPermi(['order:store-order:delete'])) return
  try {
    await message.confirm('修改为支付状态')
    await StoreOrderApi.payStoreOrder(id)
    message.success(t('common.updateSuccess'))
    await getList()
  } catch {}
}
const handleTake = async (id: number) => {
  if (!checkPermi(['order:store-order:delete'])) return
  try {
    await message.confirm('确认订单已履约？')
    await StoreOrderApi.takeStoreOrder(id)
    message.success(t('common.updateSuccess'))
    await getList()
  } catch {}
}

onMounted(() => {
  void getList()
})
</script>

<style scoped>
.river-order-workspace {
  display: grid;
  gap: 16px;
  color: var(--el-text-color-primary);
}

.workspace-heading {
  display: flex;
  align-items: end;
  justify-content: space-between;
  gap: 24px;
  padding: 4px 2px 2px;
}

.workspace-eyebrow {
  margin-bottom: 6px;
  color: var(--el-color-primary);
  font-size: 12px;
  font-weight: 700;
  letter-spacing: 0.08em;
}

.workspace-heading h1,
.table-heading h2 {
  margin: 0;
  color: var(--el-text-color-primary);
  font-weight: 700;
}

.workspace-heading h1 {
  font-size: 25px;
  line-height: 1.25;
}

.workspace-heading p,
.table-heading span {
  margin: 7px 0 0;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}

.heading-count {
  display: flex;
  align-items: baseline;
  gap: 8px;
  white-space: nowrap;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}

.heading-count__value {
  color: var(--el-text-color-primary);
  font-size: 22px;
  font-weight: 700;
}

.workspace-panel {
  min-width: 0;
  border: 1px solid var(--el-border-color);
  border-radius: 10px;
}

.filter-block + .filter-block {
  margin-top: 13px;
}

.filter-label {
  margin-bottom: 7px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
  font-weight: 650;
}

.order-type-tabs :deep(.el-tabs__header) {
  margin: 0;
}

.order-type-tabs :deep(.el-tabs__content) {
  display: none;
}

.order-type-tabs :deep(.el-tabs__nav-wrap::after) {
  background-color: var(--el-border-color);
}

.status-options {
  display: flex;
  flex-wrap: wrap;
  gap: 7px;
}

.status-options :deep(.el-radio-button__inner) {
  border: 1px solid var(--el-border-color);
  border-radius: 8px !important;
  box-shadow: none !important;
}

.status-options :deep(.el-radio-button:first-child .el-radio-button__inner),
.status-options :deep(.el-radio-button:last-child .el-radio-button__inner) {
  border-radius: 8px;
}

.search-form {
  margin-top: 17px;
  padding-top: 14px;
  border-top: 1px solid var(--el-border-color);
}

.search-grid {
  display: grid;
  grid-template-columns: repeat(5, minmax(145px, 1fr));
  gap: 0 14px;
}

.search-grid :deep(.el-form-item) {
  margin-bottom: 10px;
}

.search-grid :deep(.el-form-item__label) {
  padding-bottom: 4px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}

.date-range,
.pay-filter :deep(.el-select) {
  width: 100%;
}

.search-actions {
  display: flex;
  justify-content: end;
  gap: 8px;
  padding-top: 2px;
}

.query-error {
  border: 1px solid var(--el-color-danger-light-5);
  border-radius: 10px;
}

.table-panel {
  overflow: hidden;
}

.table-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 12px;
}

.table-heading h2 {
  font-size: 16px;
}

.orders-table {
  width: 100%;
}
.orders-table-scroll { max-width: 100%; overflow-x: auto; }
.order-scroll-hint { display: none; color: var(--el-text-color-secondary); margin: 0 0 12px; font-size: 13px; }

.orders-table :deep(.el-table__header th) {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  font-weight: 650;
}

.orders-table :deep(.el-table__cell) {
  padding: 12px 0;
}

.order-primary,
.action-area {
  display: flex;
  align-items: center;
  gap: 7px;
}

.order-primary {
  align-items: flex-start;
  flex-direction: column;
}

.order-id {
  color: var(--el-text-color-primary);
  font-size: 13px;
  font-weight: 650;
  overflow-wrap: anywhere;
}

.order-secondary,
.info-secondary,
.muted-text {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.6;
}

.order-secondary {
  display: flex;
  flex-wrap: wrap;
  gap: 0 9px;
  margin-top: 5px;
}

.info-primary,
.amount-primary {
  color: var(--el-text-color-primary);
  font-weight: 650;
}

.amount-primary {
  line-height: 1.5;
}

.order-item {
  display: flex;
  align-items: center;
  gap: 9px;
  min-width: 0;
  padding: 4px 0;
}

.order-item__image {
  flex: 0 0 38px;
  width: 38px;
  height: 38px;
  border-radius: 7px;
}

.order-item__detail {
  display: grid;
  min-width: 0;
  gap: 3px;
}

.order-item__name,
.order-item__meta {
  overflow-wrap: anywhere;
  line-height: 1.45;
}

.order-item__name {
  color: var(--el-text-color-primary);
  font-size: 12px;
}

.order-item__meta {
  color: var(--el-text-color-secondary);
  font-size: 11px;
}

.status-tag {
  margin-bottom: 4px;
}

.time-line {
  display: grid;
  gap: 2px;
}

.action-area {
  justify-content: flex-start;
  flex-wrap: wrap;
  row-gap: 3px;
}

.more-action {
  padding-right: 0;
  padding-left: 0;
}

@media (max-width: 1200px) {
  .search-grid {
    grid-template-columns: repeat(3, minmax(150px, 1fr));
  }
}

@media (max-width: 760px) {
  .workspace-heading {
    align-items: flex-start;
  }

  .workspace-heading h1 {
    font-size: 22px;
  }

  .heading-count {
    gap: 4px;
    font-size: 11px;
  }

  .heading-count__value {
    font-size: 18px;
  }

  .search-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 0 10px;
  }

  .search-grid :deep(.el-form-item) {
    min-width: 0;
  }

  .date-range {
    min-width: 0;
  }

  .search-actions {
    justify-content: flex-start;
  }

  .orders-table {
    min-width: 960px;
  }
  .order-scroll-hint { display: block; }
}
</style>
