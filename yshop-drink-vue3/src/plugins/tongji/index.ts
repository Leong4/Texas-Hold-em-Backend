import router from '@/router'

declare global {
  interface Window {
    _hmt?: string[][]
  }
}

const HM_ID = import.meta.env.VITE_APP_BAIDU_CODE
if (HM_ID) {
  const queue = (window._hmt ||= [])
  const hm = document.createElement('script')
  hm.src = 'https://hm.baidu.com/hm.js?' + encodeURIComponent(HM_ID)
  document.head.appendChild(hm)
  router.afterEach((to) => queue.push(['_trackPageview', to.fullPath]))
}
