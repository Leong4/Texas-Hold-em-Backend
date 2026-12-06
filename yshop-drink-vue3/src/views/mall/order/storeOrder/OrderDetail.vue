<template>
  <el-drawer v-model="drawer" :title="dialogTitle" size="40%">
    <div>
      <el-descriptions title="商品明细" :column="1">
        <el-descriptions-item label="商品">
          <table width="100%">
            <tr style="font-weight: bold; height: 50px">
              <td>图片</td>
              <td>名称</td>
              <td>价格</td>
              <td>数量</td>
            </tr>
            <tr v-for="(val, i) in product" :key="i">
              <td><el-image style="width: 40px; height: 40px" :src="val.image ?? undefined" :fit="fit" /></td>
              <td>{{ val.title }}</td>
              <td>{{ '￥' + val.price }}</td>
              <td>{{ ' x ' + val.number }}</td>
            </tr>
          </table>
        </el-descriptions-item>
      </el-descriptions>
      <el-descriptions title="订单信息" :column="2">
        <template #title>
          订单信息
          <el-tag type="danger">{{ orderTypeLabel(DetailData.orderType) }}</el-tag>
        </template>
        <el-descriptions-item label="门店">{{ DetailData.shopName }}</el-descriptions-item>
        <el-descriptions-item label="订单号">{{ DetailData.orderId }}</el-descriptions-item>
        <el-descriptions-item label="订单状态">{{ DetailData.statusStr }}</el-descriptions-item>
        <el-descriptions-item label="商品总数">{{ DetailData.totalNum }}</el-descriptions-item>
        <el-descriptions-item label="商品总价">{{ DetailData.totalPrice }}</el-descriptions-item>
        <el-descriptions-item label="优惠券金额">{{ DetailData.couponPrice }}</el-descriptions-item>
        <el-descriptions-item label="积分抵扣">{{ DetailData.useIntegral }}</el-descriptions-item>
        <el-descriptions-item v-if="DetailData.payAsset === 'DRINK_CARD'" label="水卡扣款">
          {{ waterCardQuantity }}
        </el-descriptions-item>
        <el-descriptions-item v-else label="订单金额">{{ DetailData.payPrice }}</el-descriptions-item>
        <el-descriptions-item label="赠送积分">{{ DetailData.gainIntegral }}</el-descriptions-item>
        <el-descriptions-item label="创建时间">{{ formatOrderDate(DetailData.createTime) }}</el-descriptions-item>
        <el-descriptions-item label="支付时间">{{ formatOrderDate(DetailData.payTime) }}</el-descriptions-item>
        <el-descriptions-item label="支付方式">
          <span v-if="DetailData.payAsset === 'DRINK_CARD'">水卡支付</span>
          <span v-else-if="DetailData.paid === 1">
            <span v-if="DetailData.payType === 'yue'">商城余额支付</span>
            <span v-if="DetailData.payType === 'weixin'">微信支付</span>
            <span v-if="DetailData.payType === 'alipay'">支付宝支付</span>
            <span v-if="DetailData.payType === 'cash'">现金支付</span>
          </span>
          <span v-else>--</span>
        </el-descriptions-item>
        <el-descriptions-item label="订单备注">{{ DetailData.mark }}</el-descriptions-item>
      </el-descriptions>
    </div>
  </el-drawer>
</template>

<script setup lang="ts">
import * as StoreOrderApi from '@/api/mall/order/storeOrder'
import { formatDate } from '@/utils/formatTime'

interface StoreOrderCartInfoVO {
  id?: number | null
  oid?: number | null
  orderId?: string | null
  cartId?: number | null
  productId?: number | null
  cartInfo?: string | null
  unique?: string | null
  isAfterSales?: number | null
  title?: string | null
  image?: string | null
  number?: number | null
  spec?: string | null
  price?: number | null
}

interface StoreOrderDetailVO
  extends Omit<
    Partial<StoreOrderApi.StoreOrderVO>,
    'payTime' | 'numberId' | 'deskNumber' | 'deskPeople'
  > {
  orderType?: string | null
  shopName?: string | null
  statusStr?: string | null
  createTime?: Date | string | null
  payTime?: Date | string | null
  storeOrderCartInfoDOList?: StoreOrderCartInfoVO[] | null
}

const { t } = useI18n()
const dialogTitle = ref('')
const drawer = ref(false)
const DetailData = ref<StoreOrderDetailVO>({})
const product = computed(() => DetailData.value.storeOrderCartInfoDOList ?? [])
const waterCardQuantity = computed(() => {
  const tenths = DetailData.value.drinkCardTenthsPayable
  if (typeof tenths !== 'number' || !Number.isInteger(tenths) || tenths < 0) return '待核对'
  const quantity = tenths / 10
  return `${Number.isInteger(quantity) ? quantity.toFixed(0) : quantity.toFixed(1)} 张`
})
const fit = 'cover' as const

const orderTypeLabel = (orderType?: string | null) => {
  if (orderType === 'takein') return '店内订单'
  if (orderType === 'desk' || orderType === 'takeout') return '历史类型待核对'
  return '订单类型待确认'
}

const formatOrderDate = (value?: Date | string | null) => {
  if (!value) return ''
  const date = value instanceof Date ? value : new Date(value)
  return Number.isNaN(date.getTime()) ? '' : formatDate(date)
}

/** 打开弹窗 */
const open = async (type: string, id?: number) => {
  if (id === undefined) return
  dialogTitle.value = t('action.' + type)
  const detail: StoreOrderDetailVO = await StoreOrderApi.getStoreOrder(id)
  DetailData.value = {
    ...detail,
    storeOrderCartInfoDOList: detail?.storeOrderCartInfoDOList ?? []
  }
  drawer.value = true
}

defineExpose({ open })
</script>
