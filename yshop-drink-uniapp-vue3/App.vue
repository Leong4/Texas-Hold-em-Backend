<script setup>
import { onHide,onLaunch,onShow } from '@dcloudio/uni-app'
import { storeToRefs } from 'pinia'
import { useMainStore } from '@/store/store'
const main = useMainStore()
import { isWeixin,parseQuery } from '@/utils/util'
import cookie from '@/utils/cookie'
import {
  wechatAuth
} from '@/api/auth'
import { getWechatMiniLoginSession } from '@/utils/mini-login'
import { APP_ID } from '@/config'

onLaunch(() => {
	console.log('App Launch')
	// 冷启动从本地恢复会话，避免 Pinia 空态导致登录态丢失
	main.init()
	// #ifdef MP-WEIXIN
	// 冷启动静默登录一次；已有 token 则跳过
	if (!main.isLogin) {
		wechatMiniLogin()
	}
	// #endif
})

onShow(() => {
    console.log('App Show')
   
	// #ifdef H5
	if(isWeixin()){
		oAuth()
	}
	// #endif
	// #ifdef MP-WEIXIN
	// 仅在 token 失效/未登录时再静默登录，避免每次 onShow 都强制登录
	if (!main.isLogin) {
		wechatMiniLogin()
	}
	// #endif
})

onHide(() => {
   console.log('App Hide')
})



const wechatMiniLogin = () => {
	return getWechatMiniLoginSession().then(data => {
		// A user may finish an explicit login while the silent session request is pending.
		if (main.isLogin) return null
		if (!data) {
			main.SET_OPENID('')
			return null
		}
		main.SET_OPENID(data.openId)
		if (Object.prototype.hasOwnProperty.call(data, 'userInfo') && data.accessToken) {
			main.SET_MEMBER(data.userInfo)
			main.SET_TOKEN(data.accessToken)
		}
		return data
	}).catch(() => {
		console.warn('[auth] 小程序静默登录失败')
		return null
	})
}

const getAuthUrl = (appId) => {
	  // #ifdef H5
	  // #endif
	  cookie.set('redirect', window.location.href)
	  const url = `${location.origin}/h5/#/pages/index/index`
	  cookie.set('index_url',url)
	  let redirect_uri = encodeURIComponent(url)
	
	  const state = 'STATE'
	  return `https://open.weixin.qq.com/connect/oauth2/authorize?appid=${appId}&redirect_uri=${redirect_uri}&response_type=code&scope=snsapi_userinfo&state=STATE#wechat_redirect`
 }
 
const oAuth = async() => {
	  const WX_AUTH = 'wx_auth'
	  return new Promise((resolve, reject) => {
		if (!APP_ID) {
		  // 公众号登录需要由发布环境明确注入 appid；未配置时保持当前页面。
		  resolve()
		  return
		}
		const accessToken = uni.getStorageSync('accessToken');
		if (cookie.has('wx_auth') && accessToken && main.isLogin) {
		  reject()
		  return
		}
		const { code } = parseQuery()
		if (!code) {
		  //公众号appid
		  const appid = APP_ID;
		  location.href = getAuthUrl(appid)
		  return
		} else {
		 auth(code)
		}
		resolve()
	  }).catch(error => {
		void error
	  })
}

const auth = async(code) => {
	let data = await wechatAuth({'code':code})
	cookie.set('wx_auth', code)
	if (data) {
		main.SET_OPENID(data.openId)
		main.SET_MEMBER(data.userInfo);
		main.SET_TOKEN(data.accessToken);
		
	
	}

}



</script>

<style lang="scss">
@import '~@/static/style/app.scss';
@import '~@/static/style/brand-page.scss';

/* 全局页面根底色=夜幕黑红（2026-11-10 店主反馈：退出工作台过渡动画白闪）。
   pages.json 的 backgroundColor 只管下拉/窗口露底，路由转场期间露出的是 page 元素本身，
   微信默认白底；此规则让所有页面（含非 bar 页）转场全程保持品牌底色。 */
/* #ifdef MP-WEIXIN */
page {
  background-color: #19090d;
}
/* #endif */
</style>
