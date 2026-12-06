import { getAuthorizedShortcuts } from '@/views/Home/shortcutRoutes'

// Preserve other granted business/settings pages without restoring the old menu tree.
export function otherConsolePages(granted: any[], registered: any[], knownPaths: string[]) {
  const candidates = registered.filter(route => typeof route.path === 'string' &&
    route.path.startsWith('/') && !route.path.startsWith('//') && !route.path.startsWith('/bar/') && !route.path.includes(':') &&
    route.meta?.hidden !== true && !knownPaths.includes(route.path) &&
    !['/index', '/bar/operations', '/user/profile', '/user/notify-message'].includes(route.path)
  ).map(route => ({ path: route.path, label: String(route.meta?.title || route.name || route.path), icon: 'ep:setting' }))
  return getAuthorizedShortcuts(candidates, granted, registered)
}
