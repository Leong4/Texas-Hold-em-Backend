import { resolveBrandTheme } from '../config/brand-theme.js'

// Native bars cannot inherit CSS variables. Routes stay fixed; branding never routes users.
const tabs = [
  ['pages/index/index', 'tabHome', 'tabHomeSelected'], ['pages/menu/menu', 'tabMenu', 'tabMenuSelected'],
  ['pages/order/order', 'tabOrders', 'tabOrdersSelected'], ['pages/mine/mine', 'tabAccount', 'tabAccountSelected'],
]
export function applyBrandNavigation(api, route, theme) {
  const t = resolveBrandTheme(theme)
  const call = (method, options) => {
    if (typeof api?.[method] !== 'function') return
    try {
      api[method]({ ...options, fail: () => console.warn('[brand] Native appearance unavailable:', method) })
    } catch {
      // A platform without a native bar must still render its page and preserve business handlers.
      console.warn('[brand] Native appearance unavailable:', method)
    }
  }
  call('setNavigationBarColor', {
    frontColor: t.navigation.textStyle === 'black' ? '#000000' : '#ffffff',
    backgroundColor: t.colors.ink,
  })
  call('setBackgroundColor', { backgroundColor: t.colors.ink, backgroundColorTop: t.colors.ink, backgroundColorBottom: t.colors.ink })
  if (!tabs.some(([path]) => path === String(route || '').replace(/^\//, ''))) return
  call('setTabBarStyle', {
    color: t.colors.muted, selectedColor: t.colors.gold, backgroundColor: t.colors.panel,
    borderStyle: t.navigation.borderStyle === 'white' ? 'white' : 'black',
  })
  tabs.forEach(([, key, selectedKey], index) => {
    const icon = t.assets[key]
    if (icon) call('setTabBarItem', { index, iconPath: icon, selectedIconPath: t.assets[selectedKey] || icon })
  })
}
