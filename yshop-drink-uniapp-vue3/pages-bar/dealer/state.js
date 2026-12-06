// 工作台纯逻辑层：状态推导、名次校验、结算错误映射。
// 不依赖 uni / Vue / 网络，全部可被 node:test 直接覆盖。

/** 后端 1_090_000_510：工作人员本人在名次中，结算转店长审批（局保持进行中）。 */
export const DEALER_SETTLE_PENDING_CODE = 1090000510
export const DEALER_SETTLE_PENDING_MESSAGE = '名次已提交，待店长审批，局保持进行中'

const LIVE_ROUND_STATUS = 1
const KICKABLE_PLAYER_STATUS = 0

/** 服务端 RoundCurrentVO 的审批状态；未知值按 NONE 展示，不构造待审批状态。 */
export function normalizeApprovalState(value) {
  const state = typeof value === 'string' ? value.trim().toUpperCase() : ''
  return ['NONE', 'PENDING', 'REJECTED'].includes(state) ? state : 'NONE'
}

/**
 * 按 duty + round + 当前服务器审批状态推导界面状态。
 * round 是 round/current 的返回（{ round, players, table, approvalState, revision, approvalRanks }）或 null。
 */
export function dealerUiState({ duty = null, round = null, approvalState = 'NONE' } = {}) {
  if (!duty || duty.id === null || duty.id === undefined) return 'idle'
  const live = liveRoundOf(round)
  if (!live) return 'standby'
  const state = normalizeApprovalState(approvalState)
  if (state === 'PENDING') return 'settling'
  if (state === 'REJECTED') return 'rejected'
  return 'live'
}

/** 待审批局需要继续轮询；驳回后已回到可编辑结算状态。 */
export function isDealerRoundPollable(view) {
  return view === 'live' || view === 'settling'
}

/** 服务端名次快照按rank放回本地picker；无效项保持未选。 */
export function approvalRankUserIds(rows) {
  const ids = [null, null, null]
  if (!Array.isArray(rows)) return ids
  for (const row of rows) {
    const rank = Number(row && row.rank)
    const userId = Number(row && row.userId)
    if (Number.isInteger(rank) && rank >= 1 && rank <= 3
      && Number.isSafeInteger(userId) && userId > 0) ids[rank - 1] = userId
  }
  return ids
}

function liveRoundOf(round) {
  const vo = round && typeof round === 'object' ? (round.round || round) : null
  return vo && Number(vo.status) === LIVE_ROUND_STATUS ? vo : null
}

/**
 * 与后端 requireValidRanks 同口径：恰好 3 条、userId 为正整数且互不重复、
 * rank 恰为 1/2/3 且互不重复，且每个 userId 必须在本局玩家中。
 * 通过返回 true；不通过抛出可直接展示的 Error。
 */
export function validateRanks(players, picks) {
  const roster = Array.isArray(players) ? players : []
  const entries = Array.isArray(picks) ? picks : []
  if (entries.length !== 3) throw new Error('请为第一、二、三名各选择一位玩家')
  const seenUsers = new Set()
  const seenRanks = new Set()
  for (const pick of entries) {
    if (!pick || pick.userId === null || pick.userId === undefined || pick.userId === '') {
      throw new Error('请为每个名次选择玩家')
    }
    const userId = Number(pick.userId)
    const rank = Number(pick.rank)
    if (!Number.isSafeInteger(userId) || userId <= 0) throw new Error('名次玩家无效，请重新选择')
    if (!Number.isInteger(rank) || rank < 1 || rank > 3) throw new Error('名次只能是第一、二、三名')
    if (seenUsers.has(userId)) throw new Error('同一位玩家不能重复占用名次')
    if (seenRanks.has(rank)) throw new Error('名次重复，请检查第一、二、三名')
    seenUsers.add(userId)
    seenRanks.add(rank)
    if (!roster.some(player => player && Number(player.userId) === userId)) {
      throw new Error('名次玩家不在本局内，请刷新后重选')
    }
  }
  return true
}

/** settle 失败映射：510 转待审批态，其余错误透传消息。 */
export function settleFailure(error) {
  if (error && Number(error.code) === DEALER_SETTLE_PENDING_CODE) {
    return { pending: true, message: DEALER_SETTLE_PENDING_MESSAGE }
  }
  return { pending: false, message: (error && error.message) || '结算失败，请稍后重试' }
}

export function joinTypeLabel(joinType) {
  if (joinType === 'SEAT') return '开局占座'
  if (joinType === 'REVIVAL') return '中途加入'
  return '加入方式待确认'
}

export function playerStatusLabel(status) {
  if (Number(status) === KICKABLE_PLAYER_STATUS) return '在场'
  return '已下位'
}

/** 玩家是否可被下位：本局在场（后端按 status=0 校验）。 */
export function isPlayerKickable(player) {
  return Boolean(player) && Number(player.status) === KICKABLE_PLAYER_STATUS
}
