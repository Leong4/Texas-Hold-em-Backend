import request from '@/config/axios'

export interface ShopPageReqVO extends PageParam {
  name?: string | null
  mobile?: string | null
  image?: string | null
  images?: string | null
  address?: string | null
  addressMap?: string | null
  lng?: string | null
  lat?: string | null
  distance?: number | null
  minPrice?: number | null
  deliveryPrice?: number | null
  notice?: string | null
  status?: number | null
  adminId?: string | null
  uniprintId?: string | null
  createTime?: string[] | null
  startTime?: string[] | null
  endTime?: string[] | null
  shopId?: number | null
}

export interface ShopVO {
  id: number
  name: string
  mobile: string
  image: string
  images: string[]
  address: string
  addressMap: string
  lng: string
  lat: string
  distance: number
  minPrice: number
  deliveryPrice: number
  notice: string
  status: number
  adminId: string[]
  uniprintId: string
  startTime: Date
  endTime: Date
  balance?: number | null
  createTime?: Date | string | null
}

export type ShopCreateReqVO = Omit<ShopVO, 'id' | 'createTime'>
export type ShopUpdateReqVO = Omit<ShopVO, 'createTime'>

export const getShopList = async () => {
  return await request.get({ url: `/store/shop/list` })
}

// 查询门店管理列表
export const getShopPage = async (params: ShopPageReqVO) => {
  return await request.get({ url: `/store/shop/page`, params })
}

// 查询门店管理详情
export const getShop = async (id: number): Promise<ShopVO> => {
  return await request.get({ url: `/store/shop/get?id=` + id })
}

// 新增门店管理
export const createShop = async (data: ShopCreateReqVO) => {
  return await request.post({ url: `/store/shop/create`, data })
}

// 修改门店管理
export const updateShop = async (data: ShopUpdateReqVO) => {
  return await request.put({ url: `/store/shop/update`, data })
}

// 删除门店管理
export const deleteShop = async (id: number) => {
  return await request.delete({ url: `/store/shop/delete?id=` + id })
}

// 导出门店管理 Excel
export const exportShop = async (params) => {
  return await request.download({ url: `/store/shop/export-excel`, params })
}
