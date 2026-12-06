// Clockwise seat positions match the physical nine-seat board, starting at top-right.
export const SEAT_POSITIONS = [
  { x: 70, y: 12 }, { x: 88, y: 39 }, { x: 88, y: 66 },
  { x: 73, y: 89 }, { x: 50, y: 90 }, { x: 27, y: 89 },
  { x: 12, y: 66 }, { x: 12, y: 39 }, { x: 30, y: 12 },
]

const TABLE_CODE = /^[A-Z0-9-]{1,16}$/
const MAX_SEATS = 9

function naturalCompare(left, right) {
  const a = left.match(/\d+|\D+/g) || []
  const b = right.match(/\d+|\D+/g) || []
  for (let index = 0; index < Math.min(a.length, b.length); index++) {
    const aPart = a[index], bPart = b[index]
    const aDigits = /^\d+$/.test(aPart), bDigits = /^\d+$/.test(bPart)
    if (aDigits && bDigits) {
      const aNumber = aPart.replace(/^0+(?=\d)/, ''), bNumber = bPart.replace(/^0+(?=\d)/, '')
      if (aNumber.length !== bNumber.length) return aNumber.length - bNumber.length
      if (aNumber !== bNumber) return aNumber < bNumber ? -1 : 1
      if (aPart.length !== bPart.length) return aPart.length - bPart.length
    } else if (aPart !== bPart) return aPart < bPart ? -1 : 1
  }
  if (a.length !== b.length) return a.length - b.length
  return left === right ? 0 : left < right ? -1 : 1
}

export function customerTables(value) {
  if (!Array.isArray(value)) return []
  const ids = new Set(), codes = new Set()
  for (const table of value) {
    if (!table || !Number.isSafeInteger(table.id) || table.id <= 0 || typeof table.tableCode !== 'string' || !TABLE_CODE.test(table.tableCode)
      || ids.has(table.id) || codes.has(table.tableCode)) return []
    ids.add(table.id)
    codes.add(table.tableCode)
  }
  return value.slice().sort((left, right) => naturalCompare(left.tableCode, right.tableCode))
}

function seatNumber(row) {
  if (Number.isSafeInteger(row?.seatNo)) return row.seatNo
  if (typeof row?.seatNo === 'string' && /^[1-9]\d*$/.test(row.seatNo) && Number.isSafeInteger(Number(row.seatNo))) return Number(row.seatNo)
  return 0
}

function configuredSeatCount(table, rows) {
  const explicitCount = table?.seatCount
  if (Number.isSafeInteger(explicitCount) && explicitCount >= 1 && explicitCount <= MAX_SEATS) return explicitCount
  if (explicitCount !== undefined) return 0
  if (!Array.isArray(rows) || rows.length < 1 || rows.length > MAX_SEATS) return 0
  const numbers = rows.map(seatNumber)
  if (new Set(numbers).size !== rows.length || numbers.some(number => number < 1 || number > MAX_SEATS)) return 0
  return Math.max(...numbers)
}

export function hasSeatConfigWarning(table) {
  const warning = table?.seatConfigWarning
  return warning !== null && warning !== undefined && warning !== ''
}

export function tableSeats(table, stale = false) {
  const rows = Array.isArray(table?.seats) ? table.seats : []
  const seatCount = configuredSeatCount(table, rows)
  if (!seatCount) return []
  const uncertain = stale || hasSeatConfigWarning(table)
  const rowNumbers = rows.map(seatNumber)
  const completeRows = new Set(rowNumbers).size === rowNumbers.length
    && rowNumbers.every(number => number >= 1 && number <= seatCount)
  return Array.from({ length: seatCount }, (_, index) => {
    const seatNo = index + 1
    const matches = completeRows ? rows.filter(row => seatNumber(row) === seatNo) : []
    const source = !uncertain && matches.length === 1 ? matches[0] : null
    const state = source && (source.status === 0 || source.status === '0') ? 'empty'
      : source && (source.status === 1 || source.status === '1') ? 'occupied' : 'unknown'
    const nickname = state === 'occupied' && typeof source.nickname === 'string'
      ? source.nickname.trim() : ''
    const position = seatCount === 9 ? SEAT_POSITIONS[index] : {}
    return { seatNo, state, nickname, label: state === 'empty' ? '空座' : state === 'occupied' ? '已入座' : '待核对', ...position }
  })
}

export function tableSummary(table, stale = false) {
  const seats = tableSeats(table, stale)
  const occupied = seats.filter(seat => seat.state === 'occupied').length
  const unknown = seats.filter(seat => seat.state === 'unknown').length
  return { occupied, unknown, count: seats.length, label: unknown || !seats.length ? '座位待核对' : `${occupied} / ${seats.length} 已入座` }
}
