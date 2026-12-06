import request from '@/config/axios'
import type { BarDateTime } from './management'
import type { ScoreRule } from './competition'

/** 赛制规则与 competition.ts 的 ScoreRule 同形状（对应后端 BarScoreRuleDO 全列） */
export type DealerScoreRule = ScoreRule

/** 名次奖励规则（对应后端 BarRewardRuleDO 全列；字段名按 DO 实际列 assetItemId/assetAmount） */
export interface DealerRewardRule {
  id: number
  shopId: number
  seasonId: number
  formatCode: string
  rank: number
  assetType: string
  assetItemId: number
  assetAmount: number
  status: number
}

export interface DealerFormatVO { rule: DealerScoreRule; rewards: DealerRewardRule[] }

export const listDealerFormats = (shopId: number) => request.get<DealerFormatVO[]>({ url: '/bar/format/list', params: { shopId } })
export const upsertDealerFormat = (data: {
  shopId: number
  seasonId?: number
  formatCode: string
  formatName: string
  seatPoint?: number
  rebuyPoint?: number
  firstPoint?: number
  secondPoint?: number
  thirdPoint?: number
  firstWinPoint?: number
}) => request.post<number>({ url: '/bar/format/upsert', data })
export const upsertDealerReward = (data: {
  shopId: number
  seasonId?: number
  formatCode: string
  rank: number
  assetType: string
  itemId?: number
  amount: number
  status?: number
}) => request.post<number>({ url: '/bar/format/reward-upsert', data })
export const deleteDealerReward = (data: { id: number; shopId: number }) => request.post<boolean>({ url: '/bar/format/reward-delete', data })

/** 员工绑定（对应后端 BarStaffBindingDO；BaseDO 其余列不参与本页展示） */
export interface DealerStaffBinding {
  id: number
  shopId: number
  userId: number
  adminUserId: number
  roleType: string
  status: number
  createTime?: BarDateTime
}

export const listStaffBinds = (shopId: number) => request.get<DealerStaffBinding[]>({ url: '/bar/staff-bind/list', params: { shopId } })
export const upsertStaffBind = (data: { shopId: number; userId: number; adminUserId: number; roleType: 'DEALER' | 'STAFF'; status?: number }) => request.post<number>({ url: '/bar/staff-bind/upsert', data })
export const deleteStaffBind = (data: { id: number; shopId: number }) => request.post<boolean>({ url: '/bar/staff-bind/delete', data })

/** 名次奖励发放明细（审批通过返回的一部分） */
export interface DealerRewardLine { rank: number; assetType: string; itemId: number; amount: number; afterQty: number }
export interface DealerPlayerResult { userId: number; rank: number; scoreDelta: number; rewards: DealerRewardLine[] }
export interface DealerSettleResult { tournamentId: number; playerCount: number; totalPoints: number; players: DealerPlayerResult[] }

export const approveDealerSettle = (tournamentId: number, revision: string) => request.post<DealerSettleResult>({ url: '/bar/dealer/round/settle-approve', data: { tournamentId, revision } })
export const rejectDealerSettle = (tournamentId: number, revision: string) => request.post<boolean>({ url: '/bar/dealer/round/settle-reject', data: { tournamentId, revision } })
