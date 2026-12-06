import { computed, ref, watch } from 'vue'
import { defineStore, storeToRefs } from 'pinia'
import { useUserStore } from '@/store/modules/user'
import { getManagementContext, type BarManagementContext } from '@/api/bar/management'

const useContextStore = defineStore('bar-management-context', () => {
  const user = useUserStore()
  const shops = ref<BarManagementContext['shops']>([])
  const shopId = ref<number>()
  const permissions = ref<string[]>([])
  const globalSchedule = ref(false)
  const loading = ref(false)
  const error = ref('')
  let loaded = false
  let generation = 0
  let pending: Promise<void> | undefined

  const reset = () => {
    generation++
    loaded = false
    pending = undefined
    shops.value = []
    shopId.value = undefined
    permissions.value = []
    globalSchedule.value = false
    loading.value = false
    error.value = ''
  }
  watch(() => user.getUser.id, reset, { flush: 'sync' })

  const loadContext = (force = false): Promise<void> => {
    if (pending) return pending
    if (loaded && !force) return Promise.resolve()
    const previousShop = shopId.value
    const version = ++generation
    loading.value = true
    loaded = false
    error.value = ''
    shops.value = []
    shopId.value = undefined
    permissions.value = []
    globalSchedule.value = false
    pending = (async () => {
      try {
        const data = await getManagementContext()
        if (version !== generation) return
        if (!Array.isArray(data?.shops) || !Array.isArray(data.permissions) ||
            typeof data.globalSchedule !== 'boolean' ||
            !data.shops.every(s => Number.isSafeInteger(s.id) && s.id > 0 && typeof s.name === 'string' && (s.mallShopId == null || (Number.isSafeInteger(s.mallShopId) && s.mallShopId > 0))) ||
            !data.permissions.every(p => typeof p === 'string')) throw new Error('Invalid context')
        shops.value = data.shops
        permissions.value = data.permissions
        globalSchedule.value = data.globalSchedule
        shopId.value = data.shops.some(s => s.id === previousShop) ? previousShop : data.shops[0]?.id
        loaded = true
      } catch {
        if (version === generation) error.value = '无法读取酒馆管理权限和门店，请重新加载或联系店主配置管理范围。'
      } finally {
        if (version === generation) {
          loading.value = false
          pending = undefined
        }
      }
    })()
    return pending
  }
  const hasPermission = (permission: string) =>
    !loading.value && !error.value && permissions.value.includes(permission)
  const selectedShop = computed(() => shops.value.find(s => s.id === shopId.value))
  return { shops, shopId, permissions, globalSchedule, loading, error, loadContext, hasPermission, selectedShop }
})

export const useBarContext = () => {
  const context = useContextStore()
  return { ...storeToRefs(context), loadContext: context.loadContext, hasPermission: context.hasPermission }
}
