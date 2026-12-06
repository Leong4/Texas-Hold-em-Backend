package co.yixiang.yshop.module.bar.service;

import co.yixiang.yshop.module.bar.dal.dataobject.*;
import co.yixiang.yshop.module.bar.dal.mysql.*;
import co.yixiang.yshop.module.bar.enums.BarAssetType;
import co.yixiang.yshop.module.bar.service.engine.BarAdmissionQrToken;
import co.yixiang.yshop.module.bar.service.engine.BarBusinessDay;
import co.yixiang.yshop.module.bar.service.engine.BarQrToken;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.Objects;

import static co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.*;

/** One ticket and one seat in a transaction. The existing immutable asset flow is also the permanent receipt. */
@Service
@RequiredArgsConstructor
public class BarAdmissionService {
    private final BarShopService shops;
    private final BarTableMapper tables;
    private final BarSeatMapper seats;
    private final BarAssetFlowMapper flows;
    private final BarAssetService assets;
    private final BarRoundJoinService roundJoin;
    @Value("${yshop.bar.qr-secret:}") private String secret;

    public record Receipt(Long shopId, Long tableId, String tableCode, int seatNo, Long userId,
                          LocalDateTime seatTime, boolean active) {}

    public String longLivedToken(Long shopId, Long tableId, int seatNo) {
        shops.requireShop(shopId);
        if (seatNo < 0 || seatNo > BarSeatDO.MAX_SEAT_NO) throw exception(INVALID_ARGUMENT);
        BarTableDO table = tableId == null ? null : tables.selectById(tableId);
        if (table == null || !Objects.equals(table.getShopId(), shopId)) throw exception(TABLE_NOT_FOUND);
        if (seatNo != 0 && seats.selectCount(new LambdaQueryWrapper<BarSeatDO>()
                .eq(BarSeatDO::getShopId, shopId).eq(BarSeatDO::getTableId, tableId)
                .eq(BarSeatDO::getSeatNo, seatNo)) != 1) throw exception(SEAT_NOT_FOUND);
        try {
            return BarAdmissionQrToken.sign(secret, shopId, tableId, table.getTableCode(), seatNo);
        } catch (BarQrToken.InvalidException e) {
            throw exception(QR_TOKEN_INVALID);
        }
    }

    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Receipt claim(Long shopId, Long userId, String tableCode, int seatNo,
                         Long ticketItemId, String requestId, String token) {
        if (shopId == null || shopId <= 0 || userId == null || userId <= 0 || ticketItemId == null || ticketItemId <= 0
                || tableCode == null || !tableCode.matches("[A-Z0-9-]{1,16}")
                || seatNo < 0 || seatNo > BarSeatDO.MAX_SEAT_NO
                || requestId == null || !requestId.matches("[A-Za-z0-9_-]{32,64}")
                || token == null || token.isBlank() || token.length() > 256) throw exception(INVALID_ARGUMENT);
        shops.lockShop(shopId);
        shops.requireMember(userId);
        String key = digest("admission:" + requestId);
        String fingerprint = digest(tableCode + "|" + seatNo + "|" + token);
        BarAssetFlowDO prior = flows.selectOne(new LambdaQueryWrapper<BarAssetFlowDO>()
                .eq(BarAssetFlowDO::getShopId, shopId).eq(BarAssetFlowDO::getUserId, userId)
                .eq(BarAssetFlowDO::getRequestId, key));
        if (prior != null) return replay(prior, shopId, userId, ticketItemId, fingerprint);

        long tableId;
        int boundSeat = 0;
        try {
            if (secret == null || secret.isBlank()) throw new BarQrToken.InvalidException();
            if (token.startsWith("R1.")) {
                var target = BarAdmissionQrToken.verify(secret, token);
                if (target.shopId() != shopId || !tableCode.equals(target.tableCode())) throw new BarQrToken.InvalidException();
                tableId = target.tableId();
                boundSeat = target.seatNo();
                if (boundSeat != 0 && seatNo != 0 && seatNo != boundSeat) throw new BarQrToken.InvalidException();
            } else {
                tableId = BarQrToken.verify(secret, token, Instant.now());
            }
        } catch (BarQrToken.ExpiredException e) {
            throw exception(QR_TOKEN_EXPIRED);
        } catch (BarQrToken.InvalidException e) {
            throw exception(QR_TOKEN_INVALID);
        }
        BarTableDO table = tables.selectById(tableId);
        if (table == null || !Objects.equals(table.getShopId(), shopId) || !tableCode.equals(table.getTableCode())
                || table.getStatus() == null || table.getStatus() < 0 || table.getStatus() > 1) throw exception(TABLE_NOT_FOUND);
        if (seats.selectCount(new LambdaQueryWrapper<BarSeatDO>()
                .eq(BarSeatDO::getShopId, shopId).eq(BarSeatDO::getTableId, tableId)
                .eq(BarSeatDO::getStatus, 1).isNotNull(BarSeatDO::getUserId)
                .gt(BarSeatDO::getSeatNo, BarSeatDO.MAX_SEAT_NO)) > 0) {
            throw exception(TABLE_SEAT_RANGE_INVALID);
        }
        int selected = boundSeat == 0 ? seatNo : boundSeat;
        // Request bounds are only the supported maximum. The selected seat must still exist
        // in this table's current managed seat set (a long-lived QR may outlive a table resize).
        if (selected != 0 && seats.selectCount(new LambdaQueryWrapper<BarSeatDO>()
                .eq(BarSeatDO::getShopId, shopId).eq(BarSeatDO::getTableId, tableId)
                .eq(BarSeatDO::getSeatNo, selected)) != 1) throw exception(SEAT_NOT_FOUND);
        BarSeatDO occupied = seats.selectOne(new LambdaQueryWrapper<BarSeatDO>()
                .eq(BarSeatDO::getShopId, shopId).eq(BarSeatDO::getUserId, userId)
                .eq(BarSeatDO::getStatus, 1).gt(BarSeatDO::getSeatNo, 0).last("LIMIT 1 FOR UPDATE"));
        if (occupied != null) throw exception(SEAT_ALREADY_OCCUPIED);
        BarSeatDO seat = seats.selectOne(new LambdaQueryWrapper<BarSeatDO>()
                .eq(BarSeatDO::getShopId, shopId).eq(BarSeatDO::getTableId, tableId)
                .eq(selected != 0, BarSeatDO::getSeatNo, selected)
                .eq(BarSeatDO::getStatus, 0).gt(BarSeatDO::getSeatNo, 0)
                .le(BarSeatDO::getSeatNo, BarSeatDO.MAX_SEAT_NO)
                .orderByAsc(BarSeatDO::getSeatNo).last("LIMIT 1 FOR UPDATE"));
        if (seat == null) throw exception(SEAT_FULL);
        LocalDateTime time = BarBusinessDay.now().withNano(0);
        // Compact, versioned receipt stays under the existing 200-character remark limit.
        String receipt = "A1|" + tableId + "|" + seat.getId() + "|" + seat.getSeatNo() + "|" + tableCode + "|" + time + "|" + fingerprint;
        assets.changeOnce(shopId, userId, BarAssetType.TICKET, ticketItemId, -1L,
                "SEAT_CLAIM", seat.getId(), receipt, key);
        BarAssetFlowDO ticketFlow = flows.selectOne(new LambdaQueryWrapper<BarAssetFlowDO>()
                .eq(BarAssetFlowDO::getShopId, shopId).eq(BarAssetFlowDO::getUserId, userId)
                .eq(BarAssetFlowDO::getRequestId, key));
        if (ticketFlow == null || ticketFlow.getId() == null
                || !"SEAT_CLAIM".equals(ticketFlow.getBizType()) || !"TICKET".equals(ticketFlow.getAssetType())
                || !Objects.equals(ticketFlow.getItemId(), ticketItemId)
                || !Objects.equals(ticketFlow.getDelta(), -1L) || !Objects.equals(ticketFlow.getBizId(), seat.getId())) {
            throw exception(IDEMPOTENCY_CONFLICT);
        }
        int changed = seats.update(null, new LambdaUpdateWrapper<BarSeatDO>()
                .eq(BarSeatDO::getId, seat.getId()).eq(BarSeatDO::getShopId, shopId).eq(BarSeatDO::getStatus, 0)
                .set(BarSeatDO::getUserId, userId).set(BarSeatDO::getStatus, 1).set(BarSeatDO::getSeatTime, time));
        if (changed != 1) throw exception(SEAT_FULL);
        if (!Objects.equals(table.getStatus(), 1) && tables.update(null, new LambdaUpdateWrapper<BarTableDO>()
                .eq(BarTableDO::getId, tableId).eq(BarTableDO::getShopId, shopId)
                .set(BarTableDO::getStatus, 1)) != 1) throw exception(TABLE_NOT_FOUND);
        // 入局钩子（决策#1/#6/#9）：该桌存在进行中局时，核销占座成功即入局。
        // 简化口径：局中后入座一律 join_type=REVIVAL（开局快照的才是 SEAT）；无进行中局则空操作。
        roundJoin.onSeatClaimed(shopId, tableId, userId, seat.getSeatNo(), ticketFlow.getId());
        return new Receipt(shopId, tableId, tableCode, seat.getSeatNo(), userId, time, true);
    }

    private Receipt replay(BarAssetFlowDO flow, Long shopId, Long userId, Long itemId, String fingerprint) {
        if (!"SEAT_CLAIM".equals(flow.getBizType()) || !"TICKET".equals(flow.getAssetType())
                || !Objects.equals(flow.getItemId(), itemId) || !Objects.equals(flow.getDelta(), -1L)
                || flow.getRemark() == null) throw exception(IDEMPOTENCY_CONFLICT);
        String[] parts = flow.getRemark().split("\\|", -1);
        if (parts.length != 7 || !"A1".equals(parts[0]) || !fingerprint.equals(parts[6])) throw exception(IDEMPOTENCY_CONFLICT);
        try {
            long tableId = Long.parseLong(parts[1]), seatId = Long.parseLong(parts[2]);
            int seatNo = Integer.parseInt(parts[3]);
            if (seatNo < 1 || seatNo > BarSeatDO.MAX_SEAT_NO) throw exception(IDEMPOTENCY_CONFLICT);
            LocalDateTime time = LocalDateTime.parse(parts[5]);
            BarSeatDO seat = seats.selectById(seatId);
            // Clearing/leaving never removes the receipt, nor lets an old request claim a seat for free.
            boolean active = seat != null && Objects.equals(seat.getShopId(), shopId)
                    && Objects.equals(seat.getUserId(), userId) && Objects.equals(seat.getStatus(), 1)
                    && time.equals(seat.getSeatTime());
            if (active) {
                BarAssetFlowDO latest = flows.selectOne(new LambdaQueryWrapper<BarAssetFlowDO>()
                        .eq(BarAssetFlowDO::getShopId, shopId).eq(BarAssetFlowDO::getBizType, "SEAT_CLAIM")
                        .eq(BarAssetFlowDO::getBizId, seatId).orderByDesc(BarAssetFlowDO::getId).last("LIMIT 1"));
                active = latest != null && Objects.equals(latest.getId(), flow.getId());
            }
            return new Receipt(shopId, tableId, parts[4], seatNo, userId, time, active);
        } catch (IllegalArgumentException e) {
            throw exception(IDEMPOTENCY_CONFLICT);
        }
    }

    private static String digest(String text) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
