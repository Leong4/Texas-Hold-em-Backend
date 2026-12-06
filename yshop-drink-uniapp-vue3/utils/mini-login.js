import { userAuthSession } from '@/api/auth'
import { VUE_APP_API_URL } from '@/config'

let pendingMiniLogin = null

export function getWechatMiniLoginSession() {
	if (typeof VUE_APP_API_URL !== 'string' || !VUE_APP_API_URL.trim()) {
		return Promise.resolve(null)
	}
	if (pendingMiniLogin) return pendingMiniLogin

	pendingMiniLogin = Promise.resolve()
		.then(() => uni.login({ provider: 'weixin' }))
		.then(result => {
			if (!result || !result.code) return null
			return userAuthSession({ code: result.code })
		})
		.then(data => data && typeof data.openId === 'string' && data.openId.trim() ? data : null)
		.catch(() => {
			console.warn('[auth] 小程序静默登录失败')
			return null
		})
		.finally(() => {
			pendingMiniLogin = null
		})

	return pendingMiniLogin
}
