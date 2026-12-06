import request from '@/config/axios'

export interface UserPageReqVO extends PageParam {
  username?: string | null
  realName?: string | null
  nickname?: string | null
  mobile?: string | null
  phone?: string | null
  createTime?: string[]
  loginType?: string | null
}

export interface UserBaseVO {
  username?: string | null
  realName?: string | null
  nickname?: string | null
  avatar?: string | null
  mobile?: string | null
  addIp?: string | null
  nowMoney?: number | null
  brokeragePrice?: number | null
  integral?: number | null
  status?: number | null
  isPromoter?: number | null
  payCount?: number | null
  spreadCount?: number | null
  addres?: string | null
  adminid?: number | null
  loginType?: string | null
  wxProfile?: unknown
  birthday?: string | null
  loginIp?: string | null
  lastIp?: string | null
  level?: number | null
  spreadUid?: number | null
  cardId?: string | null
}

export interface UserVO extends UserBaseVO {
  id: number
  createTime?: Date | string | null
}

export interface UserCreateReqVO extends UserBaseVO {
  password?: string | null
  mark?: string | null
  partnerId?: number | null
  groupId?: number | null
  signNum: number
  level: number
  spreadUid?: number | null
  spreadTime?: Date | string | null
  userType: string
}

export interface UserUpdateReqVO extends UserBaseVO {
  id: number
  password?: string | null
  mark?: string | null
  partnerId?: number | null
  groupId?: number | null
  signNum?: number | null
  spreadTime?: Date | string | null
  userType?: string | null
}

// 查询用户列表
export const getUserPage = async (params: UserPageReqVO) => {
  return await request.get({ url: `/member/user/page`, params })
}

// 查询用户详情
export const getUser = async (id: number): Promise<UserVO> => {
  return await request.get({ url: `/member/user/get?id=` + id })
}

// 新增用户
export const createUser = async (data: UserCreateReqVO) => {
  return await request.post({ url: `/member/user/create`, data })
}

// 修改用户
export const updateUser = async (data: UserUpdateReqVO) => {
  return await request.put({ url: `/member/user/update`, data })
}

// 修改余额
export interface UserUpdateMoneyReqVO {
  id: number
  ptype?: number
  money: string
  itype?: number
  integral: string
}

export const updateMony = async (data: UserUpdateMoneyReqVO) => {
  return await request.put({ url: `/member/user/updateMony`, data })
}

// 删除用户
export const deleteUser = async (id: number) => {
  return await request.delete({ url: `/member/user/delete?id=` + id })
}

// 导出用户 Excel
export const exportUser = async (params) => {
  return await request.download({ url: `/member/user/export-excel`, params })
}
