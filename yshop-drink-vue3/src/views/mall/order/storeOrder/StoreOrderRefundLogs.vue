<template>
  <Dialog title="退款记录" v-model="dialogVisible" width="860px">
    <el-table :data="list" v-loading="loading" empty-text="暂无退款记录">
      <el-table-column label="退款时间" width="160">
        <template #default="{ row }">{{ formatTime(row.createTime) }}</template>
      </el-table-column>
      <el-table-column prop="orderId" label="订单号" width="180" show-overflow-tooltip />
      <el-table-column label="金额" width="90">
        <template #default="{ row }">￥{{ ((row.refundAmountFen ?? 0) / 100).toFixed(2) }}</template>
      </el-table-column>
      <el-table-column label="渠道" width="90">
        <template #default="{ row }">{{ channelLabel(row.channel) }}</template>
      </el-table-column>
      <el-table-column prop="refundReason" label="原因" min-width="110" show-overflow-tooltip />
      <el-table-column prop="refundReasonRemark" label="备注" min-width="110" show-overflow-tooltip />
      <el-table-column prop="operatorName" label="操作人" width="100" />
      <el-table-column prop="outRefundNo" label="退款单号" width="170" show-overflow-tooltip />
      <el-table-column label="状态" width="100">
        <template #default="{ row }">
          <el-tag :type="statusTag(row.status)">{{ statusLabel(row.status) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="resultMsg" label="结果" min-width="120" show-overflow-tooltip />
    </el-table>
    <div class="mt-12px flex items-center gap-12px">
      <el-pagination
        v-model:current-page="pageNo" :page-size="pageSize" :total="total"
        layout="prev, pager, next" @current-change="load"
      />
      <el-button :loading="exporting" :disabled="!total" @click="handleExport">导出 CSV</el-button>
      <span class="text-gray-500">导出含操作人/原因/微信退款单号/结果，不含手机号</span>
    </div>
  </Dialog>
</template>
<script setup lang="ts">
import * as StoreOrderApi from '@/api/mall/order/storeOrder'
import { formatDate } from '@/utils/formatTime'
import download from '@/utils/download'

const message = useMessage()
const dialogVisible = ref(false)
const loading = ref(false)
const exporting = ref(false)
const list = ref<StoreOrderApi.StoreOrderRefundLogVO[]>([])
const pageNo = ref(1)
const pageSize = 10
const total = ref(0)
const filterOrderIdPk = ref<number | undefined>(undefined)

const channelLabel = (value: string) =>
  ({ WECHAT_V3: '微信', DRINK_CARD: '水卡', YUE: '余额' })[value] || value
const statusLabel = (value: string) =>
  ({ SUBMITTED: '处理中', SUCCEEDED: '已退款', FAILED: '已失败', MANUAL_REVIEW_REQUIRED: '人工复核' })[value] || value
const statusTag = (value: string): 'success' | 'danger' | 'warning' | 'info' =>
  value === 'SUCCEEDED' ? 'success' : value === 'FAILED' ? 'danger'
    : value === 'MANUAL_REVIEW_REQUIRED' ? 'warning' : 'info'
const formatTime = (value?: string | null) => (value ? formatDate(new Date(value)) : '—')

const load = async () => {
  loading.value = true
  try {
    const data = await StoreOrderApi.getRefundLogPage({
      pageNo: pageNo.value, pageSize, id: filterOrderIdPk.value,
    })
    list.value = (data?.list ?? []) as StoreOrderApi.StoreOrderRefundLogVO[]
    total.value = data?.total ?? 0
  } finally {
    loading.value = false
  }
}

const handleExport = async () => {
  exporting.value = true
  try {
    const blob = await StoreOrderApi.exportRefundLogs()
    download.blob(blob, '退款记录.csv')
  } catch {
    message.error('导出失败，请重试')
  } finally {
    exporting.value = false
  }
}

/** open(orderIdPk?)：不传=全部退款记录；传=单个订单 */
const open = async (id?: number) => {
  dialogVisible.value = true
  filterOrderIdPk.value = id
  pageNo.value = 1
  await load()
}
defineExpose({ open })
</script>
