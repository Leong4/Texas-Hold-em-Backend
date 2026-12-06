// 自定义毛玻璃 tabBar 的高亮同步：各 tab 页在 onShow 里把选中索引写回 Dock。
import { onShow } from '@dcloudio/uni-app'
import { getCurrentInstance } from 'vue'

export function useTabBarSync(selected) {
  const instance = getCurrentInstance()
  onShow(() => {
    // #ifdef MP-WEIXIN
    instance?.proxy?.$scope?.getTabBar?.()?.setData?.({ selected })
    // #endif
  })
}
