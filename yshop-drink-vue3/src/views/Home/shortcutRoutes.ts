interface ShortcutItem {
  path: string
  label: string
  icon: string
}

interface RouteCandidate {
  path: string
  name?: unknown
  component?: unknown
  components?: Record<string, unknown> | null
  children?: readonly RouteCandidate[]
  redirect?: unknown
}

const isExcludedRoute = (route: RouteCandidate) => {
  const path = route.path.toLowerCase()
  const name = String(route.name ?? '').toLowerCase()

  return (
    path === '*' ||
    path.includes('(.*)') ||
    path.endsWith('*') ||
    path === '/404' ||
    path.endsWith('/404') ||
    name.includes('404') ||
    name === 'nofound' ||
    name === 'nofind' ||
    name === 'notfound'
  )
}

const isPageRoute = (route: RouteCandidate) =>
  !isExcludedRoute(route) &&
  route.redirect == null &&
  !route.children?.length &&
  (route.component != null || route.components?.default != null)

const collectAuthorizedPageNames = (routes: readonly RouteCandidate[]) => {
  const names = new Set<string | symbol>()

  const visit = (route: RouteCandidate) => {
    if (isPageRoute(route) && (typeof route.name === 'string' || typeof route.name === 'symbol')) {
      names.add(route.name)
    }
    route.children?.forEach(visit)
  }

  routes.forEach(visit)
  return names
}

/** Keep a shortcut only when its exact route is both granted and registered as a page. */
export const getAuthorizedShortcuts = <T extends ShortcutItem>(
  shortcuts: readonly T[],
  authorizedRoutes: readonly RouteCandidate[],
  registeredRoutes: readonly RouteCandidate[]
) => {
  const authorizedPageNames = collectAuthorizedPageNames(authorizedRoutes)

  return shortcuts.filter((shortcut) =>
    registeredRoutes.some(
      (route) =>
        route.path === shortcut.path &&
        isPageRoute(route) &&
        (typeof route.name === 'string' || typeof route.name === 'symbol') &&
        authorizedPageNames.has(route.name)
    )
  )
}
