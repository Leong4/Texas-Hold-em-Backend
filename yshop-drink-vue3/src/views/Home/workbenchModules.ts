// Organize existing operations around the customer mini program; do not grant routes or permissions.
export interface WorkbenchEntry {
  path: string
  label: string
  icon: string
  description: string
  barPermissions?: string[]
}

export interface WorkbenchModule {
  id: string
  title: string
  customerArea: string
  entries: WorkbenchEntry[]
}

export const workbenchModules: WorkbenchModule[] = [
  {
    id: 'menu', title: '菜单点单', customerArea: '小程序 · 菜单',
    entries: [
      { path: '/mall/product/store-product', label: '商品与水卡兑换价', icon: 'ep:goods', description: '管理商品、规格、库存、上下架、水卡兑换价和套餐权益配置。' }
    ]
  },
  {
    id: 'orders', title: '订单与权益', customerArea: '小程序 · 订单',
    entries: [
      { path: '/mall/order/store-order', label: '订单管理', icon: 'ep:list', description: '查看顾客订单与现有履约、退款状态。' },
    ]
  },
  {
    id: 'watercards', title: '水卡管理', customerArea: '小程序 · 水卡',
    entries: [
      { path: '/bar/members', label: '人工发放与资产流水', icon: 'ep:wallet', description: '选择会员，核对钱包后发放水卡、入场券并查询资产流水；写入单独授权。', barPermissions: ['bar:asset:read'] },
      { path: '/bar/fulfillment', label: '套餐自动赠送记录', icon: 'ep:present', description: '核对买套餐自动赠送的水卡或入场券及发放结果；设置在商品的套餐赠送窗口。', barPermissions: ['bar:asset:read'] }
    ]
  },
  {
    id: 'grants', title: '发券管理', customerArea: '小程序 · 优惠券 / 入场券',
    entries: [
      { path: '/mall/coupons', label: '优惠券设置与发放', icon: 'ep:ticket', description: '设置抵扣优惠券、定向发放与领取记录；与入场券分别管理。' }
    ]
  },
  {
    id: 'tables', title: '牌桌与入座', customerArea: '小程序 · 店内牌桌 / 扫码',
    entries: [
      { path: '/bar/tables', label: '牌桌座位与桌码', icon: 'ep:full-screen', description: '查看本店各桌座位，管理入座桌码及有权限的清桌。', barPermissions: ['bar:table:write'] }
    ]
  },
  {
    id: 'ranks', title: '榜单与赛季', customerArea: '小程序 · 上水榜单 / 我的段位',
    entries: [
      { path: '/bar/competition', label: '赛季、赛事与积分', icon: 'ep:trophy', description: '维护赛季、计分规则与赛事；各项操作仍按权限执行。', barPermissions: ['bar:season:read', 'bar:rule:read', 'bar:tournament:read', 'bar:score:read'] },
      { path: '/bar/rank-period', label: '榜单管理', icon: 'ep:medal', description: '按周/月/年/总查询周期榜单，配置营业日切分点等周期规则（只影响新周期）。', barPermissions: ['bar:rank-period:read'] },
      { path: '/bar/settlement', label: '营业日结', icon: 'ep:calendar', description: '核对已结营业日及有权限的积分日结。', barPermissions: ['bar:score:read'] }
    ]
  },
  {
    id: 'member', title: '会员与仓库', customerArea: '小程序 · 我的 / 水卡 / 仓库',
    entries: [
      { path: '/mall/member/user', label: '会员资料', icon: 'ep:user', description: '查看现有商城会员资料；不与酒馆资产账本混算。' }
    ]
  },
  {
    id: 'settings', title: '基础配置', customerArea: '运营支撑',
    entries: [
      { path: '/mall/shop', label: '本店资料', icon: 'ep:notebook', description: '管理现有商城门店资料；酒馆映射与员工范围仍需核对。' },
      { path: '/shop/web-print', label: '打印机管理', icon: 'ep:postcard', description: '进入已授权的打印设备管理。' },
      { path: '/pay/merchant-details', label: '支付管理', icon: 'ep:money', description: '进入已授权的支付配置；不能代替真实支付验收。' },
      { path: '/message/wechat-template', label: '消息管理', icon: 'ep:message', description: '进入已授权的消息模板管理。' },
      { path: '/bar/staff', label: '店员账号管理', icon: 'ep:avatar', description: '创建店员账号并选择权限角色（可给全权限），或停用、启用店员登录。' }
    ]
  }
]
