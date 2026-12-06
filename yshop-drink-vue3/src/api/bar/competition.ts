import request from '@/config/axios'
import type { BarDateTime, BarSeason } from './management'
import type { BarPage } from './members'

export interface Season extends BarSeason { inheritRatio: number; inheritCap: number }
export const listSeasons = (shopId: number) => request.get<Season[]>({ url: '/bar/season/list', params: { shopId } })
export const createSeason = (data: { shopId: number; name: string; startTime: number; endTime: number; inheritRatio: number; inheritCap: number }) => request.post<number>({ url: '/bar/season/create', data })
export const endSeason = (shopId: number, id: number) => request.post<boolean>({ url: '/bar/season/end', params: { shopId, id } })
export interface ScoreRule {
  id: number
  shopId: number
  seasonId: number
  formatCode: string
  formatName: string
  seatPoint: number
  rebuyPoint: number
  firstPoint: number
  secondPoint: number
  thirdPoint: number
  firstWinPoint: number
  status: number
  /** 计分日（内测 #012）：SUN..SAT 或 DATE:yyyy-MM-dd；null=未指定 */
  scoreDay?: string | null
  /** 计分时间 HH:mm；null=未指定 */
  scoreTime?: string | null
}
export type RuleInput = Omit<ScoreRule, 'id' | 'status'>
export const listRules = (shopId: number) => request.get<ScoreRule[]>({ url: '/bar/rule/list', params: { shopId } })
export const saveRule = (data: RuleInput) => request.post<number>({ url: '/bar/rule/upsert', data })
export const deleteRule = (shopId: number, id: number) =>
  request.post<boolean>({ url: '/bar/rule/delete', params: { shopId, id } })
export interface Tournament { id: number; shopId: number; seasonId: number; name: string; formatCode: string; startTime: BarDateTime; status: number; ruleSnapshot: string; resultJson: string | null; approvalState?: 'NONE' | 'PENDING' | 'REJECTED'; revision?: string | null }
export const listTournaments = (params: { shopId: number; pageNo: number; pageSize: number; status?: number }) => request.get<BarPage<Tournament>>({ url: '/bar/tournament/list', params })
export const getTournament = (id: number) => request.get<Tournament>({ url: '/bar/tournament/get', params: { id } })
export const createTournament = (data: { shopId: number; name: string; formatCode: string; startTime: number }) => request.post<number>({ url: '/bar/tournament/create', data })
export const voidTournament = (id: number) => request.post<boolean>({ url: '/bar/tournament/void', params: { id } })
export interface SettlementItem { userId: number; seatCount: 1; rebuyCount: number; rank: number | null }
export const settleTournament = (tournamentId: number, items: SettlementItem[]) => request.post<{ users: number; totalPoints: number }>({ url: '/bar/tournament/settle', data: { tournamentId, items } })
export const adjustScore = (data: { shopId: number; userId: number; seasonId: number; delta: number; reason: string }) => request.post<number>({ url: '/bar/score/adjust', data })
