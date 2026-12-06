import { computed, watch } from 'vue'
import { useRouter } from 'vue-router'
import { usePermissionStore } from '@/store/modules/permission'
import { useBarContext } from '@/views/bar/useBarContext'
import { getAuthorizedShortcuts } from '@/views/Home/shortcutRoutes'
import { workbenchModules } from '@/views/Home/workbenchModules'
import { disabledTavernRoute } from './tavernFeatures'
import { otherConsolePages } from './navigation'

export function useConsoleNavigation() {
  const permissionStore = usePermissionStore()
  const router = useRouter()
  const { hasPermission, loadContext, loading: contextLoading, error: contextError } = useBarContext()
  const authorizedGroups = computed(() => workbenchModules.map(group => ({
    ...group, entries: getAuthorizedShortcuts(group.entries, permissionStore.getAddRouters, router.getRoutes()).filter(entry => !disabledTavernRoute(entry.path))
  })))
  const hasBarPages = computed(() => authorizedGroups.value.some(group => group.entries.some(entry => entry.barPermissions?.length)))
  watch(hasBarPages, granted => { if (granted) loadContext() }, { immediate: true })
  const visibleGroups = computed(() => authorizedGroups.value.map(group => ({
    ...group, entries: group.entries.filter(entry => !entry.barPermissions?.length || (
      !contextLoading.value && !contextError.value && entry.barPermissions.some(hasPermission)
    ))
  })).filter(group => group.entries.length))
  const otherPages = computed(() => otherConsolePages(permissionStore.getAddRouters, router.getRoutes(),
    workbenchModules.flatMap(group => group.entries.map(entry => entry.path))))
  return { visibleGroups, hasBarPages, contextLoading, contextError, otherPages, loadContext }
}
