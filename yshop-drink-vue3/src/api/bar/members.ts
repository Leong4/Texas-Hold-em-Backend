import request from '@/config/axios'

export type BarAssetType = 'BALANCE' | 'DRINK_CARD' | 'TICKET' | 'CHIP' | 'FRAGMENT'

export interface BarMember {
  id: number
  nickname: string
  status: number
  mobile?: string
}

export interface BarPage<T> {
  list: T[]
  total: number
}

export interface BarTicketBalance {
  itemId: number
  name: string
  qty: number
}

export interface BarWallet {
  balanceFen: number
  drinkCardTenths: number
  chip: number
  fragment: number
  tickets: BarTicketBalance[]
}

export interface BarAssetFlow {
  id: number
  assetType: BarAssetType
  itemId: number
  itemName: string | null
  delta: number
  afterQty: number
  bizType: string
  bizId: number | null
  requestId: string | null
  remark: string | null
  createTime: string | number | number[] | null
}

export interface BarScoreFlow {
  id: number
  shopId: number
  userId: number
  seasonId: number
  delta: number
  requestedDelta: number | null
  afterScore: number
  bizType: string
  bizId: number | null
  reason: string | null
  bizDate: string | number[] | null
  createTime: string | number | number[] | null
}

export interface BarTicketItem {
  id: number
  name: string
}

export const searchMembers = (shopId: number, nickname: string) =>
  request.get<BarMember[]>({ url: '/bar/member/search', params: { shopId, nickname } })

export const getMemberWallet = (shopId: number, userId: number) =>
  request.get<BarWallet>({ url: '/bar/member/wallet', params: { shopId, userId } })

export const getMemberAssetRecords = (params: {
  shopId: number
  userId: number
  pageNo: number
  pageSize: number
}) => request.get<BarPage<BarAssetFlow>>({ url: '/bar/member/asset-records', params })

export const getMemberScoreRecords = (params: {
  shopId: number
  userId: number
  pageNo: number
  pageSize: number
}) => request.get<BarPage<BarScoreFlow>>({ url: '/bar/member/score-records', params })

export const listBarTicketItems = (shopId: number) =>
  request.get<BarTicketItem[]>({ url: '/bar/ticket-items', params: { shopId } })

export const grantMemberAsset = (data: {
  shopId: number
  userId: number
  assetType: BarAssetType
  itemId: number
  qty: number
  bizType: 'ADJUST'
  remark: string
  requestId: string
}) => request.post<number>({ url: '/bar/asset/grant', data })
