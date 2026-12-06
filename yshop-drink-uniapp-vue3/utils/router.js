import { parseUrl } from '@/utils/url'

export function navigateTo(location, complete, fail, success) {
  uni.navigateTo({
    url: parseUrl(location),
    complete,
    fail,
    success,
  })
}

export function replace(location, complete, fail, success) {
  uni.redirectTo({
    url: parseUrl(location),
    complete,
    fail,
    success,
  })
}

export function reLaunch(location, complete, fail, success) {
  uni.reLaunch({
    url: parseUrl(location),
    complete,
    fail,
    success,
  })
}

export function go(delta) {
  uni.navigateBack({
    delta,
  })
}

export function back() {
	const mypage = getCurrentPages()
	if(mypage.length == 1) {
		// #017 B 级：tab 已合并进 shell 单页
		uni.reLaunch({ url: '/pages/shell/shell' })
		return
	}
  uni.navigateBack({
    delta: 1,
    success: function (e) {},
    fail: function (e) {
		console.log('aaaa:')
		
	},
  })
}

export function switchTab(location, complete, fail, success) {
  // #017 B 级：tab 已合并进 shell 单页；reLaunch 恢复上次/默认 tab
  uni.reLaunch({
    url: '/pages/shell/shell',
    complete,
    fail,
    success,
  })
}

export default {
  back,
  navigateTo,
  replace,
  reLaunch,
  switchTab,
}
