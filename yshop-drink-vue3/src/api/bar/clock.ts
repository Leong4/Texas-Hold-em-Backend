import request from '@/config/axios'

/** 盲注时钟云同步（升盲 GOAL）：模板 / 设备配对 / 场次监控 */

export interface ClockLevelVO {
  levelNo: number
  smallBlind: number
  bigBlind: number
  ante: number
  durationSec: number
  isBreak?: boolean
  note?: string | null
}

export interface ClockTemplateVO {
  id: number
  code: string
  name: string
  autoAdvance: boolean
  status: 0 | 1 | 2
  version: number
  levelCount?: number
  remark?: string | null
  updateTime?: string | null
  levels?: ClockLevelVO[]
}

export interface ClockDeviceVO {
  id: number
  deviceNo: string
  name: string | null
  tableId: number | null
  tableCode: string | null
  tableName: string | null
  status: 0 | 1 | 2
  appVersion?: string | null
  online?: boolean
  lastSeenAt?: string | null
  currentSession?: { sessionId: number; status: number; templateCode: string; elapsedSec: number }
}

export interface ClockLiveVO {
  sessionId: number
  tableId: number | null
  tableCode: string | null
  tableName: string | null
  templateCode: string
  templateName: string | null
  templateVersion: number
  status: number
  levelIndex: number
  levelTotal: number
  smallBlind: number | null
  bigBlind: number | null
  ante: number | null
  isBreak: boolean
  levelRemainingSec: number
  elapsedSec: number
  minuteNo: number
  autoAdvance: boolean
  startedAt: string | null
  updatedAt: string | null
}

// ---------- 模板 ----------

export const listClockTemplates = (shopId: number, status?: number) =>
  request.get<ClockTemplateVO[]>({ url: '/bar/clock/template/list', params: { shopId, status } })

export const getClockTemplate = (shopId: number, id: number) =>
  request.get<ClockTemplateVO>({ url: '/bar/clock/template/get', params: { shopId, id } })

export const createClockTemplate = (data: {
  shopId: number; code: string; name: string; autoAdvance: boolean; levels: ClockLevelVO[]; remark?: string
}) => request.post<number>({ url: '/bar/clock/template/create', data })

export const updateClockTemplate = (data: {
  shopId: number; id: number; name: string; autoAdvance: boolean; levels: ClockLevelVO[]; remark?: string
}) => request.put<boolean>({ url: '/bar/clock/template/update', data })

export const setClockTemplateStatus = (shopId: number, id: number, status: 0 | 1 | 2) =>
  request.put<boolean>({ url: '/bar/clock/template/status', data: { shopId, id, status } })

export const deleteClockTemplate = (shopId: number, id: number) =>
  request.delete<boolean>({ url: '/bar/clock/template/delete', params: { shopId, id } })

// ---------- 设备 ----------

export const createClockPairCode = (data: { shopId: number; tableId: number; deviceName?: string }) =>
  request.post<{ code: string; expireSeconds: number; replaceExisting: boolean }>({
    url: '/bar/clock/device/pair-code', data,
  })

export const listClockDevices = (shopId: number) =>
  request.get<ClockDeviceVO[]>({ url: '/bar/clock/device/list', params: { shopId } })

export const setClockDeviceStatus = (shopId: number, id: number, status: 0 | 1 | 2) =>
  request.put<boolean>({ url: '/bar/clock/device/status', data: { shopId, id, status } })

export const unbindClockDevice = (shopId: number, id: number) =>
  request.delete<boolean>({ url: '/bar/clock/device/delete', params: { shopId, id } })

// ---------- 场次 ----------

export const listClockLive = (shopId: number) =>
  request.get<ClockLiveVO[]>({ url: '/bar/clock/session/live/list', params: { shopId } })

export const stopClockSession = (shopId: number, sessionId: number) =>
  request.post<boolean>({ url: '/bar/clock/session/stop', data: { shopId, sessionId } })
