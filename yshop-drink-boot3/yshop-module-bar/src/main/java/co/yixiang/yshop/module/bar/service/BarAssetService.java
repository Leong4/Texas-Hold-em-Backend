package co.yixiang.yshop.module.bar.service;

import cn.hutool.core.util.StrUtil;
import co.yixiang.yshop.framework.common.pojo.PageParam;
import co.yixiang.yshop.framework.common.pojo.PageResult;
import co.yixiang.yshop.framework.common.util.object.BeanUtils;
import co.yixiang.yshop.module.bar.dal.dataobject.BarAssetFlowDO;
import co.yixiang.yshop.module.bar.dal.dataobject.BarMemberAssetDO;
import co.yixiang.yshop.module.bar.dal.dataobject.BarTicketItemDO;
import co.yixiang.yshop.module.bar.dal.mysql.BarAssetFlowMapper;
import co.yixiang.yshop.module.bar.dal.mysql.BarMemberAssetMapper;
import co.yixiang.yshop.module.bar.dal.mysql.BarTicketItemMapper;
import co.yixiang.yshop.module.bar.enums.BarAssetType;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import static co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.*;

/**
 * 会员资产服务：原子变更 + 流水追加。
 * 并发约定：qty 变更走 SQL 原子自增（qty = qty + delta，且 qty + delta >= 0），
 * 高并发下单账户多笔变动安全；流水表只追加。
 */
@Service
@RequiredArgsConstructor
public class BarAssetService {

    private static final long MAX_ORDER_DRINK_CARD_TENTHS = 99_999_999L;

    private final BarMemberAssetMapper assetMapper;
    private final BarAssetFlowMapper flowMapper;
    private final BarTicketItemMapper ticketItemMapper;
    private final BarShopService shopService;

    /**
     * 资产原子变更：正数入账、负数出账；出账不足抛 ASSET_INSUFFICIENT。
     *
     * @return 变更后余额
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public long change(Long shopId, Long userId, BarAssetType type, Long itemId, long delta,
                       String bizType, Long bizId, String remark) {
        shopService.lockShop(shopId);
        shopService.requireMember(userId);
        return changeInternal(shopId, userId, type, itemId, delta, bizType, bizId, remark, null, false, false);
    }

    /**
     * 带业务请求键的资产变更。相同请求键及完整请求内容重试时返回原流水余额，
     * 内容不一致时拒绝，避免支付/订单回调重复入账。
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public long changeOnce(Long shopId, Long userId, BarAssetType type, Long itemId, long delta,
                           String bizType, Long bizId, String remark, String requestId) {
        if (StrUtil.isBlank(requestId) || delta == 0) {
            throw exception(INVALID_ARGUMENT);
        }
        shopService.lockShop(shopId);
        shopService.requireMember(userId);
        return changeInternal(shopId, userId, type, itemId, delta, bizType, bizId, remark, requestId, false, false);
    }

    /**
     * Order-only water-card debit in 0.1-card units. General adjustments retain
     * their existing 0.5-card granularity through change/changeOnce.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public long consumeDrinkCardOnce(Long shopId, Long userId, long positiveTenths, String orderId) {
        if (positiveTenths <= 0 || positiveTenths > MAX_ORDER_DRINK_CARD_TENTHS
                || orderId == null || !orderId.matches("[1-9][0-9]{0,18}")) {
            throw exception(INVALID_ARGUMENT);
        }
        final long orderKey;
        try {
            orderKey = Long.parseLong(orderId);
        } catch (NumberFormatException ex) {
            throw exception(INVALID_ARGUMENT);
        }
        String requestId = "ORDER_PAY_CARD_V1:" + orderId;
        shopService.lockShop(shopId);
        shopService.requireMember(userId);
        return changeInternal(shopId, userId, BarAssetType.DRINK_CARD, 0L, -positiveTenths,
                "ORDER_PAY", orderKey, "订单水卡支付", requestId, true, false);
    }

    /** Restore only the full frozen debit whose original order ledger flow is present. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public long refundDrinkCardOnce(Long shopId, Long userId, long positiveTenths, String orderId) {
        if (positiveTenths <= 0 || positiveTenths > MAX_ORDER_DRINK_CARD_TENTHS
                || orderId == null || !orderId.matches("[1-9][0-9]{0,18}")) throw exception(INVALID_ARGUMENT);
        long orderKey;
        try { orderKey = Long.parseLong(orderId); }
        catch (NumberFormatException ex) { throw exception(INVALID_ARGUMENT); }
        BarAssetFlowDO debit = findByRequestId(shopId, userId, "ORDER_PAY_CARD_V1:" + orderId);
        if (debit == null || !BarAssetType.DRINK_CARD.name().equals(debit.getAssetType())
                || !Objects.equals(debit.getItemId(), 0L) || !Objects.equals(debit.getDelta(), -positiveTenths)
                || !"ORDER_PAY".equals(debit.getBizType()) || !Objects.equals(debit.getBizId(), orderKey)) {
            throw exception(INVALID_ARGUMENT);
        }
        String requestId = "ORDER_REFUND_CARD_V1:" + orderId;
        shopService.lockShop(shopId);
        shopService.requireMember(userId);
        return changeInternal(shopId, userId, BarAssetType.DRINK_CARD, 0L, positiveTenths,
                "ORDER_REFUND", orderKey, "订单水卡支付退款", requestId, true, false);
    }

    /** Refund-gateway closure releases a prior reservation, even if the ticket was later disabled. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public long restoreOrderRefundAsset(Long shopId, Long userId, BarAssetType type, Long itemId,
                                        long positiveQty, String requestId) {
        if (positiveQty <= 0 || requestId == null || !requestId.startsWith("ORDER_REFUND_RELEASE_V1:")) {
            throw exception(INVALID_ARGUMENT);
        }
        shopService.lockShop(shopId);
        shopService.requireMember(userId);
        return changeInternal(shopId, userId, type, itemId, positiveQty, "ORDER_REFUND", null,
                "退款关闭退回赠送权益", requestId, false, true);
    }

    private long changeInternal(Long shopId, Long userId, BarAssetType type, Long itemId, long delta,
                                String bizType, Long bizId, String remark, String requestId,
                                boolean orderDrinkCardMutation, boolean skipTicketValidation) {
        if (StrUtil.isBlank(bizType) || bizType.length() > 20 || (remark != null && remark.length() > 200)) throw exception(INVALID_ARGUMENT);
        boolean validCardDebit = delta < 0 && "ORDER_PAY".equals(bizType) && bizId != null && bizId > 0
                && Objects.equals(requestId, "ORDER_PAY_CARD_V1:" + bizId) && -delta <= MAX_ORDER_DRINK_CARD_TENTHS;
        boolean validCardRefund = delta > 0 && "ORDER_REFUND".equals(bizType) && bizId != null && bizId > 0
                && Objects.equals(requestId, "ORDER_REFUND_CARD_V1:" + bizId) && delta <= MAX_ORDER_DRINK_CARD_TENTHS;
        if (orderDrinkCardMutation && (type != BarAssetType.DRINK_CARD || (!validCardDebit && !validCardRefund))) {
            throw exception(INVALID_ARGUMENT);
        }
        long normItemId = validateShape(shopId, userId, type, itemId, delta, requestId,
                orderDrinkCardMutation);
        String normRequestId = StrUtil.isBlank(requestId) ? null : StrUtil.trim(requestId);

        if (normRequestId != null) {
            BarAssetFlowDO existing = findByRequestId(shopId, userId, normRequestId);
            if (existing != null) {
                if (!sameRequest(existing, type, normItemId, delta, bizType, bizId, remark)) {
                    throw exception(IDEMPOTENCY_CONFLICT);
                }
                return existing.getAfterQty();
            }
        }

        if (!skipTicketValidation) validateTicket(shopId, type, normItemId);
        if (delta == 0) {
            return getQty(shopId, userId, type, normItemId);
        }
        LambdaUpdateWrapper<BarMemberAssetDO> uw = new LambdaUpdateWrapper<BarMemberAssetDO>()
                .setSql("qty = qty + " + delta)
                .eq(BarMemberAssetDO::getShopId, shopId)
                .eq(BarMemberAssetDO::getUserId, userId)
                .eq(BarMemberAssetDO::getAssetType, type.name())
                .eq(BarMemberAssetDO::getItemId, normItemId)
                .apply("qty + {0} >= 0", delta);
        int rows = assetMapper.update(null, uw);
        if (rows == 0) {
            if (delta < 0) {
                throw exception(ASSET_INSUFFICIENT);
            }
            // 新账户首笔入账；并发下唯一键冲突则退回更新路径
            BarMemberAssetDO row = new BarMemberAssetDO();
            row.setShopId(shopId);
            row.setUserId(userId);
            row.setAssetType(type.name());
            row.setItemId(normItemId);
            row.setQty(delta);
            try {
                assetMapper.insert(row);
            } catch (DuplicateKeyException e) {
                LambdaUpdateWrapper<BarMemberAssetDO> retry = new LambdaUpdateWrapper<BarMemberAssetDO>()
                        .setSql("qty = qty + " + delta)
                        .eq(BarMemberAssetDO::getShopId, shopId)
                        .eq(BarMemberAssetDO::getUserId, userId)
                        .eq(BarMemberAssetDO::getAssetType, type.name())
                        .eq(BarMemberAssetDO::getItemId, normItemId)
                        .apply("qty + {0} >= 0", delta);
                if (assetMapper.update(null, retry) == 0) {
                    throw exception(ASSET_INSUFFICIENT);
                }
            }
        }
        long after = getQty(shopId, userId, type, itemId);
        BarAssetFlowDO flow = new BarAssetFlowDO();
        flow.setShopId(shopId);
        flow.setUserId(userId);
        flow.setAssetType(type.name());
        flow.setItemId(normItemId);
        flow.setDelta(delta);
        flow.setAfterQty(after);
        flow.setBizType(bizType);
        flow.setBizId(bizId);
        flow.setRequestId(normRequestId);
        flow.setRemark(remark);
        // A duplicate after the balance update must abort the transaction, never return success.
        flowMapper.insert(flow);
        return after;
    }

    private long validateChange(Long shopId, Long userId, BarAssetType type, Long itemId, long delta,
                                String requestId) {
        long normalized = validateShape(shopId, userId, type, itemId, delta, requestId, false);
        validateTicket(shopId, type, normalized);
        return normalized;
    }

    private long validateShape(Long shopId, Long userId, BarAssetType type, Long itemId, long delta,
                               String requestId, boolean orderDrinkCardMutation) {
        if (shopId == null || userId == null || type == null || delta == Long.MIN_VALUE) {
            throw exception(INVALID_ARGUMENT);
        }
        long normItemId = itemId == null ? 0L : itemId;
        if (normItemId < 0) {
            throw exception(INVALID_ARGUMENT);
        }
        if (type == BarAssetType.TICKET) {
            if (normItemId == 0L) {
                throw exception(INVALID_ARGUMENT);
            }
        } else if (normItemId != 0L) {
            throw exception(INVALID_ARGUMENT);
        }
        if (type == BarAssetType.DRINK_CARD && delta % 5L != 0L
                && !orderDrinkCardMutation) {
            throw exception(INVALID_ARGUMENT);
        }
        if (requestId != null && !StrUtil.isBlank(requestId) && StrUtil.trim(requestId).length() > 64) {
            throw exception(INVALID_ARGUMENT);
        }
        return normItemId;
    }

    /** Live eligibility only applies to a new write, never to an already committed receipt. */
    private void validateTicket(Long shopId, BarAssetType type, long itemId) {
        if (type != BarAssetType.TICKET) return;
        BarTicketItemDO ticket = ticketItemMapper.selectOne(new LambdaQueryWrapper<BarTicketItemDO>()
                .eq(BarTicketItemDO::getId, itemId).eq(BarTicketItemDO::getShopId, shopId)
                .eq(BarTicketItemDO::getStatus, 0));
        if (ticket == null) throw exception(TICKET_NOT_FOUND);
    }

    public BarAssetFlowDO findByRequestId(Long shopId, Long userId, String requestId) {
        return flowMapper.selectOne(new LambdaQueryWrapper<BarAssetFlowDO>()
                .eq(BarAssetFlowDO::getShopId, shopId)
                .eq(BarAssetFlowDO::getUserId, userId)
                .eq(BarAssetFlowDO::getRequestId, requestId));
    }

    private boolean sameRequest(BarAssetFlowDO existing, BarAssetType type, long itemId, long delta,
                                String bizType, Long bizId, String remark) {
        return Objects.equals(existing.getAssetType(), type.name())
                && Objects.equals(existing.getItemId(), itemId)
                && Objects.equals(existing.getDelta(), delta)
                && Objects.equals(existing.getBizType(), bizType)
                && Objects.equals(existing.getBizId(), bizId)
                && Objects.equals(existing.getRemark(), remark);
    }

    public long getQty(Long shopId, Long userId, BarAssetType type, Long itemId) {
        long normItemId = itemId == null ? 0L : itemId;
        BarMemberAssetDO row = assetMapper.selectOne(new LambdaQueryWrapper<BarMemberAssetDO>()
                .eq(BarMemberAssetDO::getShopId, shopId)
                .eq(BarMemberAssetDO::getUserId, userId)
                .eq(BarMemberAssetDO::getAssetType, type.name())
                .eq(BarMemberAssetDO::getItemId, normItemId));
        return row == null ? 0L : row.getQty();
    }

    /** 钱包汇总（全部资产类型） */
    public WalletVO wallet(Long shopId, Long userId) {
        List<BarMemberAssetDO> rows = assetMapper.selectList(new LambdaQueryWrapper<BarMemberAssetDO>()
                .eq(BarMemberAssetDO::getShopId, shopId)
                .eq(BarMemberAssetDO::getUserId, userId));
        Map<Long, String> ticketNames = ticketItemMapper.selectList(new LambdaQueryWrapper<BarTicketItemDO>()
                        .eq(BarTicketItemDO::getShopId, shopId)).stream()
                .collect(Collectors.toMap(BarTicketItemDO::getId, BarTicketItemDO::getName));
        WalletVO vo = new WalletVO();
        vo.balanceFen = qtyOf(rows, BarAssetType.BALANCE, 0L);
        vo.drinkCardTenths = qtyOf(rows, BarAssetType.DRINK_CARD, 0L);
        vo.chip = qtyOf(rows, BarAssetType.CHIP, 0L);
        vo.fragment = qtyOf(rows, BarAssetType.FRAGMENT, 0L);
        vo.tickets = rows.stream()
                .filter(r -> BarAssetType.TICKET.name().equals(r.getAssetType()) && r.getQty() > 0)
                .map(r -> new TicketVO(r.getItemId(),
                        ticketNames.getOrDefault(r.getItemId(), "未知券种"),
                        r.getQty()))
                .toList();
        return vo;
    }

    private long qtyOf(List<BarMemberAssetDO> rows, BarAssetType type, long itemId) {
        return rows.stream()
                .filter(r -> type.name().equals(r.getAssetType()) && r.getItemId() == itemId)
                .mapToLong(BarMemberAssetDO::getQty).sum();
    }

    /** 配置边界校验，复用记账的券种、单位与请求限制。 */
    public long validateGrant(Long shopId, BarAssetType type, Long itemId, long qty) {
        if (qty <= 0) throw exception(INVALID_ARGUMENT);
        return validateChange(shopId, 0L, type, itemId, qty, null);
    }

    /** 一次核销扣一张；相同操作键重试返回历史结果。桌号仅为上下文备注。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public long redeemTicket(Long shopId, Long userId, Long itemId, Long tableId, String requestId) {
        if (tableId != null && tableId <= 0) throw exception(INVALID_ARGUMENT);
        return changeOnce(shopId, userId, BarAssetType.TICKET, itemId, -1L,
                "CONSUME", null, tableId == null ? "核销入场券" : "核销入场券(桌" + tableId + ")", requestId);
    }

    /** 资产流水分页 */
    public PageResult<AssetFlowVO> records(Long shopId, Long userId, String assetType, Long itemId,
                                           PageParam pageParam) {
        LambdaQueryWrapper<BarAssetFlowDO> w = new LambdaQueryWrapper<BarAssetFlowDO>()
                .eq(BarAssetFlowDO::getShopId, shopId)
                .eq(BarAssetFlowDO::getUserId, userId)
                .eq(StrUtil.isNotBlank(assetType), BarAssetFlowDO::getAssetType, assetType)
                .eq(itemId != null, BarAssetFlowDO::getItemId, itemId)
                .orderByDesc(BarAssetFlowDO::getId);
        Page<BarAssetFlowDO> page = flowMapper.selectPage(new Page<>(pageParam.getPageNo(), pageParam.getPageSize()), w);
        Map<Long, String> ticketNames = ticketItemMapper.selectList(new LambdaQueryWrapper<BarTicketItemDO>()
                        .eq(BarTicketItemDO::getShopId, shopId)).stream()
                .collect(Collectors.toMap(BarTicketItemDO::getId, BarTicketItemDO::getName));
        List<AssetFlowVO> list = page.getRecords().stream()
                .map(f -> new AssetFlowVO(f.getId(), f.getAssetType(), f.getItemId(),
                        f.getItemId() != null && f.getItemId() > 0
                                ? ticketNames.getOrDefault(f.getItemId(), "未知券种") : null,
                        f.getDelta(), f.getAfterQty(), f.getBizType(), f.getBizId(), f.getRequestId(),
                        f.getRemark(), f.getCreateTime()))
                .toList();
        return new PageResult<>(list, page.getTotal());
    }

    // ---------------- VO（前端契约，字段即 JSON 键） ----------------

    public record TicketVO(Long itemId, String name, Long qty) {
    }

    public static class WalletVO {
        public Long balanceFen;
        public Long drinkCardTenths;
        public Long chip;
        public Long fragment;
        public List<TicketVO> tickets;
    }

    public record AssetFlowVO(Long id, String assetType, Long itemId, String itemName, Long delta, Long afterQty,
                              String bizType, Long bizId, String requestId, String remark, java.time.LocalDateTime createTime) {
    }
}
