import request from '@/config/axios'

export interface StoreProductPageReqVO extends PageParam {
  storeName?: string | null
  shopName?: string | null
  isPostage?: number | null
  isShow?: string | null
  stock?: string | null
  cateId?: string | null
  catIds?: number[] | null
}

export interface StoreProductVO {
  id: number
  image: string
  sliderImage: string
  storeName: string
  storeInfo: string
  keyword: string
  barCode: string
  cateId: string
  price: number
  vipPrice: number
  otPrice: number
  postage: number
  unitName: string
  sort: number
  sales: number
  stock: number
  isShow: boolean
  isHot: boolean
  isBenefit: boolean
  isBest: boolean
  isNew: boolean
  description: string
  isPostage: number
  merUse: number
  giveIntegral: number
  cost: number
  isSeckill: number
  isBargain: number
  isGood: boolean
  ficti: number
  browse: number
  codePath: string
  isSub: boolean
  tempId: number
  specType: boolean
  isIntegral: number
  integral: number
}

export interface ProductAttributeItem {
  attrHidden?: string
  detailValue?: string
  detail?: string[]
  value?: string
}

export interface ProductAttributeValue {
  sku?: string
  bar_code?: string
  brokerage?: number
  brokerage_two?: number
  price?: number
  ot_price?: number
  cost?: number
  /** 内测 #010：null=不限库存（后端契约同步支持 null） */
  stock?: number | null
  integral?: number
  pic?: string
  value1?: string
  value2?: string
  volume?: number
  weight?: number
  pink_price?: number
  pink_stock?: number
  seckill_price?: number
  seckill_stock?: number
  detail?: Record<string, string>
  /** 方案一：水卡兑换单价（0.1张整数）；空=该SKU不支持水卡支付 */
  drinkCardPriceTenths?: number | null
}

export interface StoreProductSaveReqVO {
  id?: number
  shopId?: number
  shopName?: string
  image: string
  slider_image: string[]
  store_name: string
  store_info?: string
  keyword?: string
  bar_code?: string
  cate_id: string
  price?: number
  otPrice?: number
  postage?: number
  unit_name?: string
  sort?: number
  sales?: number
  stock?: number
  is_show?: number
  is_hot?: number
  is_benefit?: number
  is_best?: number
  is_new?: number
  description: string
  is_postage?: number
  give_integral?: number
  cost?: number
  is_good?: number
  is_sub?: number
  is_integral?: number
  ficti?: number
  temp_id?: number
  spec_type?: number
  items?: ProductAttributeItem[]
  attrs?: ProductAttributeValue[]
}

// 查询商品列表
export const getStoreProductPage = async (params: StoreProductPageReqVO) => {
  return await request.get({ url: `/product/store-product/page`, params })
}

// 按编号批量查询商品列表（券指定商品范围回显商品名）
export const getStoreProductList = async (ids: number[]) => {
  return await request.get({ url: `/product/store-product/list`, params: { ids: ids.join(',') } })
}

// 查询商品详情
export const getStoreProduct = async (id: number) => {
  return await request.get({ url: `/product/store-product/get?id=` + id })
}

// 查询商品详情
export const getStoreProductInfo = async (id: number) => {
  return await request.get({ url: `/product/store-product/info/` + id })
}

// 新增商品
export const createStoreProduct = async (data: StoreProductSaveReqVO) => {
  return await request.post({ url: `/product/store-product/create`, data })
}

// 修改商品
export const updateStoreProduct = async (data: StoreProductVO) => {
  return await request.put({ url: `/product/store-product/update`, data })
}

// 删除商品
export const deleteStoreProduct = async (id: number) => {
  return await request.delete({ url: `/product/store-product/delete?id=` + id })
}

// 导出商品 Excel
export const exportStoreProduct = async (params) => {
  return await request.download({ url: `/product/store-product/export-excel`, params })
}
// 规格格式化
export const isFormatAttr = async (id, data) => {
  return await request.post({ url: '/product/store-product/isFormatAttr/' + id, data })
}

// 删除商品
export const saleStoreProduct = async (id,isShow) => {
  return await request.get({ url: `/product/store-product/sale?id=` + id + `&type=` + isShow })
}

