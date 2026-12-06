import type { SettlementItem } from '@/api/bar/competition'

export function seasonNoon(value: string): number | null {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(value)) return null
  const timestamp = Date.parse(value + 'T12:00:00+08:00')
  if (!Number.isFinite(timestamp) || new Date(timestamp).toISOString().slice(0, 10) !== value) return null
  return timestamp
}

export interface Participant { userId: number; nickname: string; participated: boolean; rebuyCount: number; rank: number | null }
export function settlementItems(rows: Participant[]): SettlementItem[] | null {
  if (!rows.length || rows.length > 100) return null
  const users = new Set<number>(), ranks = new Set<number>()
  const result: SettlementItem[] = []
  for (const row of rows) {
    if (!Number.isSafeInteger(row.userId) || row.userId <= 0 || !row.participated || users.has(row.userId) ||
        !Number.isInteger(row.rebuyCount) || row.rebuyCount < 0 || row.rebuyCount > 1000 ||
        (row.rank != null && (!Number.isInteger(row.rank) || row.rank < 1 || row.rank > 3 || ranks.has(row.rank)))) return null
    users.add(row.userId)
    if (row.rank != null) ranks.add(row.rank)
    result.push({ userId: row.userId, seatCount: 1, rebuyCount: row.rebuyCount, rank: row.rank })
  }
  return result
}
