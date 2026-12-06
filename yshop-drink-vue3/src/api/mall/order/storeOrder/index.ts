import request from '@/config/axios'
import type { UserVO } from '@/api/member/user'

export interface StoreOrderPageReqVO extends PageParam {
  numberId?: string
  orderId?: string
  realName?: string
  userPhone?: string
  createTime?: string[]
  orderStatus?: number | string | null
  payStatus?: string | null
  type?: string | null
  shopId?: string | null
  orderType?: string | null
  deskId?: number
}

export interface StoreOrderVO {
  numberId?: number
  deskNumber?: string
  deskPeople?: number
  shopId?: number | null
  deskId?: number | null
  orderType?: string | null
  shopName?: string | null
  getTime?: Date | string | null
  createTime?: Date | string | null
  statusStr?: string | null
  userRespVO?: Partial<UserVO> | null
  storeOrderCartInfoDOList?: StoreOrderCartInfoVO[] | null
  id: number
  orderId: string
  extendOrderId: string
  uid: number
  realName: string
  userPhone: string
  userAddress: string
  cartId: string
  freightPrice: number
  totalNum: number
  totalPrice: number
  totalPostage: number
  payPrice: number
  payAsset?: 'CASH' | 'DRINK_CARD'
  drinkCardTenthsPayable?: number | null
  payPostage: number
  deductionPrice: number
  couponId: number
  couponPrice: number
  paid: number
  payTime: Date
  payType: string
  status: number
  refundStatus: number
  refundReasonWapImg: string
  refundReasonWapExplain: string
  refundReasonTime: Date
  refundReasonWap: string
  refundReason: string
  refundPrice: number
  deliverySn: string
  deliveryName: string
  deliveryType: string
  deliveryId: string
  gainIntegral: number
  useIntegral: number
  payIntegral: number
  backIntegral: number
  mark: string
  unique: string
  remark: string
  merId: number
  combinationId: number
  pinkId: number
  cost: number
  seckillId: number
  bargainId: number
  verifyCode: string
  storeId: number
  shippingType: number
  isChannel: number
  isSystemDel: number
}

export interface StoreOrderCartInfoVO {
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

type StoreOrderBaseFields = Omit<
  StoreOrderVO,
  'id' | 'createTime' | 'statusStr' | 'userRespVO' | 'storeOrderCartInfoDOList'
>

export type StoreOrderCreateReqVO = Pick<StoreOrderBaseFields, 'orderId' | 'uid'> &
  Partial<Omit<StoreOrderBaseFields, 'orderId' | 'uid'>>

export type StoreOrderUpdateReqVO = Pick<StoreOrderVO, 'id'> &
  Pick<StoreOrderBaseFields, 'orderId' | 'uid'> &
  Partial<Omit<StoreOrderBaseFields, 'orderId' | 'uid'>> & { updateType?: string }

export interface StoreOrderRefundApplyReqVO {
  id: number
  /** 本次退款金额，单位：分（前端唯一换算点：元 → 分） */
  refundAmountFen: number
  refundReason: string
  refundReasonRemark?: string
}

export interface StoreOrderRefundPreviewVO {
  id: number
  orderId: string
  payPriceFen: number
  payPrice: number
  refundedFen: number
  refundingFen: number
  refundableFen: number
  payAsset?: string | null
  payType?: string | null
  refundStatus?: number | null
  paid?: number | null
}

export interface StoreOrderRefundLogVO {
  id: number
  orderId: string
  outRefundNo: string
  channel: string
  refundAmountFen: number
  amountTotalFen: number
  refundReason: string
  refundReasonRemark?: string | null
  operatorAdminId?: number | null
  operatorName?: string | null
  status: string
  wechatRefundId?: string | null
  resultMsg?: string | null
  createTime?: string | null
}

// 查询订单列表
export const getStoreOrderPage = async (params: StoreOrderPageReqVO) => {
  return await request.get({ url: `/order/store-order/page`, params })
}

// 查询订单详情
export const getStoreOrder = async (id: number): Promise<StoreOrderVO> => {
  return await request.get({ url: `/order/store-order/get?id=` + id })
}

// 新增订单
export const createStoreOrder = async (data: StoreOrderCreateReqVO) => {
  return await request.post({ url: `/order/store-order/create`, data })
}

// 修改订单
export const updateStoreOrder = async (data: StoreOrderUpdateReqVO) => {
  return await request.put({ url: `/order/store-order/update`, data })
}

// 删除订单
export const deleteStoreOrder = async (id: number) => {
  return await request.delete({ url: `/order/store-order/delete?id=` + id })
}

export const payStoreOrder = async (id: number) => {
  return await request.get({ url: `/order/store-order/pay?id=` + id })
}

export const takeStoreOrder = async (id: number) => {
  return await request.get({ url: `/order/store-order/take?id=` + id })
}

/** 退款预览：实付 / 已退 / 退款中 / 可退余额（分） */
export const getRefundPreview = async (id: number): Promise<StoreOrderRefundPreviewVO> => {
  return await request.get({ url: `/order/store-order/refund/preview?id=` + id })
}

/** 发起退款（全额/部分），金额用分，原因必填，服务端写审计 */
export const applyStoreOrderRefund = async (data: StoreOrderRefundApplyReqVO) => {
  return await request.post({ url: `/order/store-order/refund/apply`, data })
}

/** 退款审计记录（分页，可按订单筛选） */
export const getRefundLogPage = async (params: { pageNo: number; pageSize: number; id?: number }) => {
  return await request.get({ url: `/order/store-order/refund/log-page`, params })
}

/** 退款审计记录导出 CSV（含操作人/原因/微信退款单号/结果，无手机号） */
export const exportRefundLogs = () => {
  return request.download({ url: `/order/store-order/refund/log-export` })
}


export const getStoreOrderRecordList = async (id: number) => {
  return await request.get({ url: `/order/store-order/record-list?id=` + id })
}



// 导出订单 Excel
export const exportStoreOrder = async (params) => {
  return await request.download({ url: `/order/store-order/export-excel`, params })
}

export const getLogistic = async (param1,param2) => {
  return await request.get({ url: `/order/express/getLogistic?shipperCode=` + param1 + `&logisticCode=` + param2})
}

export const getOrderHtml = async (param1,param2) => {
  return await request.get({ url: `/order/store-order/printOrder?id=` + param1 + `&electId=` + param2})
}

export const getShopCount = async () => {
  return await request.get({ url: `/order/store-order/count`})
}

/** 方案二：按店订单统计（店员视角；服务端按授权门店自动选定，超管须显式传 shopId） */
export const getShopOrderCount = async (shopId?: number) => {
  return await request.get({ url: `/order/store-order/shop-count`, params: shopId ? { shopId } : {} })
}

/** 方案二：按店订单复合状态分布（scope 与 shop-count 相同；服务端按授权门店自动选定，超管须显式传 shopId） */
export const getShopStatusCount = async (shopId?: number) => {
  return await request.get({ url: `/order/store-order/shop-status-count`, params: shopId ? { shopId } : {} })
}

/** 方案二：时间范围参数（days=7/15/30；或 from/to 自定义区间，跨度 1..90 天） */
export interface ShopTrendRangeParams {
  days?: number
  from?: string
  to?: string
}

export interface ShopDailyTrendDayVO {
  date: string
  orders: number
  paid: number
  validOrders: number
  grossFen: number
  refundFen: number
  netFen: number
}

export interface ShopDailyTrendVO {
  from: string
  to: string
  generatedAt: string
  days: ShopDailyTrendDayVO[]
  shopId: number
  mallShopId: number
}

export interface ShopProductRankRowVO {
  productId: number
  title: string
  quantity: number
  orders: number
  salesFen: number
}

export interface ShopProductRankingVO {
  from: string
  to: string
  generatedAt: string
  period_by_quantity: ShopProductRankRowVO[]
  period_by_sales: ShopProductRankRowVO[]
  shopId: number
  mallShopId: number
}

/** 方案二：本店经营趋势（scope 与 shop-count 相同；days 或 from/to 二选一） */
export const getShopDailyTrend = async (shopId?: number, params: ShopTrendRangeParams = {}) => {
  return await request.get({ url: `/order/store-order/shop-daily-trend`, params: { ...(shopId ? { shopId } : {}), ...params } })
}

/** 方案二：本店商品排行（scope 与 shop-count 相同；days 或 from/to 二选一） */
export const getShopProductRanking = async (shopId?: number, params: ShopTrendRangeParams = {}) => {
  return await request.get({ url: `/order/store-order/shop-product-ranking`, params: { ...(shopId ? { shopId } : {}), ...params } })
}

export const orderNoticeUrl = async () => {
  return await request.get({ url: `/order/store-order/notice`})
}

