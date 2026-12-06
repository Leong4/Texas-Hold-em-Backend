<template>
  <Dialog :title="dialogTitle" v-model="dialogVisible" width="50%">
    <el-form
      ref="formRef"
      :model="formData"
      :rules="formRules"
      label-width="150px"
      v-loading="formLoading"
    >
      <el-form-item label="店铺名称" prop="name">
        <el-input v-model="formData.name" placeholder="请输入店铺名称" />
      </el-form-item>
      <el-form-item label="店铺电话" prop="mobile">
        <el-input v-model="formData.mobile" placeholder="请输入店铺电话" />
      </el-form-item>
      <el-form-item label="门店头像" prop="image">
          <Materials
            :model-value="formData.image"
            :num="1"
            type="image"
            @update:model-value="(images: string[]) => (formData.image = images)"
          />
      </el-form-item>
      <el-form-item label="门店组图" prop="images">
        <Materials v-model="formData.images" :num="5" type="image" />
      </el-form-item>
      <el-form-item label="营业开始时间" prop="startTime">
        <el-time-picker v-model="formData.startTime" placeholder="选择营业开始时间" />
      </el-form-item>
      <el-form-item label="营业结束时间" prop="endTime">
        <el-time-picker v-model="formData.endTime" placeholder="选择营业结束时间" />
      </el-form-item>
      <el-form-item label="选择地图定位" prop="addressMap">
        <el-button @click="openForm"  type="primary">点击选择地址获取经纬度</el-button>
      </el-form-item>
      <el-form-item label="地图定位地址" prop="addressMap">
        <el-input v-model="formData.addressMap" placeholder="请输入地图定位地址" />
      </el-form-item>
      <el-form-item label="经度" prop="lng">
        <el-input v-model="formData.lng" placeholder="请输入经度" />
      </el-form-item>
      <el-form-item label="纬度" prop="lat">
        <el-input v-model="formData.lat" placeholder="请输入纬度" />
      </el-form-item>
      <el-form-item label="详细地址" prop="address">
        <el-input v-model="formData.address" placeholder="请输入详细地址" />
      </el-form-item>
      <el-form-item label="公告" prop="notice">
        <el-input type="textarea" rows="5"  v-model="formData.notice" placeholder="请输入公告" />
      </el-form-item>
      <el-form-item label="绑定管理员" prop="adminId" v-if ='isShow'>
        <el-select
          v-model="formData.adminId"
          multiple
          placeholder="选择用户"
        >
          <el-option
            v-for="item in adminUsers"
            :key="item.id"
            :label="item.nickname"
            :value="String(item.id)"
          />
        </el-select>
        <div style="color: red;">绑定管理员用于分店管理</div>
      </el-form-item>
      <el-form-item label="是否营业" prop="status">
        <el-radio-group v-model="formData.status">
          <el-radio :label="1">是</el-radio>
          <el-radio :label="0">否</el-radio>
        </el-radio-group>
      </el-form-item>

      <el-alert
        v-if="formType === 'update' && !formLoading && (!existingDataLoaded || !hasLegacyDeliveryValues(formData))"
        title="无法安全保存门店"
        description="该门店的原有隐藏配置未完整加载。请核对门店原始数据后再保存；系统不会补写默认值。"
        type="warning"
        :closable="false"
        show-icon
      />
    </el-form>
    <template #footer>
      <el-button @click="submitForm" type="primary" :disabled="formLoading">确 定</el-button>
      <el-button @click="dialogVisible = false">取 消</el-button>
    </template>
  </Dialog>
  <MyMap ref="formRef1" @mapConfirm="mapConfirm" />
</template>
<script setup lang="ts">
import * as ShopApi from '@/api/mall/store/shop'
import * as UserApi from '@/api/system/user'
import MyMap from './map.vue'
import { CACHE_KEY, useCache } from '@/hooks/web/useCache'

const { wsCache } = useCache()

const { t } = useI18n() // 国际化
const message = useMessage() // 消息弹窗

const dialogVisible = ref(false) // 弹窗的是否展示
const dialogTitle = ref('') // 弹窗的标题
const formLoading = ref(false) // 表单的加载中：1）修改时的数据加载；2）提交的按钮禁用
const formType = ref('') // 表单的类型：create - 新增；update - 修改
type ShopFormData = Omit<
  ShopApi.ShopVO,
  'id' | 'image' | 'startTime' | 'endTime' | 'balance' | 'createTime' | 'distance' | 'minPrice' | 'deliveryPrice'
> & {
  id: number | undefined
  image: string[]
  startTime: Date | undefined
  endTime: Date | undefined
  distance: number | undefined
  minPrice: number | undefined
  deliveryPrice: number | undefined
}
type ShopLocation = {
  point: { lng: number; lat: number }
  address: string
  province: string
  city: string
  district: string
  addr: string
}
const formData = ref<ShopFormData>({
  id: undefined,
  name: '',
  mobile: '',
  image: [],
  images: [],
  address: '',
  addressMap: '',
  lng: '',
  lat: '',
  distance: undefined,
  minPrice: undefined,
  deliveryPrice: undefined,
  notice: '',
  status: 1,
  adminId: [],
  uniprintId: '',
  startTime: undefined,
  endTime: undefined
})
const formRules = reactive({
  name: [{ required: true, message: '店铺名称不能为空', trigger: 'blur' }],
  mobile: [{ required: true, message: '店铺电话不能为空', trigger: 'blur' }],
  image: [{ required: true, message: '图片不能为空', trigger: 'blur' }],
  images: [{ required: true, message: '多张图片不能为空', trigger: 'blur' }],
  address: [{ required: true, message: '详细地址不能为空', trigger: 'blur' }],
  addressMap: [{ required: true, message: '地图定位地址不能为空', trigger: 'blur' }],
  lng: [{ required: true, message: '经度不能为空', trigger: 'blur' }],
  lat: [{ required: true, message: '纬度不能为空', trigger: 'blur' }],
  notice: [{ required: true, message: '公告不能为空', trigger: 'blur' }],
  status: [{ required: true, message: '是否营业:0=否,1=是不能为空', trigger: 'blur' }],
  adminId: [{ required: true, message: '管理员id不能为空', trigger: 'blur' }],
  startTime: [{ required: true, message: '营业开始时间不能为空', trigger: 'blur' }],
  endTime: [{ required: true, message: '营业结束时间不能为空', trigger: 'blur' }]
})
const formRef = ref() // 表单 Ref
const existingDataLoaded = ref(false)
let openRequestVersion = 0

const hasLegacyDeliveryValues = (
  data: ShopFormData
): data is ShopFormData & { distance: number; minPrice: number; deliveryPrice: number } =>
  [data.distance, data.minPrice, data.deliveryPrice].every(
    (value) => typeof value === 'number' && Number.isFinite(value) && value >= 0
  )

const adminUsers = ref<UserApi.UserVO[]>([])
const isShow = ref(true)

/** 打开弹窗 */
const open = async (type: string, id?: number) => {
  if (type !== 'create' && type !== 'update') return
  const requestVersion = ++openRequestVersion
  const user = wsCache.get(CACHE_KEY.USER)

  if(user.user.shopId > 0) {
    isShow.value = false
  }
  dialogVisible.value = true
  dialogTitle.value = t('action.' + type)
  formType.value = type
  resetForm()
  existingDataLoaded.value = false
  getList()
  // 修改时，设置数据
  if (id) {
    formLoading.value = true
    try {
      const data = await ShopApi.getShop(id)
      if (requestVersion !== openRequestVersion) return
      const { createTime, balance, ...shopData } = data
      void createTime
      void balance
      formData.value = {
        ...shopData,
        image: data.image ? [data.image] : [],
        images: data.images ?? [],
        adminId: data.adminId ?? [],
        startTime: data.startTime ?? undefined,
        endTime: data.endTime ?? undefined
      }
      existingDataLoaded.value = true
    } catch {
      if (requestVersion === openRequestVersion) {
        message.error('门店信息加载失败，当前无法安全保存')
      }
    } finally {
      if (requestVersion === openRequestVersion) formLoading.value = false
    }
  }
}
defineExpose({ open }) // 提供 open 方法，用于打开弹窗

/** 提交表单 */
const emit = defineEmits(['success']) // 定义 success 事件，用于操作成功后的回调
const submitForm = async () => {
  if (formLoading.value) return
  if (formType.value === 'update' && !existingDataLoaded.value) {
    message.warning('门店详情尚未完整加载，当前无法安全保存')
    return
  }
  const currentFormData = formData.value
  if (!hasLegacyDeliveryValues(currentFormData)) {
    message.warning('门店原有隐藏配置不完整，无法安全保存；未提交任何更改')
    return
  }
  // 校验表单
  if (!formRef) return
  const valid = await formRef.value.validate()
  if (!valid) return
  // 提交请求
  formLoading.value = true
  try {
    const { startTime, endTime } = currentFormData
    if (!startTime || !endTime) return
    const { id, image, ...fields } = currentFormData
    if (formType.value === 'create') {
      const data: ShopApi.ShopCreateReqVO = { ...fields, image: image[0] ?? '', startTime, endTime }
      await ShopApi.createShop(data)
      message.success(t('common.createSuccess'))
    } else {
      if (id == null) return
      const data: ShopApi.ShopUpdateReqVO = { ...fields, id, image: image[0] ?? '', startTime, endTime }
      await ShopApi.updateShop(data)
      message.success(t('common.updateSuccess'))
    }
    dialogVisible.value = false
    // 发送操作成功的事件
    emit('success')
  } finally {
    formLoading.value = false
  }
}

const formRef1 = ref() // 表单 Ref
const openForm = () => {
  formRef1.value.open()
}

const mapConfirm = (mapResult: ShopLocation) => {
  formData.value.addressMap = mapResult.address
  formData.value.lng = String(mapResult.point.lng)
  formData.value.lat = String(mapResult.point.lat)
}

const getList = async () => {
  const data = await UserApi.getSimpleUserList()
  adminUsers.value = data.filter((user) => user.id !== 1)
}

/** 重置表单 */
const resetForm = () => {
  formData.value = {
    id: undefined,
    name: '',
    mobile: '',
    image: [],
    images: [],
    address: '',
    addressMap: '',
    lng: '',
    lat: '',
    distance: undefined,
    minPrice: undefined,
    deliveryPrice: undefined,
    notice: '',
    status: 1,
    adminId: [],
    uniprintId: '',
    startTime: undefined,
    endTime: undefined
  }
  formRef.value?.resetFields()
}
</script>
<style scoped>
.map {
  width: 100%;
  height: 300px;
}
</style>
