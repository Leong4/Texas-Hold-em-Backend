/**
 * A5 订单稳定状态码（与后端 StoreOrderStatusCode 枚举同批维护）。
 *
 * 管理端按钮只允许按 statusCode 判断；statusStr 中文仅作展示。
 * 旧后端响应缺 statusCode 时，用 LEGACY_LABEL_CODE 反查回退，
 * 保证前后端分批部署期间按钮不消失、不误出现。
 */
export const ORDER_STATUS_CODES = [
  'DELETED',
  'UNPAID',
  'PAID_UNSHIPPED',
  'SHIPPED',
  'TO_REVIEW',
  'COMPLETED',
  'REFUNDING',
  'PARTIAL_REFUNDED',
  'REFUNDED',
  'UNKNOWN',
] as const

export type OrderStatusCode = (typeof ORDER_STATUS_CODES)[number]

const LEGACY_LABEL_CODE: Record<string, OrderStatusCode> = {
  '已删除': 'DELETED',
  '未支付': 'UNPAID',
  '未发货': 'PAID_UNSHIPPED',
  '待收货': 'SHIPPED',
  '待评价': 'TO_REVIEW',
  '已完成': 'COMPLETED',
  '退款中': 'REFUNDING',
  '部分退款': 'PARTIAL_REFUNDED',
  '已退款': 'REFUNDED',
}

export function isOrderStatusCode(value: unknown): value is OrderStatusCode {
  return typeof value === 'string' && (ORDER_STATUS_CODES as readonly string[]).includes(value)
}

export function statusCodeOf(row: { statusCode?: unknown, statusStr?: unknown } | null | undefined): OrderStatusCode {
  if (row && isOrderStatusCode(row.statusCode)) return row.statusCode
  const label = row && typeof row.statusStr === 'string' ? row.statusStr.trim() : ''
  return LEGACY_LABEL_CODE[label] ?? 'UNKNOWN'
}
