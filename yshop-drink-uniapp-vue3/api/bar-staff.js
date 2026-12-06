import { barRequest } from './bar.js'

export function getStaffContext() {
  return barRequest('/staff/context', { requireAuth: true })
}

export function getStaffOrders({ shopId, pageNo = 1 } = {}) {
  return barRequest('/staff/orders', {
    params: { shopId, pageNo, pageSize: 10 },
    requireAuth: true,
  })
}

export function getStaffInventory({ shopId, pageNo = 1 } = {}) {
  return barRequest('/staff/inventory', {
    params: { shopId, pageNo, pageSize: 10 },
    requireAuth: true,
  })
}
