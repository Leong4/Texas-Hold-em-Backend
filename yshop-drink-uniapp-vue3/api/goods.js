import api from './api'

/**
 * 获得banner列表 
 */
export function shopNearby(data) {
  return api.get('/store/nearby', data, { login: true })
}

/**
 * Read a previously selected store without substituting a fake location.
 */
export function shopGetById(data) {
  return api.get('/store/getShop', data, { login: true })
}
/**
 * 获取首页信息
 */
export function menuGoods(data) {
  return api.get('/product/products', data, { login: true })
}

