<template>
  <Dialog :title="dialogTitle" v-model="dialogVisible">
    <el-form
      ref="formRef"
      :model="formData"
      :rules="formRules"
      label-width="120px"
      v-loading="formLoading"
    >
      <el-form-item label="订单号" prop="orderId">
        <el-input disabled v-model="formData.orderId" placeholder="请输入订单号" />
      </el-form-item>
      <el-form-item label="订单总价" prop="totalPrice">
        <el-input disabled v-model="formData.totalPrice" placeholder="请输入订单总价" />
      </el-form-item>
      <el-form-item label="实际支付金额" prop="payPrice">
        <el-input v-model="formData.payPrice" placeholder="请输入实际支付金额" />
      </el-form-item>
      <el-form-item label="赠送积分" prop="gainIntegral">
        <el-input v-model="formData.gainIntegral" placeholder="请输入赠送积分" />
      </el-form-item>
     
    </el-form>
    <template #footer>
      <el-button @click="submitForm" type="primary" :disabled="formLoading">确 定</el-button>
      <el-button @click="dialogVisible = false">取 消</el-button>
    </template>
  </Dialog>
</template>
<script setup lang="ts">
import * as StoreOrderApi from '@/api/mall/order/storeOrder'

const { t } = useI18n() // 国际化
const message = useMessage() // 消息弹窗

const dialogVisible = ref(false) // 弹窗的是否展示
const dialogTitle = ref('') // 弹窗的标题
const formLoading = ref(false) // 表单的加载中：1）修改时的数据加载；2）提交的按钮禁用
const formType = ref('') // 表单的类型：create - 新增；update - 修改
type StoreOrderFormData = Omit<Partial<StoreOrderApi.StoreOrderVO>, 'payPrice' | 'gainIntegral'> & {
  payPrice?: number | string | null
  gainIntegral?: number | string | null
}
const formData = ref<StoreOrderFormData>({})
const formRules = reactive({
  totalPrice: [{ required: true, message: '订单总价不能为空', trigger: 'blur' }],
  payPrice: [{ required: true, message: '实际支付金额不能为空', trigger: 'blur' }],
  gainIntegral: [{ required: true, message: '消费赚取积分不能为空', trigger: 'blur' }]
})
const formRef = ref() // 表单 Ref

/** 打开弹窗 */
const open = async (type: string, id?: number) => {
  dialogVisible.value = true
  dialogTitle.value = t('action.' + type)
  formType.value = type
  resetForm()
  // 修改时，设置数据
  if (id) {
    formLoading.value = true
    try {
      formData.value = await StoreOrderApi.getStoreOrder(id)
    } finally {
      formLoading.value = false
    }
  }
}
defineExpose({ open }) // 提供 open 方法，用于打开弹窗

/** 提交表单 */
const emit = defineEmits(['success']) // 定义 success 事件，用于操作成功后的回调
const submitForm = async () => {
  // 校验表单
  if (!formRef.value) return
  const valid = await formRef.value.validate()
  if (!valid) return
  // 提交请求
  formLoading.value = true
  try {
    const { id, orderId, uid, payPrice, gainIntegral } = formData.value
    if (id == null || orderId == null || uid == null) {
      message.error('订单信息不完整，请重新打开后重试')
      return
    }
    if (payPrice == null || payPrice === '' || gainIntegral == null || gainIntegral === '') {
      message.error('实际支付金额和赠送积分不能为空')
      return
    }
    const normalizedPayPrice = Number(payPrice)
    const normalizedGainIntegral = Number(gainIntegral)
    if (!Number.isFinite(normalizedPayPrice) || !Number.isFinite(normalizedGainIntegral)) {
      message.error('实际支付金额或赠送积分格式无效')
      return
    }
    const data: StoreOrderApi.StoreOrderUpdateReqVO = {
      id,
      orderId,
      uid,
      payPrice: normalizedPayPrice,
      gainIntegral: normalizedGainIntegral,
      updateType: 'updateOrder'
    }
    await StoreOrderApi.updateStoreOrder(data)
    message.success(t('common.updateSuccess'))
    dialogVisible.value = false
    // 发送操作成功的事件
    emit('success')
  } finally {
    formLoading.value = false
  }
}

/** 重置表单 */
const resetForm = () => {
  formData.value = {}
  formRef.value?.resetFields()
}
</script>
