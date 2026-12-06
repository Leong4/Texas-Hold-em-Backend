import request from '@/config/axios'
import type { BarDateTime } from './management'
export interface Seat { seatNo: number; status: number; userId: number | null; nickname: string | null; seatTime: BarDateTime }
export interface BarTable { id: number; tableCode: string; name: string; status: number; seats: Seat[]; seatConfigWarning?: string | null }
export const getTables = (shopId: number) => request.get<BarTable[]>({ url: '/bar/tables', params: { shopId } })
export const createTableQr = (shopId: number, tableId: number) => request.get<{ token: string }>({ url: '/bar/table/qr', params: { shopId, tableId } })
/** seatNo=0 为整桌自动选座码；1-9 为对应座位的长期入座码（后端校验座位必须存在） */
export const createAdmissionQr = (shopId: number, tableId: number, seatNo = 0) => request.get<{ token: string }>({ url: '/bar/table/admission-qr', params: { shopId, tableId, seatNo } })
/** 座位码微信真太阳码：扫出的码由微信直接打开小程序入座页（返回 scene/page 与 JPEG base64） */
export const getAdmissionWxacode = (shopId: number, tableId: number, seatNo: number) =>
  request.get<{ scene: string; page: string; imageBase64: string }>({ url: '/bar/table/admission-wxacode', params: { shopId, tableId, seatNo } })
export const clearTable = (shopId: number, tableId: number) => request.post<boolean>({ url: '/bar/table/clear', params: { shopId, tableId } })
export const deleteTable = (shopId: number, tableId: number) => request.delete<boolean>({ url: '/bar/table/manage/delete', params: { shopId, tableId } })

/** 桌台管理：新增/修改（座位数1-9，有人入座禁调座位数） */
export const upsertTable = (data: {
  shopId: number
  tableId?: number
  tableCode: string
  name: string
  seatCount: number
}) => request.post<number>({ url: '/bar/table/manage/upsert', data })
