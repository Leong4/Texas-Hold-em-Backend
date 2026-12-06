// 全站身份展示统一口径（v4 提示词 §5）：昵称脱敏 + 头像回退。
// 手机号只用于登录鉴权，绝不进入渲染层；昵称缺失/形似号码时回退「微信用户」。

const PHONE_RE = /^1[3-9]\d{9}$/

/** 形似手机号的昵称（短信自动注册历史数据）在渲染层一律回退。 */
export function isPhoneLike(name) {
  return typeof name === 'string' && PHONE_RE.test(name.trim())
}

/** 渲染用昵称：真实微信昵称优先；缺失/形似号码 → 「微信用户」。 */
export function displayNickname(nickname) {
  const name = typeof nickname === 'string' ? nickname.trim() : ''
  if (!name || isPhoneLike(name)) return '微信用户'
  return name
}

/** 渲染用头像：真实微信头像优先；缺失 → 品牌中性默认头像资产。 */
export const DEFAULT_AVATAR = '/static/brand/avatar-default.png'
export function displayAvatar(avatar) {
  const url = typeof avatar === 'string' ? avatar.trim() : ''
  return url || DEFAULT_AVATAR
}
