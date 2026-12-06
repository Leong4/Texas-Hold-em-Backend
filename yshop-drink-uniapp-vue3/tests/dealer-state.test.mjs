import assert from 'node:assert/strict'
import test from 'node:test'

import {
  DEALER_SETTLE_PENDING_CODE,
  DEALER_SETTLE_PENDING_MESSAGE,
  approvalRankUserIds,
  dealerUiState,
  isDealerRoundPollable,
  isPlayerKickable,
  joinTypeLabel,
  playerStatusLabel,
  settleFailure,
  validateRanks,
} from '../pages-bar/dealer/state.js'

const duty = { id: 11, shopId: 1001, tableId: 7, tableCode: 'D1', tableName: '临河一号桌' }
const roundVO = status => ({ tournamentId: 901, shopId: 1001, tableId: 7, status, name: 'D1·2026-11-01 20:00', formatCode: 'ENTERTAINMENT', startTime: '2026-11-01T20:00:00' })
const players = [
  { userId: 1, nickname: '甲', seatNo: 1, joinType: 'SEAT', status: 0 },
  { userId: 2, nickname: '乙', seatNo: 2, joinType: 'REVIVAL', status: 0 },
  { userId: 3, nickname: '丙', seatNo: 3, joinType: 'SEAT', status: 1 },
]

test('dealer ui state derives idle, standby, live and server approval states in order', () => {
  assert.equal(dealerUiState({}), 'idle')
  assert.equal(dealerUiState({ duty: null, round: { round: roundVO(1), players } }), 'idle')
  assert.equal(dealerUiState({ duty }), 'standby')
  assert.equal(dealerUiState({ duty, round: null }), 'standby')
  assert.equal(dealerUiState({ duty, round: { round: null, players: [] } }), 'standby')
  assert.equal(dealerUiState({ duty, round: { round: roundVO(2), players } }), 'standby')
  assert.equal(dealerUiState({ duty, round: { round: roundVO(1), players } }), 'live')
  assert.equal(dealerUiState({ duty, round: { round: roundVO(1), players }, approvalState: 'PENDING' }), 'settling')
  assert.equal(dealerUiState({ duty, round: { round: roundVO(1), players }, approvalState: 'REJECTED' }), 'rejected')
  assert.equal(dealerUiState({ duty, round: { round: roundVO(1), players }, approvalState: 'NONE' }), 'live')
  assert.equal(dealerUiState({ duty, round: { round: roundVO(1), players }, approvalState: 'unknown' }), 'live')
  assert.equal(dealerUiState({ duty, round: null, approvalState: 'PENDING' }), 'standby')
})

test('server approval states keep pending pollable and rejected rounds editable', () => {
  assert.equal(isDealerRoundPollable('settling'), true)
  assert.equal(isDealerRoundPollable('live'), true)
  assert.equal(isDealerRoundPollable('rejected'), false)
  assert.equal(isDealerRoundPollable('standby'), false)
})

test('approval rank snapshot is restored by rank, rejecting malformed entries', () => {
  assert.deepEqual(approvalRankUserIds([
    { userId: 3, rank: 3 }, { userId: 1, rank: 1 }, { userId: 2, rank: 2 },
  ]), [1, 2, 3])
  assert.deepEqual(approvalRankUserIds([
    { userId: 8, rank: 1 }, { userId: 'bad', rank: 2 }, { userId: 9, rank: 4 },
  ]), [8, null, null])
  assert.deepEqual(approvalRankUserIds(null), [null, null, null])
})

test('validateRanks accepts exactly three distinct in-round players with ranks 1-3', () => {
  assert.equal(validateRanks(players, [
    { userId: 1, rank: 1 },
    { userId: 2, rank: 2 },
    { userId: 3, rank: 3 },
  ]), true)
  assert.equal(validateRanks(players, [
    { userId: 3, rank: 1 },
    { userId: 1, rank: 3 },
    { userId: 2, rank: 2 },
  ]), true)
})

test('validateRanks refuses wrong arity, missing picks and invalid ranks', () => {
  assert.throws(() => validateRanks(players, []), /各选择/)
  assert.throws(() => validateRanks(players, [{ userId: 1, rank: 1 }, { userId: 2, rank: 2 }]), /各选择/)
  assert.throws(() => validateRanks(players, [
    { userId: 1, rank: 1 }, { userId: 2, rank: 2 }, { userId: 3, rank: 0 },
  ]), /第一、二、三名/)
  assert.throws(() => validateRanks(players, [
    { userId: 1, rank: 1 }, { userId: 2, rank: 2 }, { userId: 3, rank: 4 },
  ]), /第一、二、三名/)
  assert.throws(() => validateRanks(players, [
    { userId: 1, rank: 1 }, { userId: 2, rank: 2 }, { userId: null, rank: 3 },
  ]), /选择玩家/)
  assert.throws(() => validateRanks(players, [
    { userId: 1, rank: 1 }, { userId: 2, rank: 2 }, { userId: 0, rank: 3 },
  ]), /玩家无效/)
})

test('validateRanks refuses duplicate users, duplicate ranks and out-of-round users', () => {
  assert.throws(() => validateRanks(players, [
    { userId: 1, rank: 1 }, { userId: 1, rank: 2 }, { userId: 2, rank: 3 },
  ]), /重复占用名次/)
  assert.throws(() => validateRanks(players, [
    { userId: 1, rank: 1 }, { userId: 2, rank: 1 }, { userId: 3, rank: 3 },
  ]), /名次重复/)
  assert.throws(() => validateRanks(players, [
    { userId: 1, rank: 1 }, { userId: 2, rank: 2 }, { userId: 99, rank: 3 },
  ]), /不在本局内/)
  assert.throws(() => validateRanks(null, [
    { userId: 1, rank: 1 }, { userId: 2, rank: 2 }, { userId: 3, rank: 3 },
  ]), /不在本局内/)
})

test('settle failure maps code 510 to the pending-approval state and passes other errors through', () => {
  const pending = settleFailure({ code: DEALER_SETTLE_PENDING_CODE, message: '服务端文案' })
  assert.equal(pending.pending, true)
  assert.equal(pending.message, DEALER_SETTLE_PENDING_MESSAGE)
  assert.equal(settleFailure({ code: '1090000510' }).pending, true)
  const plain = settleFailure({ code: 1090000509, message: '名次提交不合法' })
  assert.equal(plain.pending, false)
  assert.equal(plain.message, '名次提交不合法')
  const blank = settleFailure(null)
  assert.equal(blank.pending, false)
  assert.equal(blank.message, '结算失败，请稍后重试')
})

test('player badge labels keep the seat and revival wording distinct', () => {
  assert.equal(joinTypeLabel('SEAT'), '开局占座')
  assert.equal(joinTypeLabel('REVIVAL'), '中途加入')
  assert.equal(joinTypeLabel(undefined), '加入方式待确认')
  assert.equal(playerStatusLabel(0), '在场')
  assert.equal(playerStatusLabel(1), '已下位')
  assert.equal(isPlayerKickable(players[0]), true)
  assert.equal(isPlayerKickable(players[2]), false)
  assert.equal(isPlayerKickable(null), false)
})
