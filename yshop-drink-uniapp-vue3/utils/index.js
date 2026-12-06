import stringify from '@/utils/querystring'

import router from './router'
import cookie from './cookie'
export { handleLoginFailure, rememberLoginRedirect, restoreAfterLogin } from './login-redirect'
// parseUrl 实现已下沉到 ./url（断开 index↔router 循环依赖）；此处转发导出保持旧引用兼容
export { parseUrl } from './url'

const toAuth = () => {
  uni.showToast({
    title: '暂未开放',
    icon: 'none',
    duration: 2000,
  })
}

export default {
  install: (app, options) => {
    // 在这里编写插件代码
    // 注入一个全局可用的 $translate() 方法
    app.config.globalProperties.$yrouter = router
    app.config.globalProperties.$cookie = cookie
    app.config.globalProperties.$toAuth = toAuth
    app.config.globalProperties.$onClickLeft = () => {
      router.back()
	  //uni.navigateBack()
	  //const mypage = getCurrentPages()
	  //console.log('mypage:',mypage)
    }

    // #ifdef H5
    app.config.globalProperties.$platform = 'h5'
    // #endif

    // #ifdef APP-PLUS
    // app端
    app.config.globalProperties.$platform = 'app'
    // #endif

    // #ifdef MP-WEIXIN
    app.config.globalProperties.$platform = 'routine'
    // #endif
  },
}
