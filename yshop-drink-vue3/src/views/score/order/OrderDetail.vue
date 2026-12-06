<template>
  <el-drawer v-model="drawer" :title="dialogTitle" size="40%">
    <div>
      <el-descriptions title="收货信息" :column="2">
        <el-descriptions-item label="用户昵称">{{ nickname }}</el-descriptions-item>
        <el-descriptions-item label="收货人">{{ DetailData.customerName }}</el-descriptions-item>
        <el-descriptions-item label="联系电话">{{ DetailData.customerPhone }}</el-descriptions-item>
        <el-descriptions-item label="收货地址">{{ DetailData.customerAddress }}</el-descriptions-item>
      </el-descriptions>
      <el-descriptions title="商品明细" :column="2">
        <el-descriptions-item label="商品图片">
          <el-image style="width: 40px; height: 40px" :src="product?.image" :fit="fit" />
        </el-descriptions-item>
        <el-descriptions-item label="商品名称">{{ product?.title }}</el-descriptions-item>
        <el-descriptions-item label="商品价格">{{ product?.score }}积分</el-descriptions-item>
      </el-descriptions>
      <el-descriptions title="订单信息" :column="2">
        <el-descriptions-item label="订单号">{{ DetailData.orderId }}</el-descriptions-item>
        <el-descriptions-item label="数量">{{ DetailData.number }}</el-descriptions-item>
        <el-descriptions-item label="花费积分">{{ DetailData.totalScore }}</el-descriptions-item>
        <el-descriptions-item label="是否支付">
          <span v-if="DetailData.havePaid === 0" style="color: #f56c6c">否</span>
          <span v-if="DetailData.havePaid === 1" style="color: #409eff">是</span>
        </el-descriptions-item>
        <el-descriptions-item label="是否发货">
          <span v-if="DetailData.haveDelivered === 0" style="color: #f56c6c">否</span>
          <span v-if="DetailData.haveDelivered === 1" style="color: #409eff">是</span>
        </el-descriptions-item>
        <el-descriptions-item label="是否收货">
          <span v-if="DetailData.haveReceived === 0" style="color: #f56c6c">否</span>
          <span v-if="DetailData.haveReceived === 1" style="color: #409eff">是</span>
        </el-descriptions-item>
        <el-descriptions-item label="ip">{{ DetailData.ip }}</el-descriptions-item>
        <el-descriptions-item label="创建时间">{{ formatOrderDate(DetailData.createTime) }}</el-descriptions-item>
      </el-descriptions>
      <el-descriptions title="物流信息" :column="2">
        <el-descriptions-item label="快递公司">{{ DetailData.expressCompany }}</el-descriptions-item>
        <el-descriptions-item label="快递单号">
          {{ DetailData.expressNumber }}
          <el-button
            type="primary"
            :disabled="!DetailData.expressSn || !DetailData.expressNumber"
            @click="getLogistic"
          >
            物流追踪
          </el-button>
        </el-descriptions-item>
      </el-descriptions>
      <el-timeline>
        <el-timeline-item
          v-for="(activity, index) in logisticResult"
          :key="index"
          :timestamp="activity.acceptTime ?? undefined"
        >
          {{ activity.acceptStation }}
        </el-timeline-item>
      </el-timeline>
    </div>
  </el-drawer>
</template>

<script setup lang="ts">
import * as OrderApi from '@/api/score/order'
import * as ProductApi from '@/api/score/product'
import { formatDate } from '@/utils/formatTime'

interface ScoreOrderDetailVO extends Partial<OrderApi.OrderVO> {
  id?: number
  orderId?: string | null
  expressNumber?: string | null
  createTime?: Date | string | null
  scoreProductRespVO?: Partial<ProductApi.ProductVO> | null
  userRespVO?: { nickname?: string | null } | null
}

interface LogisticTraceVO {
  acceptTime?: string | null
  acceptStation?: string | null
}

interface LogisticResponseVO {
  success?: string | null
  reason?: string | null
  traces?: LogisticTraceVO[] | null
}

const { t } = useI18n()
const message = useMessage()
const dialogTitle = ref('')
const drawer = ref(false)
const DetailData = ref<ScoreOrderDetailVO>({})
const nickname = computed(() => DetailData.value.userRespVO?.nickname ?? '')
const product = computed(() => DetailData.value.scoreProductRespVO)
const logisticResult = ref<LogisticTraceVO[]>([])
const fit = 'cover' as const

const formatOrderDate = (value?: Date | string | null) => {
  if (!value) return ''
  const date = value instanceof Date ? value : new Date(value)
  return Number.isNaN(date.getTime()) ? '' : formatDate(date)
}

/** 打开弹窗 */
const open = async (type: string, id?: number) => {
  if (id === undefined) return
  dialogTitle.value = t('action.' + type)
  const data: ScoreOrderDetailVO = await OrderApi.getOrder(id)
  DetailData.value = data ?? {}
  logisticResult.value = []
  drawer.value = true
}

defineExpose({ open })

const getLogistic = async () => {
  const { expressSn, expressNumber } = DetailData.value
  if (!expressSn || !expressNumber) {
    message.error('订单物流信息不完整，无法查询')
    return
  }

  logisticResult.value = []
  const response: LogisticResponseVO = await OrderApi.getLogistic(expressSn, expressNumber)
  if (response.success === 'false') {
    message.error(response.reason || '物流信息查询失败')
    return
  }
  logisticResult.value = response.traces ?? []
}
</script>
