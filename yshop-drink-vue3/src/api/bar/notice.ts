import request from '@/config/axios'

export interface NoticeItem {
  id: number
  shopId: number
  title: string
  kicker: string
  img: string
  sortNo: number
  status: number
  createTime?: number
}

export const getNoticeAdminList = (shopId: number) =>
  request.get<NoticeItem[]>({ url: '/bar/notice/admin-list', params: { shopId } })

export interface NoticeSaveReq {
  shopId: number
  id?: number
  title: string
  kicker?: string
  img: string
  sortNo?: number
  status?: number
}

export const createNotice = (data: NoticeSaveReq) => request.post<number>({ url: '/bar/notice/create', data })

export const updateNotice = (data: NoticeSaveReq) => request.put<boolean>({ url: '/bar/notice/update', data })

export const deleteNotice = (shopId: number, id: number) =>
  request.delete<boolean>({ url: '/bar/notice/delete', params: { shopId, id } })
