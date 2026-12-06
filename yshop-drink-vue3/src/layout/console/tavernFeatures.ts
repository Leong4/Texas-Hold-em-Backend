// Owner-approved single-store operating surface. These UI gates do not replace server RBAC.
// Re-enable only when the owner requests and the corresponding workflow has been verified.
export const tavernFeatures = Object.freeze({
  restaurantFulfillment: false,
  multiStoreCreation: false,
  nonCardManualAdjustment: false,
  platformReports: false,
  auxiliaryMenus: false,
  orderPrinting: false
})
const READ_ONLY_METADATA_ROUTES = ['/console/modules', '/console/mp-preview'] as const
export const canManuallyGrantAsset = (type: string) => ['DRINK_CARD','TICKET'].includes(type) || tavernFeatures.nonCardManualAdjustment
export function disabledTavernRoute(path: string): boolean {
  return ['/mall/order/store-order/work','/mall/order/work','/shop/recharge','/mall/shop/recharge','/shop/web-print'].some(prefix => path === prefix || path.startsWith(prefix+'/'))
}

export function enabledTavernRoute(path: string, operatingPages: readonly string[]): boolean {
  if (disabledTavernRoute(path)) return false
  return READ_ONLY_METADATA_ROUTES.includes(path as typeof READ_ONLY_METADATA_ROUTES[number]) ||
    tavernFeatures.auxiliaryMenus || operatingPages.includes(path) ||
    ['/index','/bar/operations','/user/profile','/user/notify-message'].includes(path)
}
