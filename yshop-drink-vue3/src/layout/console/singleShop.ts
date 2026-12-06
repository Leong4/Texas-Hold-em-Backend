// A single-store console must never silently choose the first of multiple scopes.
export function hasSingleShop(shops: { id: number }[], shopId: number | undefined): boolean {
  return shops.length === 1 && Number.isSafeInteger(shopId) && Number(shopId) > 0 && shops[0].id === shopId
}
