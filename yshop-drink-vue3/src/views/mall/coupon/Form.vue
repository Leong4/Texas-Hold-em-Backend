<template>
  <Dialog :title="dialogTitle" v-model="dialogVisible">
    <el-form
      ref="formRef"
      :model="formData"
      :rules="formRules"
      label-width="120px"
      v-loading="formLoading"
    >
      <el-form-item label="本店" prop="shopId"><span>{{ selectedShop?.name || '管理范围待配置' }}</span></el-form-item>
      <el-alert v-if="!validMallShop" title="本店商城映射尚未就绪，暂不能保存；请先完成管理范围配置与新接口启用。" type="warning" :closable="false" />
      <el-form-item label="适用业务" prop="type">
        <span v-if="formData.type === 2">历史范围未启用（仅保留数据）</span><span v-else>店内消费</span>
      </el-form-item>
      <el-alert v-if="formData.type === 2" title="这张旧券属于未启用的业务范围，当前禁止编辑或重新发行。需要启用时请先由店主确认。" type="warning" :closable="false" />
      <el-alert v-if="formData.score != null && formData.score !== 0" title="这张券的旧积分兑换能力暂未启用，不能编辑或重新发行；历史配置保留。" type="warning" :closable="false" />
      <el-form-item label="兑换码" prop="exchangeCode">
        <el-input v-model="formData.exchangeCode" placeholder="请输入兑换码" />
      </el-form-item>
      <el-form-item label="图片" prop="image">
          <Materials
            :model-value="formData.image"
            :num="1"
            type="image"
            @update:model-value="(images: string[]) => (formData.image = images)"
          />
      </el-form-item>
      <el-form-item label="优惠券名称" prop="title">
        <el-input v-model="formData.title" placeholder="请输入优惠券名称" />
      </el-form-item>
      <!-- 内测 #009：门槛/面额仅满减券适用；折扣券置灰并清空（提交存 0，列表不显示空金额） -->
      <el-form-item label="消费多少可用" prop="least">
        <el-input-number :model-value="formData.least ?? undefined" :min="0" controls-position="right"
          :disabled="formData.discountType === 1" @update:model-value="value => formData.least = (value as number | undefined) ?? null" />
        <small v-if="formData.discountType === 1" class="coupon-hint">折扣券无需门槛与面额</small>
      </el-form-item>
      <el-form-item label="优惠券金额" prop="value">
        <el-input-number :model-value="formData.value ?? undefined" :min="0" controls-position="right"
          :disabled="formData.discountType === 1" @update:model-value="value => formData.value = (value as number | undefined) ?? null" />
        <small v-if="formData.discountType === 1" class="coupon-hint">折扣券按折扣率计算优惠</small>
      </el-form-item>
      <!-- 优惠方式：满减为默认（现有字段不动），折扣需填折扣率与单笔封顶额 -->
      <el-form-item label="优惠方式" prop="discountType">
        <el-radio-group v-model="formData.discountType">
          <el-radio :label="0">满减</el-radio>
          <el-radio :label="1">折扣</el-radio>
        </el-radio-group>
      </el-form-item>
      <template v-if="formData.discountType === 1">
        <el-form-item label="折扣率" prop="discountPercent">
          <el-input-number v-model="formData.discountPercent" :min="1" :max="99" controls-position="right" placeholder="50=半价" />
        </el-form-item>
        <el-form-item label="单笔封顶额(元)" prop="maxDiscountYuan">
          <el-input-number v-model="formData.maxDiscountYuan" :min="0" controls-position="right" placeholder="0=不封顶" />
        </el-form-item>
      </template>
      <!-- 适用范围：整单为默认；指定商品时用商品多选器（1-50 个，可删、去重） -->
      <el-form-item label="适用范围" prop="scopeType">
        <el-radio-group v-model="formData.scopeType">
          <el-radio :label="0">整单</el-radio>
          <el-radio :label="1">指定商品</el-radio>
        </el-radio-group>
      </el-form-item>
      <el-form-item v-if="formData.scopeType === 1" label="指定商品" prop="scopeProducts">
        <ProductPicker
          v-model="formData.scopeProducts"
          :mall-shop-id="selectedShop?.mallShopId ?? undefined"
          :disabled="formLoading"
        />
      </el-form-item>
      <!-- 内测 #007：券有效期（领取后可用期间），到期日含至当日 23:59:59 北京时间 -->
      <el-form-item label="有效期开始" prop="startTime">
        <el-date-picker :model-value="formData.startTime ?? undefined" type="date" value-format="x" placeholder="选择开始日期" @update:model-value="value => formData.startTime = (value as string | number | undefined) ?? ''" />
        <small class="coupon-hint">自当日北京时间 00:00 起生效</small>
      </el-form-item>
      <el-form-item label="有效期结束" prop="endTime">
        <el-date-picker :model-value="formData.endTime ?? undefined" type="date" value-format="x" placeholder="选择结束日期"
          :disabled="formData.validityLongTerm" @update:model-value="value => formData.endTime = (value as string | number | undefined) ?? null" />
        <el-checkbox v-model="formData.validityLongTerm" class="coupon-hint">长期有效</el-checkbox>
        <small class="coupon-hint">到期日含至当日 23:59:59（北京时间）；勾选长期有效后结束日期可不填</small>
      </el-form-item>
      <!-- 内测 #007：发行/投放期独立于券有效期；留空 = 不限（长期可领） -->
      <el-form-item label="投放期开始" prop="grantStartTime">
        <el-date-picker :model-value="formData.grantStartTime ?? undefined" type="date" value-format="x" placeholder="可领取开始日期（选填）"
          :disabled="formData.grantLongTerm" @update:model-value="value => formData.grantStartTime = (value as string | number | undefined) ?? null" />
      </el-form-item>
      <el-form-item label="投放期结束" prop="grantEndTime">
        <el-date-picker :model-value="formData.grantEndTime ?? undefined" type="date" value-format="x" placeholder="可领取结束日期（选填）"
          :disabled="formData.grantLongTerm" @update:model-value="value => formData.grantEndTime = (value as string | number | undefined) ?? null" />
        <el-checkbox v-model="formData.grantLongTerm" class="coupon-hint">长期可领</el-checkbox>
        <small class="coupon-hint">投放期框定领取窗口；两组日期留空或勾选长期 = 不限</small>
      </el-form-item>
      <el-form-item label="发行数量" prop="distribute">
        <el-input-number v-model="formData.distribute" :min="0" controls-position="right" />
        <small class="coupon-hint">0 = 不限量</small>
      </el-form-item>
      <el-form-item label="限领数量" prop="limit">
        <el-input-number v-model="formData.limit" :min="0" controls-position="right" />
      </el-form-item>
      <el-form-item label="使用说明" prop="instructions">
        <el-input type="textarea" rows="5" v-model="formData.instructions" placeholder="选填" />
      </el-form-item>
      <el-form-item label="是否上架" prop="isSwitch">
        <el-radio-group v-model="formData.isSwitch">
          <el-radio :label="1">是</el-radio>
          <el-radio :label="0">否</el-radio>
        </el-radio-group>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="submitForm" type="primary" :disabled="formLoading || formData.type === 2 || !validMallShop || (formData.score != null && formData.score !== 0)">确 定</el-button>
      <el-button @click="dialogVisible = false">取 消</el-button>
    </template>
  </Dialog>
</template>
<script setup lang="ts">
import * as Api from '@/api/mall/coupon/'
import { MAX_SCOPE_PRODUCT_COUNT, type CouponScopeProduct } from '@/api/mall/coupon/'
import * as ProductApi from '@/api/mall/product/product'
import ProductPicker from './ProductPicker.vue'
import { useBarContext } from '@/views/bar/useBarContext'
import { hasSingleShop } from '@/layout/console/singleShop'
const {selectedShop,shops,shopId,loading:scopeLoading,error:scopeError,loadContext}=useBarContext()
const validMallShop=computed(()=>!scopeLoading.value&&!scopeError.value&&hasSingleShop(shops.value,shopId.value)&&Number.isSafeInteger(selectedShop.value?.mallShopId)&&Number(selectedShop.value?.mallShopId)>0)

const { t } = useI18n() // 国际化
const message = useMessage() // 消息弹窗

let openVersion = 0
onBeforeUnmount(() => {openVersion++})
const dialogVisible = ref(false) // 弹窗的是否展示
const dialogTitle = ref('') // 弹窗的标题
const formLoading = ref(false) // 表单的加载中：1）修改时的数据加载；2）提交的按钮禁用
const formType = ref('') // 表单的类型：create - 新增；update - 修改
type CouponFormData = Omit<Api.VO, 'id' | 'image' | 'shopId' | 'discountType' | 'discountPercent' | 'maxDiscountFen' | 'scopeType' | 'scopeProductIds' | 'least' | 'value' | 'endTime' | 'startTime'> & {
  id: number | undefined
  image: string[]
  shopId: string
  startTime: number | string
  /** 内测 #007：null=券有效期长期有效 */
  endTime: number | string | null
  grantStartTime: number | string | null
  grantEndTime: number | string | null
  /** 内测 #009：门槛/面额仅满减券适用 */
  least: number | null
  value: number | null
  /** 内测 #007：券有效期长期有效勾选 */
  validityLongTerm: boolean
  /** 内测 #007：投放期长期可领勾选 */
  grantLongTerm: boolean
  /** 优惠方式:0=满减,1=折扣 */
  discountType: number
  /** 折扣率 1-99；空=未填写 */
  discountPercent: number | undefined
  /** 单笔封顶额（元），0=不封顶；提交时换算为分 */
  maxDiscountYuan: number
  /** 适用范围:0=整单,1=指定商品 */
  scopeType: number
  /** 已选指定商品（id+名称），提交时换算为 id 数组 */
  scopeProducts: CouponScopeProduct[]
}
const defaultFormData = (): CouponFormData => ({
  id: undefined,
  shopId: '',
  shopName: '',
  title: '',
  isSwitch: 1,
  least: 0,
  value: 0,
  startTime: '',
  endTime: '',
  grantStartTime: null,
  grantEndTime: null,
  validityLongTerm: false,
  grantLongTerm: false,
  weigh: 0,
  type: 0,
  exchangeCode: '',
  receive: 0,
  distribute: 0,
  score: 0,
  instructions: '',
  image: [],
  limit: 1,
  discountType: 0,
  discountPercent: undefined,
  maxDiscountYuan: 0,
  scopeType: 0,
  scopeProducts: []
})
const formData = ref<CouponFormData>(defaultFormData())
const formRules = reactive({
  shopId: [{ required: true, message: '店铺id,0表示通用不能为空', trigger: 'blur' }],
  title: [{ required: true, message: '优惠券名称不能为空', trigger: 'blur' }],
  // 内测 #009：门槛/面额仅满减券必填（提交时按优惠方式校验）
  startTime: [{ required: true, message: '开始时间不能为空', trigger: 'blur' }],
  // 内测 #007：结束时间勾选长期有效后非必填
  type: [{ required: true, message: '可用类型不能为空', trigger: 'blur' }],
  distribute: [{ required: true, message: '发行数量不能为空', trigger: 'blur' }],
  limit: [{ required: true, message: '限领数量不能为空', trigger: 'blur' }],
  // 内测 #008：使用说明改选填
  endTime: [{
    validator: (_rule, _value, callback) => {
      if (formData.value.validityLongTerm || formData.value.endTime) return callback()
      callback(new Error('结束时间不能为空（或勾选长期有效）'))
    },
    trigger: 'blur'
  }],
  // 折扣字段校验与后端一致：仅在折扣券时生效（1-99 整数；封顶额>=0）
  discountPercent: [{
    validator: (_rule, value, callback) => {
      if (formData.value.discountType !== 1) return callback()
      if (!Number.isSafeInteger(value) || value < 1 || value > 99) return callback(new Error('折扣率需为 1-99 的整数（50=半价）'))
      callback()
    },
    trigger: 'blur'
  }],
  maxDiscountYuan: [{
    validator: (_rule, value, callback) => {
      if (formData.value.discountType !== 1) return callback()
      if (value == null || !Number.isFinite(value) || value < 0) return callback(new Error('封顶额需不小于 0（0=不封顶）'))
      callback()
    },
    trigger: 'blur'
  }],
  // 指定商品范围校验与后端一致：仅在选择指定商品时生效（1-50 个，按 id 去重）
  scopeProducts: [{
    validator: (_rule, _value, callback) => {
      if (formData.value.scopeType !== 1) return callback()
      const ids = new Set(formData.value.scopeProducts.map(product => product.id))
      if (ids.size < 1 || ids.size > MAX_SCOPE_PRODUCT_COUNT) return callback(new Error('指定商品需选择 1-50 个商品'))
      callback()
    },
    trigger: 'change'
  }]
})
const formRef = ref() // 表单 Ref
// 内测 #009：切到折扣方式时清空门槛/面额（折扣券不适用，提交存 0）
watch(() => formData.value.discountType, (mode) => {
  if (mode === 1) { formData.value.least = null; formData.value.value = null }
})

/** 折扣率是否合法（1-99 整数），回显时过滤旧数据 */
const isValidPercent = (value: unknown): value is number =>
  Number.isSafeInteger(value) && (value as number) >= 1 && (value as number) <= 99

/** 回显折扣/范围字段：旧券无这些字段时保持满减+整单默认值；指定商品回显名称（失败时保留占位名） */
const restoreDiscountFields = async (data: Api.VO, token: number) => {
  formData.value.discountType = data.discountType === 1 ? 1 : 0
  formData.value.discountPercent = formData.value.discountType === 1 && isValidPercent(data.discountPercent) ? data.discountPercent : undefined
  formData.value.maxDiscountYuan = formData.value.discountType === 1 && Number.isSafeInteger(data.maxDiscountFen) && (data.maxDiscountFen ?? 0) > 0
    ? Number(((data.maxDiscountFen as number) / 100).toFixed(2))
    : 0
  formData.value.scopeType = data.scopeType === 1 ? 1 : 0
  const scopeIds = Array.isArray(data.scopeProductIds) ? data.scopeProductIds.filter(id => Number.isSafeInteger(id) && id > 0) : []
  formData.value.scopeProducts = scopeIds.map(id => ({ id, storeName: `商品ID ${id}` }))
  if (!scopeIds.length) return
  try {
    const products: ProductApi.StoreProductVO[] = await ProductApi.getStoreProductList(scopeIds)
    if (token !== openVersion) return
    const nameById = new Map(products.filter(product => product && Number.isSafeInteger(product.id)).map(product => [product.id, product.storeName]))
    formData.value.scopeProducts = scopeIds.map(id => ({ id, storeName: nameById.get(id) || `商品ID ${id}` }))
  } catch { /* 名称解析失败时保留占位名，不影响编辑保存 */ }
}

/** 打开弹窗 */
const open = async (type: string, id?: number) => {
  const token=++openVersion
  dialogVisible.value = true
  dialogTitle.value = t('action.' + type)
  formType.value = type
  resetForm()
  await loadContext()
  if(token!==openVersion) return
  if(type==='create'&&validMallShop.value){ formData.value.shopId=String(selectedShop.value!.mallShopId);formData.value.shopName=selectedShop.value!.name }
  // 修改时，设置数据
  if (id) {
    formLoading.value = true
    try {
      const data = await Api.getCoupon(id)
      if(token!==openVersion) return
      formData.value = { ...data, shopId: data.shopId, image: data.image ? [data.image] : [] }
      // 内测 #007：长期有效回显（endTime/grantEnd 为 null 即长期）
      formData.value.validityLongTerm = data.endTime == null
      formData.value.grantLongTerm = data.grantEndTime == null && data.grantStartTime == null
      formData.value.grantStartTime = (data.grantStartTime ?? null) as number | string | null
      formData.value.grantEndTime = (data.grantEndTime ?? null) as number | string | null
      await restoreDiscountFields(data, token)
    } finally {
      if(token===openVersion) formLoading.value = false
    }
  }
}
defineExpose({ open }) // 提供 open 方法，用于打开弹窗

/** 提交表单 */
const emit = defineEmits(['success']) // 定义 success 事件，用于操作成功后的回调
// 折扣/范围新字段：仅在用户显式选择折扣或指定商品时携带，满减+整单保持旧行为（不携带任何新字段）
const buildDiscountFields = () => {
  const extra: Pick<Api.VO, 'discountType' | 'discountPercent' | 'maxDiscountFen' | 'scopeType' | 'scopeProductIds'> = {}
  if (formData.value.discountType === 1) {
    extra.discountType = 1
    extra.discountPercent = formData.value.discountPercent
    extra.maxDiscountFen = Math.round((formData.value.maxDiscountYuan || 0) * 100)
  }
  if (formData.value.scopeType === 1) {
    extra.scopeType = 1
    extra.scopeProductIds = formData.value.scopeProducts.map(product => product.id)
  }
  return extra
}
const submitForm = async () => {
  if(formData.value.score != null && formData.value.score !== 0){message.warning('积分兑换能力暂未启用，不能保存或重新发行此券。');return}
  if(!validMallShop.value||formData.value.shopId!==String(selectedShop.value?.mallShopId)){message.warning('优惠券门店与本店授权范围不一致，不能保存。');return}
  if (![0,1].includes(formData.value.type)) { message.warning('此券的历史业务范围未启用，不能保存。'); return }
  if (formData.value.discountType === 1 && !isValidPercent(formData.value.discountPercent)) { message.warning('折扣券折扣率需为 1-99 的整数（50=半价）。'); return }
  // 内测 #009：满减券必须填写门槛与面额；折扣券置灰字段按 0 提交
  if (formData.value.discountType === 0) {
    if (formData.value.least == null || formData.value.least < 0) { message.warning('满减券需填写消费多少可用。'); return }
    if (formData.value.value == null || formData.value.value < 0) { message.warning('满减券需填写优惠券金额。'); return }
  } else {
    formData.value.least = 0
    formData.value.value = 0
  }
  // 内测 #007：到期日含至当日 23:59:59（北京时间）；勾选长期后结束时间置 null
  const endOfDayMs = (value: number | string | null | undefined): number | null => {
    if (value == null || value === '') return null
    const dayStart = Number(value)
    if (!Number.isSafeInteger(dayStart)) return null
    return dayStart + 86399999
  }
  if (formData.value.scopeType === 1) {
    const ids = new Set(formData.value.scopeProducts.map(product => product.id))
    if (ids.size < 1 || ids.size > MAX_SCOPE_PRODUCT_COUNT) { message.warning('指定商品范围需选择 1-50 个商品。'); return }
  }
  // 校验表单
  if (!formRef) return
  const valid = await formRef.value.validate()
  if (!valid) return
  // 提交请求
  formLoading.value = true
  try {
    // 期限换算：有效期结束/投放期结束 → 当日 23:59:59；长期勾选 → null
    const periodFields = {
      startTime: formData.value.startTime,
      endTime: formData.value.validityLongTerm ? null : endOfDayMs(formData.value.endTime),
      grantStartTime: formData.value.grantLongTerm ? null : (formData.value.grantStartTime == null || formData.value.grantStartTime === '' ? null : Number(formData.value.grantStartTime)),
      grantEndTime: formData.value.grantLongTerm ? null : endOfDayMs(formData.value.grantEndTime)
    }
    if (formType.value === 'create') {
      const { id: _id, image, discountType: _dt, discountPercent: _dp, maxDiscountYuan: _my, scopeType: _st, scopeProducts: _sp, endTime: _et, startTime: _st2, grantStartTime: _gst, grantEndTime: _get, ...fields } = formData.value
      const data: Omit<Api.VO, 'id'> = { ...fields, ...periodFields, ...buildDiscountFields(), image: image[0] ?? '' }
      await Api.createCoupon(data)
      message.success(t('common.createSuccess'))
    } else {
      if (formData.value.id == null) return
      const { image, discountType: _dt, discountPercent: _dp, maxDiscountYuan: _my, scopeType: _st, scopeProducts: _sp, endTime: _et, startTime: _st2, grantStartTime: _gst, grantEndTime: _get, ...fields } = formData.value
      const data: Api.VO = { ...fields, ...periodFields, ...buildDiscountFields(), id: formData.value.id, image: image[0] ?? '' }
      await Api.updateCoupon(data)
      message.success(t('common.updateSuccess'))
    }
    dialogVisible.value = false
    // 发送操作成功的事件
    emit('success')
  } finally {
    formLoading.value = false
  }
}
/** 重置表单 */
const resetForm = () => {
  formData.value = defaultFormData()
  formRef.value?.resetFields()
}
</script>
<style scoped>
.coupon-hint { margin-left: 8px; color: var(--el-text-color-secondary); font-size: 12px; }
</style>
