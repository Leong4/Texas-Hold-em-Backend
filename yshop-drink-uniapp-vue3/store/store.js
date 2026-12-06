import { defineStore } from 'pinia'

import cookie from '@/utils/cookie'
import { navigateTo } from '@/utils/router'
import { onSessionCleared } from '@/utils/login-redirect'

// Registered once from init(): lets utils that clear storage on 401 (and cannot
// import the store) push the clear back into the reactive session state.
let sessionSyncRegistered = false
const registerSessionSync = store => {
	if (sessionSyncRegistered) {
		return
	}
	sessionSyncRegistered = true
	onSessionCleared(() => {
		store.token = ''
		store.member = {}
	})
}

export const useMainStore = defineStore('main', {
  state: () => ({
	store: {},
	cart: [],
	orderType: 'takein',
	address: {},
	addresses: {},
	member: {

	},
	shellTab:"home",
	// 2026-11-16：登录成功后若为「首次且资料不完整」，置为时间戳，由「我的」页消费后清零
	profilePromptAt: 0,
	openid:"",
	token:"",
	lang: 'zh-cn',
	location: {},
	mycoupon: {}
  }),
  getters: {
    isLogin(state) {
      // Storage is the session source of truth, but a Pinia getter is a cached
      // Vue computed: with no reactive dependency it is evaluated once per app
      // launch and then reused forever, freezing the launch-time answer (a token
      // that appears in storage afterwards — or one cleared by a 401 — would
      // never be seen). Track state.token so every store-driven session change
      // re-evaluates the read below.
      void state.token
      return !!cookie.get('accessToken')
    },
  },
  actions: {
	DEL_COUPON() {
	    	this.mycoupon = {}
	},
	SET_COUPON(coupon) {
	  	this.mycoupon = coupon
	},
	SET_ORDER_TYPE(type) {
	  	this.orderType = type
	},
	SET_MEMBER(member) {
		this.member = member
		cookie.set('userinfo', member)
	},
	SET_ADDRESS(address) {
		this.address = address
	},
	SET_ADDRESSES(addresses) {
		this.addresses = addresses
	},
	SET_STORE(store) {
		this.store = store
	},
	SET_CART(cart) {
		this.cart = cart
	},
	REMOVE_CART(state) {
		this.cart = []
	},
	setCookie(state, provider) {
		state.cookie = provider;
		uni.setStorage({
			key: 'cookieKey',
			data: provider
		});
	},
	SET_LOCATION(location) {
		this.location = location;
	},
	SET_SHELL_TAB(tab) {
		this.shellTab = tab;
	},
	SET_PROFILE_PROMPT_AT(value) {
		this.profilePromptAt = value;
	},
	SET_OPENID(openid) {
		this.openid = openid;
	},
	SET_TOKEN(token) {
		this.token = token;
		cookie.set('accessToken', token)
	},
	  
    setAccessToken(user) {
      // Keep the reactive token in sync with storage; isLogin depends on it.
      this.token = user
      cookie.set('accessToken', user)
      // return getUserInfo()
    },
    setSelectAddress(id) {
      const list = Array.isArray(this.addresses) ? this.addresses : []
      this.address = list.find(item => item.id == id) || {}
    },
    init() {
      const accessToken = cookie.get('accessToken')
      const userinfo = cookie.get('userinfo')
      if (accessToken) {
        this.token = accessToken
      }
      if (userinfo && typeof userinfo === 'object') {
        this.member = userinfo
      }
      registerSessionSync(this)
    },
    logout() {
      this.member = {}
      this.cart = []
      this.token = ''
      // #032：退出必须清空登录链路状态，否则换号登录复用旧 openid/引导记账导致循环失败
      this.openid = ''
      this.profilePromptAt = 0
      cookie.remove('accessToken')
      cookie.remove('userinfo')
      try { uni.removeStorageSync('userinfo'); uni.removeStorageSync('accessToken') } catch (_error) { /* 忽略 */ }
      navigateTo('/pages-user/login/login')
    },
  },
})
