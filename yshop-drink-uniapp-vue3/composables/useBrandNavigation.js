import { onReady, onShow } from '@dcloudio/uni-app'
import { riverTheme } from '../config/brand-theme.js'
import { applyBrandNavigation } from '../utils/brand-navigation.js'

export function useBrandNavigation() {
  const apply = () => {
    const pages = typeof getCurrentPages === 'function' ? getCurrentPages() : []
    applyBrandNavigation(uni, pages[pages.length - 1]?.route, riverTheme)
  }
  // onReady covers first-page native bar creation; onShow restores appearance after another page.
  onReady(apply)
  onShow(apply)
}
