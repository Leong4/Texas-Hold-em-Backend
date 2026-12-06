const EMPTY_VALUE = '—'

// Customer copy is selected by the documented business code, never by server diagnostics.
const CUSTOMER_ERROR_TEXT = {
  1090000001: '账户可用余额不足，请核对后重试',
  1090000002: '账户暂不可用，请联系店员',
  1090000004: '这张入场券暂不可用，请联系店员核对',
  1090000005: '未找到这份记录，请刷新',
  1090000006: '这份记录已取出，请刷新',
  1090000101: '当前暂无进行中的赛季',
  1090000103: '当前场次暂不可用，请联系店员',
  1090000201: '未找到这场对局，请刷新后重试',
  1090000202: '对局状态已变化，请刷新后重试',
  1090000301: '这张牌桌暂不可用，请联系店员',
  1090000302: '这张牌桌已满座，请选择其他牌桌',
  1090000303: '桌码暂不可用，请重新扫码或联系店员',
  1090000304: '桌码已过期，请重新扫码',
  1090000305: '请先离开当前座位',
  1090000306: '座位状态已变化，请刷新后重试',
  1090000307: '请先核验入场券后入座',
  1090000308: '牌桌座位暂不可用，请联系店员核对',
  1090000401: '门店暂不可用，请联系店员',
  1090000402: '账户暂不可用，请联系店员',
  1090000409: '本次操作信息已变化，请刷新后重试',
  1090000410: '请先处理上一场对局，再继续操作',
  1090000501: '请先确认当前在岗情况，换岗前需先离岗',
  1090000502: '当前未在岗，请先扫码上岗',
  1090000503: '请先在这张牌桌扫码上岗',
  1090000504: '员工账号暂不可上岗，请联系店长',
  1090000505: '当前账号没有此操作权限，请联系店长',
  1090000506: '这张牌桌已有进行中的对局，请刷新查看',
  1090000507: '该玩家已下位，请刷新本局状态',
  1090000508: '当前场次暂不可用，请联系店长',
  1090000509: '请核对名次，确保三名玩家与名次不重复',
  1090000510: '名次已提交店长审批，请等待处理',
  1090000511: '当前没有待审批的名次，请刷新查看',
  1090000512: '本局奖励暂不可用，请联系店长核对',
  1090000513: '员工账号暂不可用，请联系店长核对',
  1090000514: '结算信息已变化，请刷新后重试',
}

function numberValue(value) {
  if (value === null || value === undefined || value === '') {
    return null
  }

  if (typeof value !== 'number' && typeof value !== 'string') {
    return null
  }

  const number = Number(value)
  return Number.isFinite(number) ? number : null
}

function pad(value) {
  return String(value).padStart(2, '0')
}

/**
 * Format the bar wallet balance, whose unit is fen.
 */
export function formatFen(value) {
  const number = numberValue(value)
  return number === null ? EMPTY_VALUE : `¥${(number / 100).toFixed(2)}`
}

/**
 * Format drink-card quantity, whose API unit is one tenth of a card.
 */
export function formatTenths(value) {
  const number = numberValue(value)
  if (number === null) {
    return EMPTY_VALUE
  }

  const formatted = (number / 10).toFixed(1).replace(/\.0$/, '')
  return `${formatted}张`
}

/**
 * Format the bar API millisecond timestamp using the device's local timezone.
 */
export function formatTimestamp(value) {
  if (value === null || value === undefined || value === '') {
    return EMPTY_VALUE
  }

  const date = value instanceof Date ? new Date(value.getTime()) : new Date(value)
  if (Number.isNaN(date.getTime())) {
    return EMPTY_VALUE
  }

  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ` +
    `${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`
}

/**
 * Convert API/composable errors to safe UI text without serializing a response
 * object that could contain sensitive request context.
 */
export function errorMessage(error) {
  if (error === null || error === undefined || error === '') {
    return EMPTY_VALUE
  }

  if (error.kind === 'auth' || Number(error.code) === 401) {
    return '请先登录后查看会员数据'
  }

  if (error.kind === 'empty') return '暂无可用门店'
  if (error.kind === 'forbidden' || Number(error.code) === 403) return '当前账号暂无此操作权限'

  if (['http', 'protocol', 'network'].includes(error.kind)
    || Number(error.statusCode) >= 500 || [500, 503].includes(Number(error.code))) {
    return '数据暂时无法加载，请稍后重试'
  }

  return CUSTOMER_ERROR_TEXT[Number(error.code)] || '数据暂时无法加载，请稍后重试'
}

export { EMPTY_VALUE }
