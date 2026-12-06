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
        <el-input v-model="formData.orderId" disabled class="input-width" />
      </el-form-item>
      <el-form-item label="快递公司" prop="deliverySn">
          <el-select v-model="formData.deliverySn" placeholder="选择快递公司" @change="selectExpress" >
            <el-option label="选择快递公司" value="" />
            <el-option
              v-for="item in express"
              :key="item.code"
              :label="item.name"
              :value="item.code"
            />
          </el-select>
      </el-form-item>
      <el-form-item label="快递单号" prop="deliveryId">
        <el-input v-model="formData.deliveryId" placeholder="请输入快递单号" class="input-width" />
      </el-form-item>
     
    </el-form>
    <template #footer>
      <el-button @click="submitForm" type="primary" :disabled="formLoading">确 定</el-button>
      <el-button @click="dialogVisible = false">取 消</el-button>
    </template>
  </Dialog>
</template>
<script setup lang="ts">
import * as ExpressApi from '@/api/express'
import * as StoreOrderApi from '@/api/mall/order/storeOrder'

const { t } = useI18n() // 国际化
const message = useMessage() // 消息弹窗

const dialogVisible = ref(false) // 弹窗的是否展示
const dialogTitle = ref('') // 弹窗的标题
const formLoading = ref(false) // 表单的加载中：1）修改时的数据加载；2）提交的按钮禁用
const formType = ref('') // 表单的类型：create - 新增；update - 修改
type StoreOrderDeliveryForm = Partial<StoreOrderApi.StoreOrderVO>
const formData = ref<StoreOrderDeliveryForm>({ orderType: 'send' })
const formRules = reactive({
  deliverySn: [{ required: true, message: '快递公司不能为空', trigger: 'change' }],
  deliveryId: [{ required: true, message: '快递单号不能为空', trigger: 'blur' }]
})
const formRef = ref() // 表单 Ref

const express = ref<ExpressApi.ExpressVO[]>([])

/** 打开弹窗 */
const open = async (type: string, id?: number) => {
  if (id == null) return
  dialogVisible.value = true
  dialogTitle.value = t('action.' + type)
  formType.value = type
  resetForm()
  formLoading.value = true
  try {
    const [expressList, order] = await Promise.all([
      ExpressApi.getExpressList(),
      StoreOrderApi.getStoreOrder(id)
    ])
    express.value = expressList
    formData.value = order
  } finally {
    formLoading.value = false
  }
}
defineExpose({ open }) // 提供 open 方法，用于打开弹窗

/** 提交表单 */
const emit = defineEmits(['success']) // 定义 success 事件，用于操作成功后的回调
const submitForm = async () => {
  // 校验表单
  if (!formRef) return
  const valid = await formRef.value.validate()
  if (!valid) return
  // 提交请求
  formLoading.value = true
  try {
    const { id, orderId, uid, deliverySn, deliveryName, deliveryId } = formData.value
    if (id == null || orderId == null || uid == null || !deliverySn || !deliveryId || !deliveryName) return
    const data: StoreOrderApi.StoreOrderUpdateReqVO = {
      id,
      orderId,
      uid,
      updateType: formType.value,
      deliverySn,
      deliveryName,
      deliveryId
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

const selectExpress = (val: string) => {
  const selected = express.value.find((item) => item.code === val)
  formData.value.deliveryName = selected?.name
}


/** 重置表单 */
const resetForm = () => {
  formData.value = { orderType: 'send' }
  formRef.value?.resetFields()
}
</script>
<style scoped>
.input-width {
    width: 50%;
  }
</style>
