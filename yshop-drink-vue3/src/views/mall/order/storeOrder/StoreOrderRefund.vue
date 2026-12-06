<template>
  <Dialog :title="dialogTitle" v-model="dialogVisible" width="520px">
    <el-form
      ref="formRef"
      :model="formData"
      :rules="formRules"
      label-width="120px"
      v-loading="formLoading"
    >
      <el-form-item label="订单号">
        <el-input disabled v-model="preview.orderId" />
      </el-form-item>
      <el-form-item label="订单实付">
        <span class="money-strong">￥{{ fenToYuan(preview.payPriceFen) }}</span>
        <el-tag v-if="preview.payAsset === 'DRINK_CARD'" type="warning" class="ml-8px">水卡支付 · 整单退卡</el-tag>
      </el-form-item>
      <el-form-item label="已退金额">
        <span>￥{{ fenToYuan(preview.refundedFen) }}</span>
        <span v-if="preview.refundingFen > 0" class="ml-8px text-gray-500">
          （退款中预占 ￥{{ fenToYuan(preview.refundingFen) }}）
        </span>
      </el-form-item>
      <el-form-item label="可退余额">
        <span class="money-strong">￥{{ fenToYuan(preview.refundableFen) }}</span>
      </el-form-item>
      <el-form-item label="退款金额" prop="amountYuan" v-if="preview.payAsset !== 'DRINK_CARD'">
        <el-input v-model="formData.amountYuan" placeholder="本次退款金额（元）" :disabled="submitting">
          <template #append>
            <el-button :disabled="submitting || preview.refundableFen <= 0" @click="fillFull">一键全额</el-button>
          </template>
        </el-input>
        <div class="form-hint">最多两位小数；部分退款不回收优惠券、积分与库存，累计退完才整单回收。</div>
      </el-form-item>
      <el-form-item label="退款原因" prop="refundReason">
        <el-select v-model="formData.refundReason" placeholder="请选择退款原因" :disabled="submitting" style="width: 100%">
          <el-option v-for="item in REASON_OPTIONS" :key="item" :label="item" :value="item" />
        </el-select>
      </el-form-item>
      <el-form-item label="退款备注" prop="refundReasonRemark">
        <el-input v-model="formData.refundReasonRemark" type="textarea" :rows="2" maxlength="255"
          placeholder="选填（如：两杯饮品未出杯）" :disabled="submitting" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button type="primary" :loading="submitting" @click="submitForm">确认退款</el-button>
      <el-button :disabled="submitting" @click="dialogVisible = false">取 消</el-button>
    </template>
  </Dialog>
</template>
<script setup lang="ts">
import * as StoreOrderApi from '@/api/mall/order/storeOrder'

const message = useMessage() // 消息弹窗

const REASON_OPTIONS = ['顾客协商退款', '点错或重复下单', '商品与描述不符', '服务问题补偿', '其他原因']

const dialogVisible = ref(false) // 弹窗的是否展示
const dialogTitle = ref('订单退款')
const formLoading = ref(false)
const submitting = ref(false)
const preview = ref<StoreOrderApi.StoreOrderRefundPreviewVO>({
  id: 0, orderId: '', payPriceFen: 0, payPrice: 0, refundedFen: 0,
  refundingFen: 0, refundableFen: 0,
})
const formData = ref({ amountYuan: '', refundReason: '', refundReasonRemark: '' })
const formRules = reactive({
  amountYuan: [{ required: true, message: '退款金额不能为空', trigger: 'blur' }],
  refundReason: [{ required: true, message: '退款原因不能为空', trigger: 'change' }],
})
const formRef = ref() // 表单 Ref

/** 元 → 分（前端唯一换算点，字符串解析避免浮点误差） */
const yuanToFen = (yuan: string): number | null => {
  const text = String(yuan ?? '').trim()
  if (!/^\d+(\.\d{1,2})?$/.test(text)) return null
  const [whole, fraction = ''] = text.split('.')
  const padded = (fraction + '00').slice(0, 2)
  return Number(whole) * 100 + Number(padded)
}
const fenToYuan = (fen?: number | null): string =>
  ((fen ?? 0) / 100).toFixed(2)

const fillFull = () => {
  formData.value.amountYuan = fenToYuan(preview.value.refundableFen)
}

/** 打开弹窗：type 兼容旧调用（refundOrder=确认退款/发起退款），id=订单主键 */
const open = async (type: string, id?: number) => {
  dialogVisible.value = true
  dialogTitle.value = type === 'refundOrder' ? '订单退款' : '订单退款'
  resetForm()
  if (!id) return
  formLoading.value = true
  try {
    preview.value = await StoreOrderApi.getRefundPreview(id)
  } finally {
    formLoading.value = false
  }
}
defineExpose({ open }) // 提供 open 方法，用于打开弹窗

/** 提交表单 */
const emit = defineEmits(['success'])
const submitForm = async () => {
  if (!formRef.value) return
  const valid = await formRef.value.validate()
  if (!valid) return
  const id = preview.value.id
  const fen = preview.value.payAsset === 'DRINK_CARD' ? preview.value.payPriceFen : yuanToFen(formData.value.amountYuan)
  // 四道校验：非空 / >0 / ≤可退余额 / 最多两位小数（正则在 yuanToFen 内）
  if (fen == null) {
    message.error('退款金额格式无效：非空且最多两位小数')
    return
  }
  if (fen <= 0) {
    message.error('退款金额必须大于 0')
    return
  }
  if (preview.value.payAsset !== 'DRINK_CARD' && fen > preview.value.refundableFen) {
    message.error(`退款金额超过可退余额 ￥${fenToYuan(preview.value.refundableFen)}`)
    return
  }
  if (preview.value.refundableFen <= 0 && preview.value.payAsset !== 'DRINK_CARD') {
    message.error('该订单没有可退余额（可能已退完或存在未决退款）')
    return
  }
  submitting.value = true
  try {
    await StoreOrderApi.applyStoreOrderRefund({
      id, refundAmountFen: fen,
      refundReason: formData.value.refundReason,
      refundReasonRemark: formData.value.refundReasonRemark || undefined,
    })
    message.success('退款已提交，以服务端终态为准')
    dialogVisible.value = false
    emit('success')
  } finally {
    submitting.value = false
  }
}

const resetForm = () => {
  preview.value = { id: 0, orderId: '', payPriceFen: 0, payPrice: 0, refundedFen: 0, refundingFen: 0, refundableFen: 0 }
  formData.value = { amountYuan: '', refundReason: '', refundReasonRemark: '' }
  formRef.value?.resetFields()
}
</script>
<style scoped>
.money-strong {
  font-weight: 600;
}
.form-hint {
  font-size: 12px;
  color: #909399;
  line-height: 1.5;
  margin-top: 4px;
}
</style>
