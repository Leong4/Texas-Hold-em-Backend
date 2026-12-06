package co.yixiang.yshop.module.bar.service;

import co.yixiang.yshop.module.bar.dal.dataobject.BarSeatDO;
import co.yixiang.yshop.module.bar.dal.dataobject.BarTableDO;
import co.yixiang.yshop.module.bar.dal.mysql.BarSeatMapper;
import co.yixiang.yshop.module.bar.dal.mysql.BarTableMapper;
import co.yixiang.yshop.module.bar.service.engine.BarQrToken;
import co.yixiang.yshop.module.member.api.user.MemberUserApi;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import static co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.*;

/**
 * 赛事桌台：实时看板 + 扫码上桌。
 * 上桌并发约定：座位占用走 CAS（status 0→1 且断言影响行数），天然防双占。
 */
@Service
@RequiredArgsConstructor
public class BarBattlesService {

    private static final String LEGACY_SEAT_WARNING = "检测到9号以外的历史座位，超出位置已隐藏，请人工核对";

    private final BarTableMapper tableMapper;
    private final BarSeatMapper seatMapper;
    private final co.yixiang.yshop.module.bar.dal.mysql.BarTournamentMapper tournamentMapper;
    private final BarShopService shopService;
    private final MemberUserApi memberUserApi;

    @Value("${yshop.bar.qr-secret:}")
    private String qrSecret;

    @Value("${yshop.bar.qr-ttl-seconds:600}")
    private long qrTtlSeconds;

    @Value("${bar.scan.require-ticket:${yshop.bar.scan.require-ticket:true}}")
    private boolean requireTicket = true;

    /** 桌台二维码令牌（店内张贴，10 分钟有效） */
    public String qrToken(Long shopId, Long tableId) {
        requireQrSecret();
        shopService.requireShop(shopId);
        BarTableDO table = tableId == null ? null : tableMapper.selectById(tableId);
        if (table == null || !Objects.equals(table.getShopId(), shopId)) {
            throw exception(TABLE_NOT_FOUND);
        }
        return BarQrToken.sign(qrSecret, tableId, qrTtlSeconds, Instant.now());
    }

    /**
     * 工作台桌台管理：删除桌台（2026-11-10 店主需求）。
     * 守卫：有人入座（座位占用）或该桌仍有进行中的局 → 拒绝。
     * 座位物理删除（uk_table_seat 残留教训，见 c07b4650）；桌台软删（保留 id 供历史赛事回溯）。
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void deleteTable(Long shopId, Long tableId) {
        shopService.lockShop(shopId);
        if (shopId == null || shopId <= 0 || tableId == null || tableId <= 0) {
            throw exception(TABLE_NOT_FOUND);
        }
        BarTableDO table = tableMapper.selectById(tableId);
        if (table == null || !Objects.equals(table.getShopId(), shopId)) {
            throw exception(TABLE_NOT_FOUND);
        }
        List<BarSeatDO> seats = seatMapper.selectList(new LambdaQueryWrapper<BarSeatDO>()
                .eq(BarSeatDO::getTableId, tableId)
                .gt(BarSeatDO::getSeatNo, 0));
        boolean anyOccupied = seats.stream().anyMatch(s -> s.getUserId() != null || Integer.valueOf(1).equals(s.getStatus()));
        long liveRounds = tournamentMapper.selectCount(new LambdaQueryWrapper<co.yixiang.yshop.module.bar.dal.dataobject.BarTournamentDO>()
                .eq(co.yixiang.yshop.module.bar.dal.dataobject.BarTournamentDO::getTableId, tableId)
                .eq(co.yixiang.yshop.module.bar.dal.dataobject.BarTournamentDO::getStatus, 1));
        if (anyOccupied || liveRounds > 0) {
            throw exception(TABLE_DELETE_BLOCKED);
        }
        // 座位物理删除（唯一键残留教训）；桌台软删。
        seatMapper.physicalDeleteSoftDeletedByTableId(tableId);
        seats.forEach(s -> seatMapper.physicalDeleteById(s.getId()));
        tableMapper.deleteById(tableId);
    }

    /** 工作台桌台管理：新增/修改桌台（含座位数调整）。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Long upsertTable(Long shopId, Long tableId, String tableCode, String name, int seatCount, Integer status) {
        shopService.lockShop(shopId);
        if (seatCount < 1 || seatCount > BarSeatDO.MAX_SEAT_NO) {
            throw exception(TABLE_SEAT_RANGE_INVALID);
        }
        String code = tableCode == null ? "" : tableCode.trim();
        String nameNorm = name == null ? "" : name.trim();
        if (code.isEmpty() || nameNorm.isEmpty()) {
            throw exception(TABLE_NOT_FOUND);
        }
        BarTableDO table = tableId == null ? null : tableMapper.selectById(tableId);
        if (tableId != null && (table == null || !Objects.equals(table.getShopId(), shopId))) {
            throw exception(TABLE_NOT_FOUND);
        }
        BarTableDO codeOwner = tableMapper.selectOne(new LambdaQueryWrapper<BarTableDO>()
                .eq(BarTableDO::getShopId, shopId)
                .eq(BarTableDO::getTableCode, code)
                .last("LIMIT 1"));
        if (codeOwner != null && !codeOwner.getId().equals(tableId)) {
            throw exception(TABLE_NOT_FOUND);
        }
        if (table == null) {
            table = new BarTableDO();
            table.setShopId(shopId);
            table.setTableCode(code);
            table.setName(nameNorm);
            table.setStatus(status == null ? 0 : status);
            tableMapper.insert(table);
        } else {
            table.setTableCode(code);
            table.setName(nameNorm);
            if (status != null) table.setStatus(status);
            tableMapper.updateById(table);
        }
        List<BarSeatDO> seats = seatMapper.selectList(new LambdaQueryWrapper<BarSeatDO>()
                .eq(BarSeatDO::getTableId, table.getId())
                .gt(BarSeatDO::getSeatNo, 0)
                .orderByAsc(BarSeatDO::getSeatNo));
        if (seatMapper.countPhysicalRowsAbove(table.getId(), BarSeatDO.MAX_SEAT_NO) > 0) {
            // Fail closed before cleanup/resize. Legacy out-of-range rows are left untouched.
            throw exception(TABLE_SEAT_RANGE_INVALID);
        }
        boolean anyOccupied = seats.stream().anyMatch(s -> s.getUserId() != null || Integer.valueOf(1).equals(s.getStatus()));
        if (anyOccupied && seatCount != seats.size()) {
            throw exception(TABLE_NOT_FOUND);
        }
        // 先物理清除该桌软删残留（防御历史脏数据）：uk_table_seat(table_id, seat_no) 不含 deleted 位，
        // 残留行会阻断同号座位重新插入。残留行带 @TableLogic（deleted=1），所有业务查询与占用更新
        // 均被逻辑删除条件过滤，不可能处于占用态，故物理删除无占用风险。
        seatMapper.physicalDeleteSoftDeletedByTableId(table.getId());
        for (BarSeatDO s : seats) {
            // 收缩座位用物理删除：软删行仍占用 (table_id, seat_no) 唯一键，扩回时会撞 DuplicateKeyException
            if (s.getSeatNo() > seatCount) seatMapper.physicalDeleteById(s.getId());
        }
        for (int no = 1; no <= seatCount; no++) {
            final int n = no;
            BarSeatDO exists = seats.stream().filter(s -> s.getSeatNo() == n).findFirst().orElse(null);
            if (exists == null) {
                BarSeatDO seat = new BarSeatDO();
                seat.setShopId(shopId);
                seat.setTableId(table.getId());
                seat.setSeatNo(n);
                seat.setStatus(0);
                seatMapper.insert(seat);
            }
        }
        return table.getId();
    }

    public BattlesVO view(Long shopId) {
        shopService.requireShop(shopId);
        List<BarTableDO> tables = tableMapper.selectList(new LambdaQueryWrapper<BarTableDO>()
                .eq(BarTableDO::getShopId, shopId)
                .orderByAsc(BarTableDO::getId));
        List<BarSeatDO> seats = seatMapper.selectList(new LambdaQueryWrapper<BarSeatDO>()
                .eq(BarSeatDO::getShopId, shopId)
                .gt(BarSeatDO::getSeatNo, 0)
                .orderByAsc(BarSeatDO::getSeatNo));
        List<BarSeatDO> validSeats = seats.stream()
                .filter(s -> s.getSeatNo() != null && s.getSeatNo() <= BarSeatDO.MAX_SEAT_NO).toList();
        List<Long> userIds = validSeats.stream().map(BarSeatDO::getUserId).filter(java.util.Objects::nonNull).toList();
        Map<Long, String> nicknames = userIds.isEmpty() ? Map.of()
                : memberUserApi.getUserMap(userIds).entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, e -> e.getValue().getNickname()));
        List<TableVO> tableVos = tables.stream().map(t -> {
            List<BarSeatDO> tableSeats = seats.stream()
                    .filter(s -> s.getTableId().equals(t.getId())).toList();
            List<BarSeatDO> legalSeats = tableSeats.stream()
                    .filter(s -> s.getSeatNo() != null && s.getSeatNo() <= BarSeatDO.MAX_SEAT_NO)
                    .sorted(Comparator.comparingInt(BarSeatDO::getSeatNo)).toList();
            String warning = seatMapper.countPhysicalRowsAbove(t.getId(), BarSeatDO.MAX_SEAT_NO) > 0
                    ? LEGACY_SEAT_WARNING : null;
            return new TableVO(t.getId(), t.getTableCode(), t.getName(), t.getStatus(),
                    legalSeats.stream().map(s -> new SeatVO(s.getSeatNo(), s.getStatus(), s.getUserId(),
                            s.getUserId() == null ? null : nicknames.get(s.getUserId()), s.getSeatTime()))
                            .toList(), warning);
        }).toList();
        return new BattlesVO(tableVos);
    }

    /** 扫码上桌：验证令牌 → 占首个空座（CAS） */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SeatVO scanJoin(Long shopId, Long userId, String token) {
        if (requireTicket) throw exception(TICKET_REQUIRED);
        // The shop row is the mutex for all seat changes in this shop. Keep this
        // as the first operation so duplicate scans cannot race the ownership check.
        shopService.lockShop(shopId);
        shopService.requireMember(userId);
        requireQrSecret();
        if (token == null || token.isBlank()) {
            throw exception(QR_TOKEN_INVALID);
        }
        long tableId;
        try {
            tableId = BarQrToken.verify(qrSecret, token, Instant.now());
        } catch (BarQrToken.ExpiredException e) {
            throw exception(QR_TOKEN_EXPIRED);
        } catch (BarQrToken.InvalidException e) {
            throw exception(QR_TOKEN_INVALID);
        }
        BarTableDO table = tableMapper.selectById(tableId);
        if (table == null || !Objects.equals(table.getShopId(), shopId)) {
            throw exception(TABLE_NOT_FOUND);
        }
        if (seatMapper.selectCount(new LambdaQueryWrapper<BarSeatDO>()
                .eq(BarSeatDO::getShopId, shopId).eq(BarSeatDO::getTableId, tableId)
                .eq(BarSeatDO::getStatus, 1).isNotNull(BarSeatDO::getUserId)
                .gt(BarSeatDO::getSeatNo, BarSeatDO.MAX_SEAT_NO)) > 0) {
            throw exception(TABLE_SEAT_RANGE_INVALID);
        }

        BarSeatDO occupied = seatMapper.selectOne(new LambdaQueryWrapper<BarSeatDO>()
                .eq(BarSeatDO::getShopId, shopId)
                .eq(BarSeatDO::getUserId, userId)
                .eq(BarSeatDO::getStatus, 1)
                .gt(BarSeatDO::getSeatNo, 0)
                .last("LIMIT 1 FOR UPDATE"));
        if (occupied != null) {
            if (occupied.getSeatNo() == null || occupied.getSeatNo() < 1
                    || occupied.getSeatNo() > BarSeatDO.MAX_SEAT_NO) {
                throw exception(SEAT_NOT_FOUND);
            }
            if (!Objects.equals(occupied.getTableId(), tableId)) {
                throw exception(SEAT_ALREADY_OCCUPIED);
            }
            return seatView(occupied, userId);
        }

        // FOR UPDATE 锁定首个空座：并发扫码时各事务串行取号，避免 select-then-update 同抢一座
        BarSeatDO free = seatMapper.selectList(new LambdaQueryWrapper<BarSeatDO>()
                        .eq(BarSeatDO::getShopId, shopId)
                        .eq(BarSeatDO::getTableId, tableId)
                        .eq(BarSeatDO::getStatus, 0)
                        .gt(BarSeatDO::getSeatNo, 0)
                        .le(BarSeatDO::getSeatNo, BarSeatDO.MAX_SEAT_NO)
                        .orderByAsc(BarSeatDO::getSeatNo)
                        .last("LIMIT 1 FOR UPDATE"))
                .stream().findFirst().orElseThrow(() -> exception(SEAT_FULL));
        if (free.getSeatNo() == null || free.getSeatNo() < 1 || free.getSeatNo() > BarSeatDO.MAX_SEAT_NO) {
            throw exception(SEAT_FULL);
        }
        LocalDateTime seatTime = co.yixiang.yshop.module.bar.service.engine.BarBusinessDay.now();
        int rows = seatMapper.update(null, new LambdaUpdateWrapper<BarSeatDO>()
                .set(BarSeatDO::getUserId, userId)
                .set(BarSeatDO::getStatus, 1)
                .set(BarSeatDO::getSeatTime, seatTime)
                .eq(BarSeatDO::getShopId, shopId)
                .eq(BarSeatDO::getId, free.getId())
                .eq(BarSeatDO::getStatus, 0));
        if (rows == 0) {
            throw exception(SEAT_FULL);
        }
        free.setSeatTime(seatTime);
        tableMapper.update(null, new LambdaUpdateWrapper<BarTableDO>()
                .set(BarTableDO::getStatus, 1)
                .eq(BarTableDO::getShopId, shopId)
                .eq(BarTableDO::getId, tableId));
        return seatView(free, userId);
    }

    /** 离座（演示/测试用；生产可由店员管理） */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void leave(Long shopId, Long userId, Long tableId, int seatNo) {
        shopService.lockShop(shopId);
        shopService.requireMember(userId);
        if (tableId == null || seatNo < 1 || seatNo > BarSeatDO.MAX_SEAT_NO) {
            throw exception(SEAT_NOT_FOUND);
        }
        int rows = seatMapper.update(null, new LambdaUpdateWrapper<BarSeatDO>()
                .set(BarSeatDO::getUserId, null)
                .set(BarSeatDO::getStatus, 0)
                .set(BarSeatDO::getSeatTime, null)
                .eq(BarSeatDO::getShopId, shopId)
                .eq(BarSeatDO::getTableId, tableId)
                .eq(BarSeatDO::getSeatNo, seatNo)
                .eq(BarSeatDO::getUserId, userId)
                .eq(BarSeatDO::getStatus, 1));
        if (rows == 0) {
            throw exception(SEAT_NOT_FOUND);
        }
        long remaining = seatMapper.selectCount(new LambdaQueryWrapper<BarSeatDO>()
                .eq(BarSeatDO::getShopId, shopId)
                .eq(BarSeatDO::getTableId, tableId)
                .eq(BarSeatDO::getStatus, 1)
                .gt(BarSeatDO::getSeatNo, 0));
        if (remaining == 0) {
            tableMapper.update(null, new LambdaUpdateWrapper<BarTableDO>()
                    .set(BarTableDO::getStatus, 0)
                    .eq(BarTableDO::getShopId, shopId)
                    .eq(BarTableDO::getId, tableId));
        }
    }

    /** 查询一桌，限定门店，供店员权限核对和桌台详情使用。 */
    public TableVO table(Long shopId, Long tableId) {
        BarTableDO table = findTable(shopId, tableId);
        return toTableVO(table, seatMapper.selectList(new LambdaQueryWrapper<BarSeatDO>()
                .eq(BarSeatDO::getShopId, shopId)
                .eq(BarSeatDO::getTableId, tableId)
                .gt(BarSeatDO::getSeatNo, 0)
                .orderByAsc(BarSeatDO::getSeatNo)));
    }

    /** 清空一桌所有有效座位，并将桌台恢复为空闲。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void clear(Long shopId, Long tableId) {
        shopService.lockShop(shopId);
        BarTableDO table = findTable(shopId, tableId);
        if (seatMapper.countPhysicalRowsAbove(table.getId(), BarSeatDO.MAX_SEAT_NO) > 0) {
            throw exception(TABLE_SEAT_RANGE_INVALID);
        }
        seatMapper.update(null, new LambdaUpdateWrapper<BarSeatDO>()
                .set(BarSeatDO::getUserId, null)
                .set(BarSeatDO::getStatus, 0)
                .set(BarSeatDO::getSeatTime, null)
                .eq(BarSeatDO::getShopId, shopId)
                .eq(BarSeatDO::getTableId, table.getId())
                .eq(BarSeatDO::getStatus, 1));
        tableMapper.update(null, new LambdaUpdateWrapper<BarTableDO>()
                .set(BarTableDO::getStatus, 0)
                .eq(BarTableDO::getShopId, shopId)
                .eq(BarTableDO::getId, table.getId()));
    }

    private BarTableDO findTable(Long shopId, Long tableId) {
        BarTableDO table = tableId == null ? null : tableMapper.selectOne(new LambdaQueryWrapper<BarTableDO>()
                .eq(BarTableDO::getShopId, shopId)
                .eq(BarTableDO::getId, tableId)
                .last("LIMIT 1"));
        if (table == null) {
            throw exception(TABLE_NOT_FOUND);
        }
        return table;
    }

    private TableVO toTableVO(BarTableDO table, List<BarSeatDO> seats) {
        boolean hasOutOfRangeSeats = seatMapper.countPhysicalRowsAbove(table.getId(), BarSeatDO.MAX_SEAT_NO) > 0;
        List<BarSeatDO> legalSeats = seats.stream()
                .filter(s -> s.getSeatNo() != null && s.getSeatNo() <= BarSeatDO.MAX_SEAT_NO).toList();
        List<Long> userIds = legalSeats.stream().map(BarSeatDO::getUserId)
                .filter(Objects::nonNull).distinct().toList();
        Map<Long, String> nicknames = userIds.isEmpty() ? Map.of()
                : memberUserApi.getUserMap(userIds).entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, e -> e.getValue().getNickname()));
        return new TableVO(table.getId(), table.getTableCode(), table.getName(), table.getStatus(),
                legalSeats.stream().sorted(Comparator.comparingInt(BarSeatDO::getSeatNo))
                        .map(s -> new SeatVO(s.getSeatNo(), s.getStatus(), s.getUserId(),
                                s.getUserId() == null ? null : nicknames.get(s.getUserId()), s.getSeatTime()))
                        .toList(), hasOutOfRangeSeats ? LEGACY_SEAT_WARNING : null);
    }

    private SeatVO seatView(BarSeatDO seat, Long userId) {
        var member = memberUserApi.getUser(userId);
        return new SeatVO(seat.getSeatNo(), 1, userId,
                member == null ? null : member.getNickname(), seat.getSeatTime());
    }

    private void requireQrSecret() {
        if (qrSecret == null || qrSecret.isBlank()) {
            throw exception(QR_TOKEN_INVALID);
        }
    }

    // ---------------- VO ----------------

    public record SeatVO(Integer seatNo, Integer status, Long userId, String nickname, LocalDateTime seatTime) {
    }

    public record TableVO(Long id, String tableCode, String name, Integer status, List<SeatVO> seats,
                          String seatConfigWarning) {
        public TableVO(Long id, String tableCode, String name, Integer status, List<SeatVO> seats) {
            this(id, tableCode, name, status, seats, null);
        }
    }

    public record BattlesVO(List<TableVO> tables) {
    }
}
