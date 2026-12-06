import api from './api'

/**
 * 会员资料分步保存（昵称/头像/生日/性别/手机号；仅提交需要修改的字段）。
 * 注意：必须放在主包 api/ 下——components/bar/BarExperience 是主包组件，
 * 不能引用 pages-user 分包内的模块（小程序启动时分包未加载 → Component not found）。
 */
export function updateMemberProfile(data) {
  return api.post('/member/user/update-nickname', data, { login: true })
}
