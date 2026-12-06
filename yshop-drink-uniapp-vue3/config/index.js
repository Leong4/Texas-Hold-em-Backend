const DEV_API_URL = process.env.VUE_APP_DEV_API_URL || 'http://localhost:48081/app-api'
// Configure the owner's HTTPS service before a release; never reuse upstream credentials.
const BAR_PROD_API_URL = process.env.VUE_APP_BAR_API_URL || ''
export const BAR_API_URL = process.env.NODE_ENV === 'production' ? BAR_PROD_API_URL : DEV_API_URL

// A release must provide the owner's API explicitly. The old upstream URL was
// a cross-store default and could send a fresh build to the wrong service.
const PROD_API_URL = process.env.VUE_APP_API_URL || ''

// #ifdef APP-PLUS || H5 || MP-WEIXIN
export const VUE_APP_API_URL =
  process.env.NODE_ENV === 'development' ? DEV_API_URL : PROD_API_URL
// #endif

export const VUE_APP_RESOURCES_URL = process.env.VUE_APP_RESOURCES_URL || ''
export const VUE_APP_UPLOAD_URL = VUE_APP_API_URL ? VUE_APP_API_URL + '/infra/file/upload' : ''
export const APP_ID = process.env.VUE_APP_WECHAT_APP_ID || ''

const orderListStatus = {}

// -1:申请退款
// -2:退货成功
// 0:待发货；
// 1:待收货；
// 2:已收货；
// 3:待评价；
// -1:已退款

export const orderStatus = {
  0: '未支付',
  1: '待发货',
  2: '待收货',
  3: '待评价',
  4: '已完成',
  5: '退款中',
  6: '已退款',
  7: '退款',
}

export const orderReStatus = {
  0: '等待买家付款',
  // 1: '等待卖家发货',
  1: '卖家已发货',
  2: '等待买家待评价',
  3: '订单已完成',
  4: '订单退款中',
  5: '订单已退款',
  6: '退款已完成',
}

// export const orderReStatus = {
//   0: '等待买家付款',
//   1: '等待卖家发货',
//   2: '卖家已发货',
//   3: '等待买家待评价',
//   4: '订单已完成',
//   5: '订单退款中',
//   6: '订单已退款',
//   7: '退款已完成',
// }
