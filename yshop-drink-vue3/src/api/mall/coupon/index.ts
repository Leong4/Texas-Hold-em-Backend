import request from '@/config/axios'

/** 指定商品范围最多可选商品数（与后端校验一致） */
export const MAX_SCOPE_PRODUCT_COUNT = 50

/** 券指定商品范围已选项（商品 id + 名称，供表单与选择器共用） */
export interface CouponScopeProduct {
  id: number
  storeName: string
}

export interface PageReqVO extends PageParam {
  shopId?: string | null
  shopName?: string | null
  title?: string | null
  isSwitch?: number | null
  least?: number | null
  value?: number | null
  startTime?: Date[]
  endTime?: Date[]
  createTime?: Date[]
  weigh?: number | null
  type?: number | null
  exchangeCode?: string | null
  receive?: number | null
  distribute?: number | null
  score?: number | null
  instructions?: string | null
  image?: string | null
  limit?: number | null
  discountType?: number | null
  discountPercent?: number | null
  maxDiscountFen?: number | null
  scopeType?: number | null
  scopeProductIds?: number[] | null
}

export interface VO {
  id: number
  shopId: string
  shopName: string
  title: string
  isSwitch: number
  least: number | null
  value: number | null
  startTime: number | string
  /** 内测 #007：null=券有效期长期有效 */
  endTime: number | string | null
  /** 内测 #007：发行/投放期，null=不限（长期可领） */
  grantStartTime?: number | string | null
  grantEndTime?: number | string | null
  weigh: number
  type: number
  exchangeCode: string
  receive: number
  distribute: number
  score: number
  instructions: string
  image: string
  limit: number
  /** 优惠方式:0=满减,1=折扣,空=满减(兼容旧表单) */
  discountType?: number | null
  /** 折扣率×100(50=半价),折扣券必填1-99 */
  discountPercent?: number | null
  /** 单笔优惠封顶(分),0=不封顶 */
  maxDiscountFen?: number | null
  /** 适用范围:0=整单,1=指定商品,空=整单(兼容旧表单) */
  scopeType?: number | null
  /** 指定商品id数组,scopeType=1时1-50个 */
  scopeProductIds?: number[] | null
}
// 查询优惠券列表
export const getCouponList = async () => {
  return await request.get({ url: `/coupon/list` })
}
// 查询优惠券列表
export const getCouponPage = async (params: PageReqVO) => {
  return await request.get({ url: `/coupon/page`, params })
}

// 查询优惠券详情
export const getCoupon = async (id: number) => {
  return await request.get({ url: `/coupon/get?id=` + id })
}

// 新增优惠券
export const createCoupon = async (data: Omit<VO, 'id'>) => {
  return await request.post({ url: `/coupon/create`, data })
}

// 修改优惠券
export const updateCoupon = async (data: VO) => {
  return await request.put({ url: `/coupon/update`, data })
}

// 删除优惠券
export const deleteCoupon = async (id: number) => {
  return await request.delete({ url: `/coupon/delete?id=` + id })
}

// 导出优惠券 Excel
export const exportCoupon = async (params) => {
  return await request.download({ url: `/coupon/export-excel`, params })
}
