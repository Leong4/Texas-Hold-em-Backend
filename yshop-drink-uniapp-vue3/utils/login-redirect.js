import cookie from './cookie.js'
import { useMainStore } from '@/store/store'

const LOGIN_REDIRECT_KEY = 'login_redirect'

// Only pages enabled in pages.json may be used as saved login destinations.
// Dormant source files stay available for future opt-in but cannot be restored.
const ALLOWED_ROUTES = new Set([
  '/pages/index/index',
  '/pages/menu/menu',
  '/pages/order/order',
  '/pages/mine/mine',
  '/pages-checkout/pay/pay',
  '/pages-checkout/remark/remark',
  '/pages-checkout/packages/index',
  '/pages-order/orders/orders',
  '/pages-order/orders/detail',
  '/pages-order/orders/refund',
  '/pages-user/login/login',
  '/pages-user/login/logout',
  '/pages-user/mine/userinfo',
  '/pages-user/mine/content',
  '/pages/ranks/index',
  '/pages-bar/tables/index',
  '/pages-bar/records/index',
  '/pages-bar/warehouse/index',
  '/pages-bar/scan/index',
  '/pages-bar/staff/index',
  '/pages-bar/dealer/index',
  '/pages-bar/notice/index',
])

const TAB_ROUTES = new Set([
  '/pages/index/index',
  '/pages/menu/menu',
  '/pages/ranks/index',
  '/pages/mine/mine',
])

// #017 B 级：旧 tab 路径 → shell 内容 tab 键
const TAB_PATH_TO_TAB = {
  '/pages/index/index': 'home',
  '/pages/menu/menu': 'menu',
  '/pages/ranks/index': 'ranks',
  '/pages/mine/mine': 'member',
}

function currentPageUrl() {
  if (typeof getCurrentPages !== 'function') {
    return ''
  }

  const pages = getCurrentPages()
  const page = pages && pages[pages.length - 1]
  const route = page && typeof page.route === 'string' ? page.route : ''
  const path = route ? `/${route}` : ''
  if (!ALLOWED_ROUTES.has(path)) {
    return ''
  }

  const options = page.options && typeof page.options === 'object' ? page.options : {}
  const query = Object.keys(options)
    .filter(key => options[key] !== undefined && options[key] !== null && options[key] !== '')
    .map(key => `${encodeURIComponent(key)}=${encodeURIComponent(String(options[key]))}`)
    .join('&')
  return `${path}${query ? `?${query}` : ''}`
}

function safeLoginTarget(value) {
  if (typeof value !== 'string' || value.startsWith('//') || value.includes('\\')) {
    return ''
  }
  const path = value.split('?')[0]
  if (!ALLOWED_ROUTES.has(path) || path === '/pages-user/login/login') {
    return ''
  }
  return value
}

export const rememberLoginRedirect = () => {
  const target = safeLoginTarget(currentPageUrl())
  if (target) {
    cookie.set(LOGIN_REDIRECT_KEY, target)
  }
  return target
}

// Listeners notified whenever the session is force-cleared (401 handling).
// The store registers one so reactive login state stays in sync with storage;
// this module stays store-agnostic (it must keep working outside Pinia).
const sessionClearListeners = new Set()

export const onSessionCleared = listener => {
  if (typeof listener === 'function') {
    sessionClearListeners.add(listener)
  }
}

const notifySessionCleared = () => {
  for (const listener of sessionClearListeners) {
    try {
      listener()
    } catch (_error) {
      // A failing listener must never block the login redirect below.
    }
  }
}

export const restoreAfterLogin = () => {
  const savedTarget = cookie.get(LOGIN_REDIRECT_KEY)
  const target = safeLoginTarget(savedTarget)
  // Clear even an empty legacy value; cookie.remove only removes truthy entries.
  uni.removeStorageSync(LOGIN_REDIRECT_KEY)
  if (!target) {
    const home = () => {
    useMainStore().SET_SHELL_TAB('home')
    uni.reLaunch({ url: '/pages/shell/shell' })
  }
    if (savedTarget) home()
    else uni.navigateBack({ fail: home })
    return
  }

  const path = target.split('?')[0]
  if (TAB_ROUTES.has(path)) {
    // #017 B 级：tab 路径已合并进 shell 单页——按原目标切到对应 tab 内容
    const main = useMainStore()
    main.SET_SHELL_TAB(TAB_PATH_TO_TAB[path] || 'home')
    uni.reLaunch({ url: '/pages/shell/shell' })
    return
  }
  uni.redirectTo({ url: target })
}

export const handleLoginFailure = () => {
  const target = currentPageUrl()
  rememberLoginRedirect()
  cookie.remove('accessToken')
  cookie.remove('userinfo')
  notifySessionCleared()
  if (target.split('?')[0] === '/pages-user/login/login') {
    return
  }
  uni.redirectTo({
    url: '/pages-user/login/login',
  })
}
