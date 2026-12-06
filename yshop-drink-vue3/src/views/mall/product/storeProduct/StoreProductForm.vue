<template>
  <Dialog :title="dialogTitle" append-to-body="true" v-model="dialogVisible" width="70%">
    <el-form
      ref="formRef"
      :model="formValidate"
      :rules="formRules"
      label-width="100px"
      v-loading="formLoading"
    >
    <el-tabs v-model="activeName" type="border-card" @tab-click="handleClick">
      <el-tab-pane label="基本信息" name="one">
        <el-form-item label="展示店铺" prop="shopId">
          <el-select
            v-model="formValidate.shopId"
            placeholder="选择店铺"
            @change="selectShop"
          >
            <el-option
              v-for="item in shopList"
              :key="item.id"
              :label="item.name"
            :value="item.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="商品名称" prop="store_name">
          <el-input v-model="formValidate.store_name" class="input-width" placeholder="请输入商品名称" />
        </el-form-item>
        <el-form-item label="商品价格" prop="price">
          <el-input
            v-model="formValidate.price"
            class="input-width"
            placeholder="请输入商品价格"
            :disabled="formValidate.spec_type === 1"
          />
          <div v-if="formValidate.spec_type === 1" class="text-xs text-gray-500">
            多规格商品请到「商品规格」页逐规格填写价格、成本、库存与水卡兑换价
          </div>
        </el-form-item>
        <el-form-item v-if="oneFormValidate.length" label="水卡兑换价">
          <el-input
            :model-value="oneFormValidate[0].drinkCardPriceTenths ?? ''"
            class="input-width"
            inputmode="numeric"
            :disabled="formValidate.spec_type === 1"
            @update:model-value="(value: string) => setDrinkCardPriceTenths(oneFormValidate[0], value)"
          />
          <div class="text-xs text-gray-500">留空＝不支持水卡兑换，小程序端不显示水卡兑换入口</div>
          <div v-if="formValidate.spec_type === 1" class="text-xs text-gray-500">
            多规格商品请到「商品规格」页逐规格填写价格、成本、库存与水卡兑换价
          </div>
        </el-form-item>
        <el-form-item label="封面图" prop="image">
          <Materials
            :model-value="formValidate.image ? [formValidate.image] : []"
            :num="1"
            type="image"
            @update:model-value="(images: string[]) => (formValidate.image = images[0] ?? '')"
          />
        </el-form-item>
        <el-form-item label="商品简介" prop="store_info">
          <el-input type="textarea" rows="5"  v-model="formValidate.store_info" placeholder="请输入商品简介" />
        </el-form-item>
        <el-form-item v-if="oneFormValidate.length" label="成本">
          <el-input
            v-model="oneFormValidate[0].cost"
            class="input-width"
            placeholder="请输入成本"
            :disabled="formValidate.spec_type === 1"
          />
          <div v-if="formValidate.spec_type === 1" class="text-xs text-gray-500">
            多规格商品请到「商品规格」页逐规格填写价格、成本、库存与水卡兑换价
          </div>
        </el-form-item>
        <el-form-item v-if="oneFormValidate.length" label="库存">
          <el-input
            v-model="oneFormValidate[0].stock"
            class="input-width"
            placeholder="留空＝不限库存；填 0＝售罄"
            :disabled="formValidate.spec_type === 1"
          />
          <div class="text-xs text-gray-500">留空＝不限库存；填 0＝售罄</div>
          <div v-if="formValidate.spec_type === 1" class="text-xs text-gray-500">
            多规格商品请到「商品规格」页逐规格填写价格、成本、库存与水卡兑换价
          </div>
        </el-form-item>
      </el-tab-pane>
      <el-tab-pane label="商品规格" name="two">
        <el-form-item label="商品规格" prop="spec_type">
          <el-radio-group v-model="formValidate.spec_type" @change="changeSpec">
            <el-radio :label="0">单规格</el-radio>
            <el-radio :label="1">多规格</el-radio>
          </el-radio-group>
        </el-form-item>
           <!-- 多规格添加-->
          <el-col :span="24" v-if="formValidate.spec_type === 1" class="noForm">
            <el-col :span="24">
              <el-form-item label="选择规格：" prop="">
                <div  class="acea-row row-middle">
                  <el-select v-model="formValidate.selectRule" >
                    <el-option v-for="(item, index) in ruleList" :value="item.ruleName" :key="index">{{ item.ruleName }}</el-option>
                  </el-select>
                  <el-button type="primary" class="mr20" @click="confirm">确认</el-button>
                </div>
              </el-form-item>
            </el-col>
            <el-col :span="24">
              <el-form-item v-if="attrs.length!==0">
                <div  v-for="(item, index) in attrs" :key="index" style="width:100%;">
                  <div class="acea-row row-middle"><span class="mr5">{{item.value}}</span>
                    <Icon icon="ep:circle-close" @click="handleRemoveRole(index)" />
                  </div>
                  <div class="rulesBox">
                    <el-tag type="primary" closable color="primary" v-for="(j, indexn) in item.detail" :key="indexn" :name="j" class="mr20" @close="handleRemove2(item.detail,indexn)">{{j}}</el-tag>
                    <el-input placeholder="请输入属性名称" v-model="item.detail.attrsVal"
                              style="width: 150px">
                      <template #append>
                        <el-button  type="primary" @click="createAttr(item.detail.attrsVal,index)">添加</el-button>
                      </template>
                    </el-input>
                  </div>
                </div>
              </el-form-item>
            </el-col>
            <el-col :span="24" v-if="createBnt">
              <el-form-item>
                <el-button type="primary" icon="md-add" @click="addBtn" class="mr15">添加新规格</el-button>
                <el-button type="success" @click="generate">立即生成</el-button>
              </el-form-item>
            </el-col>
            <el-col :span="24" v-if="showIput">
              <el-col  :xl="6" :lg="9" :md="10" :sm="24" :xs="24" >
                <el-form-item label="规格：">
                  <el-input  placeholder="请输入规格" v-model="formDynamic.attrsName"  />
                </el-form-item>
              </el-col>
              <el-col  :xl="6" :lg="9" :md="10" :sm="24" :xs="24">
                <el-form-item label="规格值：">
                  <el-input v-model="formDynamic.attrsVal" placeholder="请输入规格值"  />
                </el-form-item>
              </el-col>
              <el-col :xl="6" :lg="5" :md="10" :sm="24" :xs="24" >

                  <el-button type="primary" @click="createAttrName">确定</el-button>
                  <el-button type="danger" @click="offAttrName" >取消</el-button>

              </el-col>
            </el-col>
            <!-- 多规格设置-->
            <el-col :xl="24" :lg="24" :md="24" :sm="24" :xs="24" v-if="manyFormValidate.length">
              <!-- 多规格表格-->
              <el-col :span="24">
                <el-form-item label="商品属性：" class="labeltop">
                  <el-table :data="manyFormValidate" size="small" style="width: 90%;">
                    <el-table-column type="myindex" v-for="(item,index) in formValidate.header" :key="index" :label="item.title" :property="item.slot" align="center">
                      <template #default="scope">
                        <div v-if="item.slot == 'pic'" align="center">
                           <Materials
                             :model-value="scope.row.pic ? [scope.row.pic] : []"
                             :num="1"
                             type="image"
                             :width="60"
                             :height="60"
                             @update:model-value="(images: string[]) => (scope.row.pic = images[0] ?? '')"
                           />
                          <!-- <single-pic v-model="scope.row[scope.column.property]" type="image" :num="1" :width="60" :height="60" /> -->
                        </div>
                        <div v-else-if="item.slot.indexOf('value') != -1" align="center">
                         {{ scope.row[item.slot] }}
                        </div>
                        <div v-else-if="item.slot == 'drinkCardPriceTenths'" align="center">
                          <el-input
                            :model-value="scope.row.drinkCardPriceTenths ?? ''"
                            inputmode="numeric"
                            @update:model-value="value => setDrinkCardPriceTenths(scope.row, value)"
                          />
                          <span class="text-xs text-gray-500">单位 0.1 张；留空表示不支持</span>
                        </div>
                        <div v-else-if="item.slot == 'action'" align="center" >
                          <a align="center">无</a>
                        </div>
                        <div v-else align="center">
                          <el-input  v-model="scope.row[item.slot]" align="center" />
                        </div>
                      </template>
                    </el-table-column>

                  </el-table>
                </el-form-item>
              </el-col>
            </el-col>
          </el-col>
          <!-- 单规格表格-->
          <el-col :xl="23" :lg="24" :md="24" :sm="24" :xs="24" v-if="formValidate.spec_type === 0">
            <el-form-item >
              <el-table :data="oneFormValidate"  size="small" style="width: 90%;">
                <el-table-column prop="pic" label="图片" align="center">
                  <template #default="scope">
                    <Materials
                      :model-value="scope.row.pic ? [scope.row.pic] : []"
                      :num="1"
                      type="image"
                      :width="60"
                      :height="60"
                      @update:model-value="(images: string[]) => (scope.row.pic = images[0] ?? '')"
                    />
                  </template>
                </el-table-column>
                <el-table-column prop="price" label="售价" align="center">
                  <template #default="scope">
                    <el-input type="text" v-model="scope.row.price"/>
                  </template>
                </el-table-column>
                <el-table-column prop="cost" label="成本价" align="center">
                  <template #default="scope">
                    <el-input type="text" v-model="scope.row.cost"/>
                  </template>
                </el-table-column>
                <el-table-column prop="ot_price" label="原价" align="center">
                  <template #default="scope">
                    <el-input type="text" v-model="scope.row.ot_price"/>
                  </template>
                </el-table-column>
                <el-table-column prop="drinkCardPriceTenths" label="水卡兑换价（0.1张整数）" align="center">
                  <template #default="scope">
                    <el-input
                      :model-value="scope.row.drinkCardPriceTenths ?? ''"
                      inputmode="numeric"
                      @update:model-value="value => setDrinkCardPriceTenths(scope.row, value)"
                    />
                    <span class="text-xs text-gray-500">留空表示不支持</span>
                  </template>
                </el-table-column>
                <el-table-column prop="stock" label="库存" align="center">
                  <template #default="scope">
                    <el-input type="text" v-model="scope.row.stock" maxlength="7"/>
                  </template>
                </el-table-column>
                <el-table-column prop="bar_code" label="商品编号" align="center">
                  <template #default="scope">
                    <el-input type="text" v-model="scope.row.bar_code"/>
                  </template>
                </el-table-column>
                <el-table-column prop="weight" label="重量（KG）" align="center">
                  <template #default="scope">
                    <el-input type="text" v-model="scope.row.weight"/>
                  </template>
                </el-table-column>
                <el-table-column prop="volume" label="体积(m³)" align="center">
                  <template #default="scope">
                    <el-input type="text" v-model="scope.row.volume"/>
                  </template>
                </el-table-column>
                <!-- <el-table-column prop="volume" label="所需兑换积分" align="center">
                  <template #default="scope">
                    <el-input type="text" v-model="scope.row.integral"/>
                  </template>
                </el-table-column> -->
              </el-table>
            </el-form-item>
          </el-col>
      </el-tab-pane>
      <el-tab-pane label="商品详情" name="three"> 
        <el-form-item label="产品描述">
           <vue-ueditor-wrap v-model="formValidate.description" :config="myConfig" @before-init="addCustomDialog"    style="width: 90%;" />
        </el-form-item>
      </el-tab-pane>
      <el-tab-pane label="营销设置" name="four">
        <el-form-item label="获得积分" prop="give_integral">
          <el-input v-model="formValidate.give_integral" class="input-width" placeholder="请输入获得积分" />
        </el-form-item>
      </el-tab-pane>
    </el-tabs>
    </el-form>
    <template #footer>
      <el-button v-if="activeName !== 'one'" @click="upTab">上一步</el-button>
      <el-button type="primary"  v-if="activeName !== 'four'" @click="downTab">下一步</el-button>
      <el-button v-if="activeName == 'four'" @click="submitForm" type="primary" :disabled="formLoading">保 存</el-button>
      <el-button @click="dialogVisible = false">取 消</el-button>
    </template>
  </Dialog>
</template>
<script setup lang="ts">
import * as StoreProductApi from '@/api/mall/product/product'
import * as ProductCategoryApi from '@/api/mall/product/category'
import type { TabsPaneContext } from 'element-plus'
import * as ShopApi from '@/api/mall/store/shop'
import * as StoreProductRuleApi from '@/api/mall/shop/storeProductRule'

type ProductSpecValues = string[] & { attrsVal?: string }
type ProductSpec = { value: string; detail: ProductSpecValues }
type ProductSku = StoreProductApi.ProductAttributeValue
/** 内测 #005：单规格 SKU 库存允许留空，提交 JSON null 表示不限库存 */
type ProductSkuSlot = Exclude<keyof ProductSku, 'detail'> | `value${number}` | 'action'
type ProductHeader = {
  title: string
  slot: ProductSkuSlot
  fixed?: string
  width?: number
  minWidth?: number | string
  align?: string
  key?: string
}
type ProductEditorState = Omit<
  StoreProductApi.StoreProductSaveReqVO,
  'shopId' | 'items' | 'attrs'
> & {
  shopId: number | undefined
  items: ProductSpec[]
  attrs: ProductSku[]
  header: ProductHeader[]
  selectRule: string
  spec_type: number
  temp_id: number
}
type ProductInfo = Partial<ProductEditorState> & {
  attr?: ProductSku
  attrs?: ProductSku[]
  items?: ProductSpec[]
}
type ProductInfoResponse = {
  productInfo?: ProductInfo
  ruleList?: StoreProductRuleApi.StoreProductRuleVO[]
}
type FormatAttributeResponse = {
  value: ProductSku[]
  header: ProductHeader[]
}


const { t } = useI18n() // 国际化
const message = useMessage() // 消息弹窗

const dialogVisible = ref(false) // 弹窗的是否展示
const dialogTitle = ref('') // 弹窗的标题
const formLoading = ref(false) // 表单的加载中：1）修改时的数据加载；2）提交的按钮禁用
const formType = ref('') // 表单的类型：create - 新增；update - 修改
const formValidate = ref<ProductEditorState>({
    shopId: undefined,
    image: '',
    slider_image: [],
    store_name: '',
    cate_id: '',
    keyword: '',
    unit_name: '',
    store_info: '',
    description: '',
    ficti: 0,
    give_integral: 0,
    sort: 0,
    is_show: 1,
    price: 0,
    otPrice: 0,
    stock: 0,
    is_new: 0,
    postage: 0,
    is_postage: 0,
    is_sub: 0,
    is_integral: 0,
    id: undefined,
    spec_type: 0,
    temp_id: 0,
    attrs: [],
    items: [],
    header: [],
    selectRule: ''
})

const manyFormValidate = ref<ProductSku[]>([])
const oneFormValidate = ref<ProductSku[]>([
  {
    pic: '',
    price: 2,
    cost: 0,
    ot_price: 0,
    stock: null,  // 内测 #010：留空=不限库存
    seckill_stock: 0,
    seckill_price: 0,
    pink_stock: 0,
    pink_price: 0,
    bar_code: '',
    weight: 0,
    volume: 0,
    brokerage: 0,
    brokerage_two: 0,
    integral: 0
  }
])

const formRules = reactive({
  shopId: [{ required: true, message: '请选择店铺', trigger: 'blur' }],
  image: [{ required: true, message: '商品图片不能为空', trigger: 'blur' }],
  store_name: [{ required: true, message: '商品名称不能为空', trigger: 'blur' }],
  // 内测 #005：必填项为 店铺/名称/价格/封面图；价格须为 ≥0 的数值
  price: [
    {
      required: true,
      validator: (_rule: unknown, value: unknown, callback: (error?: Error) => void) => {
        const text = typeof value === 'string' ? value.trim() : value
        const num = Number(text)
        if (text === '' || text === null || text === undefined || !Number.isFinite(num) || num < 0) {
          callback(new Error('商品价格必填且不能为负'))
          return
        }
        callback()
      },
      trigger: 'blur'
    }
  ]
})
const ruleList = ref<StoreProductRuleApi.StoreProductRuleVO[]>([])
const attrs = ref<ProductSpec[]>([])
// 规格数据
const formDynamic = reactive({
  attrsName: '',
  attrsVal: ''
})
const createBnt = ref(false)
const showIput = ref(false)
const postageSet = ref(false) //false -固定  true 运费模板
// 批量设置表格data
const oneFormBatch = ref<ProductSku[]>([
  {
    pic: '',
    price: 0,
    cost: 0,
    ot_price: 0,
    stock: 0,
    bar_code: '',
    seckill_stock: 0,
    seckill_price: 0,
    pink_stock: 0,
    pink_price: 0,
    weight: 0,
    volume: 0,
    integral:0
  }
])


const formRef = ref() // 表单 Ref
const categoryTree = ref<Awaited<ReturnType<typeof ProductCategoryApi.getCategoryList>>>([]) // 分类树

const myConfig = reactive( {
      autoHeightEnabled: false, // 编辑器不自动被内容撑高
      initialFrameHeight: 500, // 初始容器高度
      initialFrameWidth: '100%', // 初始容器宽度
      UEDITOR_HOME_URL: '/UEditor/',
      serverUrl: '',
      zIndex: 9999,
      toolbars: [
        [
          'undo',
          'redo',
          '|',
          'bold',
          'italic',
          'underline',
          'fontborder',
          'strikethrough',
          'superscript',
          'subscript',
          'removeformat',
          'formatmatch',
          'autotypeset',
          'blockquote',
          'pasteplain',
          '|',
          'forecolor',
          'backcolor',
          'insertorderedlist',
          'insertunorderedlist',
          'selectall',
          'cleardoc',
          '|',
          'rowspacingtop',
          'rowspacingbottom',
          'lineheight',
          '|',
          'customstyle',
          'paragraph',
          'fontfamily',
          'fontsize',
          '|',
          'directionalityltr',
          'directionalityrtl',
          'indent',
          '|',
          'justifyleft',
          'justifycenter',
          'justifyright',
          'justifyjustify',
          '|',
          'touppercase',
          'tolowercase',
          '|',
          'imagenone',
          'imageleft',
          'imageright',
          'imagecenter',
        ],
      ],
})
const activeName = ref('one')
const shopList = ref<ShopApi.ShopVO[]>([])

const setDrinkCardPriceTenths = (row: ProductSku, rawValue: string | number | null) => {
  if (rawValue === null || String(rawValue).trim() === '') {
    row.drinkCardPriceTenths = null
    return
  }
  const text = String(rawValue).trim()
  row.drinkCardPriceTenths = /^\d+$/.test(text) ? Number(text) : Number.NaN
}

const hasValidDrinkCardPrices = (rows: ProductSku[]) => rows.every(({ drinkCardPriceTenths }) =>
  drinkCardPriceTenths === undefined || drinkCardPriceTenths === null ||
  (Number.isSafeInteger(drinkCardPriceTenths) && drinkCardPriceTenths >= 0 && drinkCardPriceTenths <= 2147483647))

/** 打开弹窗 */
const open = async (type: string, id?: number) => {
  if (type !== 'create' && id == null) return
  dialogVisible.value = true
  dialogTitle.value = t('action.' + type)
  formType.value = type
  activeName.value = 'one'
  resetForm()
  await getList()
  if (id == null) return
  formLoading.value = true
  try {
    await getInfo(id)
  } finally {
    formLoading.value = false
  }
}
defineExpose({ open }) // 提供 open 方法，用于打开弹窗


const selectShop = (val: number) => {
  getTree(val)
}


const getList = async () => {
  try {
    const data = await ShopApi.getShopList()
    shopList.value = data
    // 店主反馈（2026-11-09）：新建商品时展示店铺默认选中唯一门店，不再留空。
    if (!formValidate.value.id && formValidate.value.shopId == null && data.length === 1) {
      formValidate.value.shopId = data[0].id
    }
  } finally {

  }
}

/** 提交表单 */
const emit = defineEmits(['success']) // 定义 success 事件，用于操作成功后的回调
const submitForm = async () => {
  if (!formRef.value) return
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) {
    message.warning('请添加基本信息')
    return
  }
  // 提交请求
  formLoading.value = true
  try {
      // 内测 #005：价格输入保持字符串绑定，提交前统一转为数字；空串兜底转 null（空值已由必填校验拦截）
      const priceInput = formValidate.value.price as string | number | null | undefined
      if (priceInput === '' || priceInput === null || priceInput === undefined) {
        ;(formValidate.value as { price?: number | string | null }).price = null
      } else if (typeof priceInput === 'string') {
        ;(formValidate.value as { price?: number | string | null }).price = Number(priceInput.trim())
      }
      // 内测 #005：单规格库存归一化 —— 留空提交 null（不限库存）；填了必须是非负整数（0=售罄）
      if (formValidate.value.spec_type === 0 && oneFormValidate.value.length) {
        const skuRow = oneFormValidate.value[0]
        // el-input 运行时可能给字符串（类型上 stock 只声明了 number|null），按宽松口径归一化
        const rawStock: unknown = skuRow.stock
        if (rawStock === '' || rawStock === null || rawStock === undefined) {
          skuRow.stock = null
        } else if (!/^\d+$/.test(String(rawStock).trim())) {
          message.warning('库存只能留空（不限库存）或填非负整数（0=售罄）')
          return
        } else {
          skuRow.stock = Number(String(rawStock).trim())
        }
      }
      const skuRows = formValidate.value.spec_type === 0 ? oneFormValidate.value : manyFormValidate.value
      if (!hasValidDrinkCardPrices(skuRows)) {
        message.warning('水卡兑换价只能填写 0 到 2147483647 的整数；留空表示不支持')
        return
      }
     if(formValidate.value.spec_type ===0 ){
        formValidate.value.attrs = oneFormValidate.value;
        formValidate.value.header = [];
        formValidate.value.items = [];
      }else{
        formValidate.value.items = attrs.value;
        formValidate.value.attrs = manyFormValidate.value;
      }
      if(formValidate.value.spec_type === 1 && manyFormValidate.value.length===0){
        message.warning('请点击生成规格！');
        return
      }
      const { header, selectRule, shopId, id, ...payload } = formValidate.value
      if (formType.value === 'create') {
        const data: Omit<StoreProductApi.StoreProductSaveReqVO, 'id'> = {
          ...payload,
          shopId: shopId ?? undefined
        }
        await StoreProductApi.createStoreProduct(data)
      } else {
        if (id == null) return
        const data: StoreProductApi.StoreProductSaveReqVO = {
          ...payload,
          id,
          shopId: shopId ?? undefined
        }
        await StoreProductApi.createStoreProduct(data)
      }
    dialogVisible.value = false
    // 发送操作成功的事件
    emit('success')
  } finally {
    formLoading.value = false
  }
}


const handleClick = (tab: TabsPaneContext, event: Event) => {
  console.log(tab.paneName, event)
}
const upTab = () => {
  if (activeName.value == 'two') {
    activeName.value = 'one'
    return
  }
  if (activeName.value == 'three') {
    activeName.value = 'two'
    return
  }
  if (activeName.value == 'four') {
    activeName.value = 'three'
    return
  }


}
const downTab = () => {
if (activeName.value == 'one') {
    activeName.value = 'two'
    return
  }
  if (activeName.value == 'two') {
    activeName.value = 'three'
    return
  }
  if (activeName.value == 'three') {
    activeName.value = 'four'
    return
  }

}

  

/** 重置表单 */
const resetForm = () => {
  formValidate.value = {
    shopId: undefined,
    image: '',
    slider_image: [],
    store_name: '',
    cate_id: '',
    keyword: '',
    unit_name: '',
    store_info: '',
    description: '',
    ficti: 0,
    give_integral: 0,
    sort: 0,
    is_show: 1,
    price: 0,
    otPrice: 0,
    stock: 0,
    is_new: 0,
    postage: 0,
    is_postage: 0,
    is_sub: 0,
    is_integral: 0,
    id: undefined,
    spec_type: 0,
    temp_id: 0,
    attrs: [],
    items: [],
    header: [],
    selectRule: ''
  }
  attrs.value = []

  oneFormValidate.value = [
  {
    pic: '',
    price: 2,
    cost: 0,
    ot_price: 0,
    stock: null,  // 内测 #010：留空=不限库存
    seckill_stock: 0,
    seckill_price: 0,
    pink_stock: 0,
    pink_price: 0,
    bar_code: '',
    weight: 0,
    volume: 0,
    brokerage: 0,
    brokerage_two: 0,
    integral: 0
  }
]

  formRef.value?.resetFields()
}

 // 详情
const getInfo = async (id: number) => {
     // let that = this;
      const res: ProductInfoResponse = await StoreProductApi.getStoreProductInfo(id)
      const data = res.productInfo
        console.log('data:', data)
      postageSet.value = false
      if(data){
       // let cate_id = parseInt(data.cate_id) || 0;
        if (data.temp_id != null && data.temp_id > 0) postageSet.value = true
        attrs.value = data.items ?? []
        formValidate.value = { ...formValidate.value, ...data }
        if(formValidate.value.shopId){
           console.log('shopId:',formValidate.value.shopId)
            await getTree(formValidate.value.shopId)
          }
        oneFormValidate.value = data.attr ? [data.attr] : []
        formValidate.value.header = [];
        void generate()
        manyFormValidate.value = data.attrs ?? []
        console.log('data2:',formValidate.value.spec_type)
        if(data.spec_type === 0){
          manyFormValidate.value = [];
        }else {
          createBnt.value = true;
          oneFormValidate.value = [
            {
              pic: '',
              price: 0,
              cost: 0,
              ot_price: 0,
              stock: 0,
              seckill_stock: 0,
              seckill_price: 0,
              pink_stock: 0,
              pink_price: 0,
              bar_code: '',
              weight:0,
              volume:0,
              brokerage:0,
              brokerage_two:0,
              integral:0
            }
          ]

           console.log('spec_type2:',formValidate.value.spec_type)
        }
      }

      ruleList.value = res.ruleList ?? []
}

const route = useRoute()
 // 立即生成
const generate = async () => {
  try {
    const res: FormatAttributeResponse = await StoreProductApi.isFormatAttr(formValidate.value.id ?? 0, { attrs: attrs.value })
    manyFormValidate.value = res.value
    formValidate.value.header = res.header
    if (!route.params.id && formValidate.value.spec_type === 1) {
      manyFormValidate.value.map((item) => {
        item.pic = formValidate.value.image
      });
      oneFormBatch.value[0].pic = formValidate.value.image;
    }
  } catch (error) {
    console.error(error)
  }
}

/** 获得分类树 */
const getTree = async (val: number) => {
  const data: Awaited<ReturnType<typeof ProductCategoryApi.getCategoryList>> =  await ProductCategoryApi.getCategoryList({shopId: val})
 // const tree = handleTree3(data, 'id', 'parentId')
 // console.log('tree:',tree)
  //const menu = { id: 0, name: '顶级分类', children: tree }
  categoryTree.value = data
}

const addCustomDialog  = () => {
      window.UE.registerUI('yshop', function (editor, uiName) {
        let dialog = new window.UE.ui.Dialog({
          iframeUrl: '/yshop/materia/index',
          editor: editor,
          name: uiName,
          title: '上传图片',
          cssRules: 'width:1200px;height:650px;padding:20px;'
        });
        this.dialog = dialog;

        var btn = new window.UE.ui.Button({
          name: 'dialog-button',
          title: '上传图片',
          cssRules: `background-image: url(../../../assets/imgs/icons.png);background-position: -726px -77px;`,
          onclick: function () {
            dialog.render();
            dialog.open();
          }
        });

        return btn;
      }, 37);
}

// 改变规格
const changeSpec = () => {
}

const confirm = () => {
  createBnt.value = true;
  if (formValidate.value.selectRule.trim().length <= 0) {
    message.error('请选择属性')
    return
  }
  ruleList.value.forEach(function (item) {
    if (item.ruleName === formValidate.value.selectRule) {
      attrs.value = item.ruleValue;
    }
  })
}

// 删除规格
const handleRemoveRole = (index: number) => {
  attrs.value.splice(index, 1);
  manyFormValidate.value.splice(index, 1);
}

// 删除属性
const handleRemove2 = (item: ProductSpecValues, index: number) => {
  item.splice(index, 1);
}

// 添加规则名称
const createAttrName = () =>{
  if (formDynamic.attrsName && formDynamic.attrsVal) {
    const data: ProductSpec = {
      value: formDynamic.attrsName,
      detail: [formDynamic.attrsVal]
    };
    attrs.value.push(data);
    const seen = new Set<string>()
    attrs.value = attrs.value.filter((item) => {
      if (seen.has(item.value)) return false
      seen.add(item.value)
      return true
    })
    clearAttr();
    showIput.value = false;
    createBnt.value = true;
  } else {
     message.warning('请添加完整的规格！')
  }
}
// 添加属性
const createAttr = (num: string | undefined, idx: number) => {
  if (num) {
    attrs.value[idx].detail.push(num);
    attrs.value[idx].detail = [...new Set(attrs.value[idx].detail)] as ProductSpecValues
  } else {
    message.warning('请添加属性！')
  }
}
// 取消
const offAttrName = () => {
  showIput.value = false
  createBnt.value = true
}
// 删除表格中的属性
// 添加按钮
const addBtn =  () => {
  clearAttr()
  createBnt.value = false
  showIput.value = true
}

const clearAttr = () => {
  formDynamic.attrsName = ''
  formDynamic.attrsVal = ''
}


</script>

<style scoped>
  .input-width {
    width: 40%;
  }

  .mb15 {
    margin-bottom: 15px !important;
}
.mb5 {
    margin-bottom: 5px !important;
}
.mr20 {
    margin-right: 20px !important;
}

.mr5 {
    margin-right: 5px !important;
}
.mr15 {
    margin-right: 15px !important;
}
.ml95 {
    margin-left: 95px !important;
}
.mt10{
    margin-top: 10px;
}

.acea-row {
    display: -webkit-box;
    display: -moz-box;
    display: -webkit-flex;
    display: -ms-flexbox;
    display: flex;
    -webkit-box-lines: multiple;
    -moz-box-lines: multiple;
    -o-box-lines: multiple;
    -webkit-flex-wrap: wrap;
    -ms-flex-wrap: wrap;
    flex-wrap: wrap;
    /* 辅助类 */
}
.acea-row.row-middle {
    -webkit-box-align: center;
    -moz-box-align: center;
    -o-box-align: center;
    -ms-flex-align: center;
    -webkit-align-items: center;
    align-items: center;
}

</style>
