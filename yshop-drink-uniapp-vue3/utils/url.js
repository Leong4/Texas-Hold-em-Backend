import stringify from './querystring'

/**
 * 位置对象转 URL 字符串；字符串原样返回。
 * 独立成模块以断开 utils/index ↔ utils/router 的循环依赖
 * （生产 Rollup 压缩下循环会触发 TDZ 崩溃，页面 setup 失败呈黑屏）。
 */
export function parseUrl(location) {
  if (typeof location === 'string') return location
  const { url, query } = location

  const queryStr = stringify(query)

  if (!queryStr) {
    return url
  }

  return `${url}?${queryStr}`
}
