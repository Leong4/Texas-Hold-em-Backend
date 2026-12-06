export type ModuleStatus = 'existing' | 'partial' | 'not-integrated'

export interface ModuleCatalogItem {
  id: string
  title: string
  miniProgram: string
  adminArea: string
  adminRoutePaths: readonly string[]
  interfaces: readonly string[]
  units: string
  status: ModuleStatus
  boundary: string
}

export interface VisibleAdminEntry {
  path: string
  label: string
}

export interface AuthorizedAdminLink {
  path: string
  label: string
}

export const moduleCatalog: readonly ModuleCatalogItem[] = [
  {
    id: 'orders', title: '订单与经营概览', miniProgram: '下单、查看订单状态', adminArea: '订单管理与本店统计',
    adminRoutePaths: ['/mall/order/store-order'],
    interfaces: ['GET /order/store-order/page', 'GET /order/store-order/shop-count', 'GET /order/store-order/shop-status-count', 'GET /order/store-order/shop-daily-trend', 'GET /order/store-order/shop-product-ranking'],
    units: '订单：笔；商城订单 payPrice / totalPrice：元；统计 todayRevenueFen：分；drinkCardTenthsPayable：十分之一张', status: 'partial',
    boundary: 'shop-count 按北京时间自然日统计；订单数按创建时间；金额双口径并存：todayRevenueFen 按付款时间且未扣退款（历史字段），账期口径 grossByOrderDateFen−refundTodayFen=netRevenueFen（退款归属订单日）；comparison 为对昨日百分比，昨日基数为 0 时不返回。'
  },
  {
    id: 'products', title: '商品与 SKU 库存余额', miniProgram: '菜单商品、规格、库存可售状态', adminArea: '商品与 SKU 配置',
    adminRoutePaths: ['/mall/product/store-product'],
    interfaces: ['GET /product/store-product/page', 'GET /product/store-product/get', 'POST /product/store-product/create', 'PUT /product/store-product/update', 'DELETE /product/store-product/delete', 'GET /bar/sku-grant/list'],
    units: 'SKU 库存：件；商品 price：元；drinkCardPriceTenths：十分之一张；套餐赠送另行配置', status: 'partial',
    boundary: '当前有商品与 SKU 库存余额字段；库存流水、采购、供应商和盘点没有完整管理接口。'
  },
  {
    id: 'coupons', title: '优惠券发放', miniProgram: '领取、查看抵扣优惠券', adminArea: '优惠券设置与定向发放',
    adminRoutePaths: ['/mall/coupons'],
    interfaces: ['GET /coupon/page', 'POST /coupon/user/issue'],
    units: '优惠券：张；按商城券记录分别管理', status: 'existing',
    boundary: '优惠券与水卡、酒馆入场券分别管理，不将券张数换算成其他资产。'
  },
  {
    id: 'watercards', title: '酒馆水卡与入场券', miniProgram: '查看酒馆钱包、水卡及入场券', adminArea: '会员资产读取与人工发放',
    adminRoutePaths: ['/bar/members'],
    interfaces: ['GET /bar/member/wallet', 'GET /bar/member/asset-records', 'POST /bar/asset/grant', 'GET /bar/ticket-items'],
    units: 'DRINK_CARD：十分之一张为存储单位；balanceFen 与 BALANCE 流水：人民币分；TICKET：张；CHIP/FRAGMENT：整数数量', status: 'existing',
    boundary: '酒馆钱包与商城余额不是同一账本；写入仍受本店范围和资产写权限限制。'
  },
  {
    id: 'package-gifts', title: '套餐自动赠送', miniProgram: '购买已配置套餐后获得冻结权益', adminArea: '商品赠送配置与订单发放核对',
    adminRoutePaths: ['/mall/product/store-product', '/bar/fulfillment'],
    interfaces: ['GET/POST/DELETE /bar/sku-grant/*', 'GET/POST /bar/order-grant/settings', 'GET /bar/order-grant/status', 'POST /bar/order-grant/trigger'],
    units: '水卡按十分之一张存储；入场券按张计数', status: 'existing',
    boundary: '订单按购买时冻结的赠送清单处理；核对和补发受原有权限及订单状态保护。'
  },
  {
    id: 'competition', title: '赛事与积分', miniProgram: '查看赛事、榜单与积分', adminArea: '赛季、规则、赛事和积分操作',
    adminRoutePaths: ['/bar/competition', '/bar/rank-period'],
    interfaces: ['GET/POST /bar/season/*', 'GET/POST /bar/rule/*', 'GET/POST /bar/tournament/*', 'POST /bar/score/adjust'],
    units: '积分：分；赛事与座位：条 / 个', status: 'existing',
    boundary: '赛事结算和积分变化由后端校验；每项操作仍受相应查询或写入权限控制。'
  },
  {
    id: 'tables', title: '桌位与入座', miniProgram: '牌桌座位和扫码入座', adminArea: '桌位状态、桌码与清桌',
    adminRoutePaths: ['/bar/tables'],
    interfaces: ['GET /bar/tables', 'GET /bar/table/qr', 'GET /bar/table/admission-qr', 'POST /bar/table/clear'],
    units: '桌：张；座位：个', status: 'existing',
    boundary: '当前单店经营流程；空范围、多个范围或过期范围会阻断酒馆页面。'
  },
  {
    id: 'notices', title: '店内活动公告', miniProgram: '公告栏页（接口拉取；接口未上线时回退内置海报）', adminArea: '店内活动公告（海报上传/上下架/排序/删除）',
    adminRoutePaths: ['/bar/notice'],
    interfaces: ['GET /bar/notice/admin-list', 'POST /bar/notice/create', 'PUT /bar/notice/update', 'DELETE /bar/notice/delete', 'GET /app-api/bar/notice/list'],
    units: '公告：条；海报：张（infra 文件上传）', status: 'existing',
    boundary: '海报经文件上传存储，删除不可恢复（提示先用下架）；候选旧包无公告接口，工作台页与小程序接口拉取随 T5 部署生效（小程序已有静态兜底）。'
  },
  {
    id: 'rank-boards', title: '榜单（周榜/月榜）', miniProgram: '积分榜本周周榜与本月月榜、前三名领奖台、我的积分', adminArea: '赛事与积分（赛季/规则口径支持）',
    adminRoutePaths: ['/bar/competition', '/bar/rank-period'],
    interfaces: ['GET /bar/rankings?board=tier&period=week|month', 'GET /bar/rank-center'],
    units: '积分：分；名次：名', status: 'existing',
    boundary: '水卡榜已按店主口径下线；我的排名仅展示 rank-center 返回的当前段位与积分，不虚构期间名次。'
  },
  {
    id: 'member-profile', title: '会员资料', miniProgram: '查看个人资料与会员信息', adminArea: '商城会员资料',
    adminRoutePaths: ['/mall/member/user'],
    interfaces: ['现有商城会员页面/API；酒馆会员标签配置 API 未完整接入'],
    units: '会员：人；标签规则未接入', status: 'partial',
    boundary: '商城会员资料不代表酒馆钱包余额；标签配置与运营规则仍待接入。'
  },
  {
    id: 'member-tags', title: '会员标签与规则', miniProgram: '查看会员标签与分群', adminArea: '酒馆标签配置和运营规则',
    adminRoutePaths: [],
    interfaces: ['没有完整的酒馆会员标签读取、配置和规则 API'],
    units: '标签与规则（未接入）', status: 'not-integrated',
    boundary: '只作只读占位；不把商城会员资料页当作酒馆标签管理。'
  },
  {
    id: 'finance', title: '财务与对账', miniProgram: '订单付款与退款结果', adminArea: '酒馆营业额、成本、费用和对账',
    adminRoutePaths: [],
    interfaces: ['暂无完整酒馆财务汇总、费用和对账 API；shop-count 仅为订单统计'],
    units: '财务单位映射待接入；商城订单 payPrice / totalPrice：元；shop-count.todayRevenueFen：分', status: 'not-integrated',
    boundary: '不按参考页面推断营业日、净额、成本或利润。'
  },
  {
    id: 'inventory-ops', title: '库存流水、采购、供应商与盘点', miniProgram: '商品可售库存', adminArea: '库存变动、采购入库、供应商和盘点',
    adminRoutePaths: [],
    interfaces: ['商品 SKU 当前仅有库存余额字段；没有流水、采购、供应商或盘点 API'],
    units: '现有 SKU 余额：件；未接入流水与采购单位', status: 'not-integrated',
    boundary: '只作只读接入占位；当前无对应后台管理路由或写入口。'
  },
  {
    id: 'staff-writes', title: '店员写操作与核销', miniProgram: '店员工作台、订单处理和核销', adminArea: '员工侧写操作与核销记录',
    adminRoutePaths: [],
    interfaces: ['目前只有 APP GET context / orders / inventory；没有完整管理端写接口'],
    units: '订单：笔；核销数量按原商品或权益单位', status: 'not-integrated',
    boundary: '只读占位；不提供员工写入或核销按钮。'
  },
  {
    id: 'template-transfer', title: '模板转赠', miniProgram: '水卡或权益模板转赠', adminArea: '模板转赠申请与记录',
    adminRoutePaths: [],
    interfaces: ['没有完整模板转赠申请、结果和记录 API'],
    units: '转赠单位待接入，沿用原资产类型分别核对', status: 'not-integrated',
    boundary: '不将人工发放或资产流水当作模板转赠能力。'
  },
  {
    id: 'miniapp-decoration', title: '小程序运行时装修', miniProgram: '小程序首页与运行时页面', adminArea: '页面装修、发布与运行时配置',
    adminRoutePaths: [],
    interfaces: ['没有已接入的上水运行时装修与发布 API'],
    units: '页面 / 组件（未接入）', status: 'not-integrated',
    boundary: '不展示装修、发布或启用操作；本目录页本身不请求该类接口。'
  }
]

export function authorizedAdminLinks(
  item: Pick<ModuleCatalogItem, 'adminRoutePaths'>,
  visibleEntries: readonly VisibleAdminEntry[]
): AuthorizedAdminLink[] {
  const visibleByPath = new Map(visibleEntries.map((entry) => [entry.path, entry]))
  return item.adminRoutePaths.flatMap((path) => {
    const entry = visibleByPath.get(path)
    return entry ? [{ path: entry.path, label: entry.label }] : []
  })
}

export function alignModuleCatalog(
  catalog: readonly ModuleCatalogItem[],
  visibleEntries: readonly VisibleAdminEntry[]
) {
  return catalog.map((item) => ({ ...item, adminLinks: authorizedAdminLinks(item, visibleEntries) }))
}
