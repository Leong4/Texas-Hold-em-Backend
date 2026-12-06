import request from '@/config/axios'

export type BarAssetType = 'BALANCE' | 'DRINK_CARD' | 'TICKET' | 'CHIP' | 'FRAGMENT'

export interface SkuGrantVO {
  id: number
  shopId: number
  productId: number
  assetType: BarAssetType
  itemId: number
  qty: number
}

export interface TicketItemVO {
  id: number
  name: string
}

export interface OrderGrantSettingsVO {
  shopId: number
  autoEnabled: boolean
}

export const getSkuGrantList = (params: { shopId: number; productId?: number }) =>
  request.get<SkuGrantVO[]>({ url: '/bar/sku-grant/list', params })

export const upsertSkuGrant = (data: {
  shopId: number
  productId: number
  assetType: BarAssetType
  itemId: number
  qty: number
}) => request.post<number>({ url: '/bar/sku-grant/upsert', data })

export const deleteSkuGrant = (params: { id: number; shopId: number }) =>
  request.delete<boolean>({ url: '/bar/sku-grant/delete', params })

export const getOrderGrantSettings = (shopId: number) =>
  request.get<OrderGrantSettingsVO>({ url: '/bar/order-grant/settings', params: { shopId } })

export const setOrderGrantSettings = (data: OrderGrantSettingsVO) =>
  request.post<boolean>({ url: '/bar/order-grant/settings', data })

export const getTicketItems = (shopId: number) =>
  request.get<TicketItemVO[]>({ url: '/bar/ticket-items', params: { shopId } })
