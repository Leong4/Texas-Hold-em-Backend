import request from '@/config/axios'

export interface BarManagementContext {
  shops: Array<{ id: number; name: string; mallShopId?: number | null }>
  permissions: string[]
  globalSchedule: boolean
}

export const getManagementContext = () =>
  request.get<BarManagementContext>({ url: '/bar/management-context' })

export type BarDateTime = number | string | number[] | null
export interface BarSeason {
  id: number
  shopId: number
  name: string
  status: number
  startTime: BarDateTime
  endTime: BarDateTime
}
export const getSeasons = (shopId: number) =>
  request.get<BarSeason[]>({ url: '/bar/season/list', params: { shopId } })

export interface BarSchedule {
  enabled: boolean
  cron: string
  nextFireTime?: BarDateTime
}
export const getSchedule = (shopId: number) =>
  request.get<BarSchedule>({ url: '/bar/task/schedule', params: { shopId } })
export const saveSchedule = (data: { enabled: boolean; cron: string }) =>
  request.post<boolean>({ url: '/bar/task/schedule', data })
export const getClosedDays = (shopId: number, seasonId: number) =>
  request.get<Array<number[] | string>>({ url: '/bar/task/closed-days', params: { shopId, seasonId } })
export const settleDay = (shopId: number, date: string) =>
  request.post<number>({ url: '/bar/task/daily-settle', params: { shopId, date } })

export interface BarOrderGrant {
  orderId: string
  shopId: number
  userId: number
  planJson: string | null
  autoAllowed: boolean | null
  status: string
  lastError: string | null
  updateTime: BarDateTime
}
export const getOrderGrant = (orderId: string, shopId: number) =>
  request.get<BarOrderGrant | null>({ url: '/bar/order-grant/status', params: { orderId, shopId } })
export const triggerOrderGrant = (orderId: string, shopId: number) =>
  request.post<number>({ url: '/bar/order-grant/trigger', data: { orderId, shopId } })
