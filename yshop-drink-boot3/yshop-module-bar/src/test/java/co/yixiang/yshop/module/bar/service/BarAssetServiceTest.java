package co.yixiang.yshop.module.bar.service;

import co.yixiang.yshop.framework.common.pojo.PageParam;
import co.yixiang.yshop.framework.test.core.ut.BaseDbUnitTest;
import co.yixiang.yshop.module.bar.dal.dataobject.BarTicketItemDO;
import co.yixiang.yshop.module.bar.dal.mysql.BarTicketItemMapper;
import co.yixiang.yshop.module.bar.enums.BarAssetType;
import co.yixiang.yshop.module.bar.enums.ErrorCodeConstants;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;

import static co.yixiang.yshop.framework.test.core.util.AssertUtils.assertServiceException;
import static org.junit.jupiter.api.Assertions.*;

/**
 * 资产服务 H2 单测：入账/出账/不足/流水查询。
 */
@Import(BarAssetService.class)
class BarAssetServiceTest extends BaseDbUnitTest {

    @Resource
    private BarAssetService assetService;

    @Resource
    private BarTicketItemMapper ticketItemMapper;

    @MockitoBean
    private BarShopService shopService;

    private static final Long SHOP = 1001L;
    private static final Long USER = 90001L;

    @Test
    void grantCreatesAccountThenAccumulates() {
        assertEquals(8800L, assetService.change(SHOP, USER, BarAssetType.BALANCE, 0L, 8800L, "RECHARGE", null, "首充"));
        assertEquals(18800L, assetService.change(SHOP, USER, BarAssetType.BALANCE, 0L, 10000L, "RECHARGE", null, "二充"));
        assertEquals(18800L, assetService.getQty(SHOP, USER, BarAssetType.BALANCE, 0L));
    }

    @Test
    void consumeReducesAndRecordsFlow() {
        assetService.change(SHOP, USER, BarAssetType.DRINK_CARD, 0L, 150L, "GRANT", null, "礼包");
        long after = assetService.change(SHOP, USER, BarAssetType.DRINK_CARD, 0L, -15L, "CONSUME", 9L, "点单扣卡");
        assertEquals(135L, after);
        var page = assetService.records(SHOP, USER, "DRINK_CARD", null, new PageParam());
        assertEquals(2, page.getList().size());
        assertEquals(-15L, page.getList().get(0).delta());
        assertEquals(135L, page.getList().get(0).afterQty());
        assertEquals(0L, page.getList().get(0).itemId());
    }

    @Test
    void overDrawRejected() {
        assertServiceException(() -> assetService.change(SHOP, USER, BarAssetType.DRINK_CARD, 0L, -5L, "CONSUME", null, null),
                ErrorCodeConstants.ASSET_INSUFFICIENT);
    }

    @Test
    void ticketFlowIsolatedPerItem() {
        insertTicket(1L, 0);
        insertTicket(2L, 0);
        assetService.change(SHOP, USER, BarAssetType.TICKET, 1L, 2L, "GRANT", null, "铂金券x2");
        assetService.change(SHOP, USER, BarAssetType.TICKET, 2L, 1L, "GRANT", null, "星耀券x1");
        assertEquals(2L, assetService.getQty(SHOP, USER, BarAssetType.TICKET, 1L));
        assertEquals(1L, assetService.getQty(SHOP, USER, BarAssetType.TICKET, 2L));
        assertEquals(0L, assetService.getQty(SHOP, USER, BarAssetType.TICKET, 3L));
    }

    @Test
    void walletAggregatesAllTypes() {
        insertTicket(1L, 0);
        assetService.change(SHOP, USER, BarAssetType.BALANCE, 0L, 5000L, "RECHARGE", null, null);
        assetService.change(SHOP, USER, BarAssetType.DRINK_CARD, 0L, 30L, "GRANT", null, null);
        assetService.change(SHOP, USER, BarAssetType.TICKET, 1L, 1L, "GRANT", null, null);
        assetService.change(SHOP, USER, BarAssetType.CHIP, 0L, 2000L, "GRANT", null, null);
        BarAssetService.WalletVO vo = assetService.wallet(SHOP, USER);
        assertEquals(5000L, vo.balanceFen);
        assertEquals(30L, vo.drinkCardTenths);
        assertEquals(2000L, vo.chip);
        assertEquals(1, vo.tickets.size());
        assertEquals(1L, vo.tickets.get(0).itemId());
    }

    @Test
    void zeroDeltaIsNoop() {
        assertEquals(0L, assetService.change(SHOP, USER, BarAssetType.FRAGMENT, 0L, 0L, "ADJUST", null, null));
        var page = assetService.records(SHOP, USER, null, null, new PageParam());
        assertEquals(0, page.getList().size());
    }

    @Test
    void drinkCardUsesHalfCardGranularity() {
        assertEquals(5L, assetService.change(SHOP, USER, BarAssetType.DRINK_CARD, 0L, 5L,
                "GRANT", null, "半张"));
        assertServiceException(() -> assetService.change(SHOP, USER, BarAssetType.DRINK_CARD, 0L, 1L,
                "GRANT", null, "非法十分之一张"), ErrorCodeConstants.INVALID_ARGUMENT);
    }

    @Test
    void orderDebitAllowsOneTenthButKeepsManualAdjustmentGranularityAndIsIdempotent() {
        assetService.change(SHOP, USER, BarAssetType.DRINK_CARD, 0L, 5L, "GRANT", null, "半张");

        assertEquals(4L, assetService.consumeDrinkCardOnce(SHOP, USER, 1L, "1234567890123456789"));
        assertEquals(4L, assetService.consumeDrinkCardOnce(SHOP, USER, 1L, "1234567890123456789"));
        assertServiceException(() -> assetService.changeOnce(SHOP, USER, BarAssetType.DRINK_CARD, 0L, -1L,
                "ADJUST", null, "手工扣减", "manual-card-tenth"), ErrorCodeConstants.INVALID_ARGUMENT);

        var page = assetService.records(SHOP, USER, "DRINK_CARD", null, new PageParam());
        assertEquals(2, page.getTotal());
        assertEquals(-1L, page.getList().get(0).delta());
        assertEquals("ORDER_PAY", page.getList().get(0).bizType());
    }

    @Test
    void originalDrinkCardDebitCanBeReturnedOnlyOnceByExactAmount() {
        String orderId = "1234567890123456789";
        assetService.change(SHOP, USER, BarAssetType.DRINK_CARD, 0L, 50L, "GRANT", null, "synthetic seed");
        assertEquals(35L, assetService.consumeDrinkCardOnce(SHOP, USER, 15L, orderId));
        assertServiceException(() -> assetService.refundDrinkCardOnce(SHOP, USER, 10L, orderId),
                ErrorCodeConstants.INVALID_ARGUMENT);
        assertEquals(50L, assetService.refundDrinkCardOnce(SHOP, USER, 15L, orderId));
        assertEquals(50L, assetService.refundDrinkCardOnce(SHOP, USER, 15L, orderId));
        assertEquals(3L, assetService.records(SHOP, USER, "DRINK_CARD", null, new PageParam()).getTotal());
        assertEquals(50L, assetService.getQty(SHOP, USER, BarAssetType.DRINK_CARD, 0L));
    }

    @Test
    void nonTicketItemAndUnknownTicketAreRejected() {
        assertServiceException(() -> assetService.change(SHOP, USER, BarAssetType.CHIP, 9L, 1L,
                "GRANT", null, null), ErrorCodeConstants.INVALID_ARGUMENT);
        assertServiceException(() -> assetService.change(SHOP, USER, BarAssetType.TICKET, 99L, 1L,
                "GRANT", null, null), ErrorCodeConstants.TICKET_NOT_FOUND);
    }

    @Test
    void changeOnceIsIdempotentAndRejectsConflictingRetry() {
        assertEquals(100L, assetService.changeOnce(SHOP, USER, BarAssetType.BALANCE, 0L, 100L,
                "RECHARGE", 7L, "充值", "order-7"));
        assertEquals(100L, assetService.changeOnce(SHOP, USER, BarAssetType.BALANCE, 0L, 100L,
                "RECHARGE", 7L, "充值", "order-7"));
        assertServiceException(() -> assetService.changeOnce(SHOP, USER, BarAssetType.BALANCE, 0L, 200L,
                "RECHARGE", 7L, "充值", "order-7"), ErrorCodeConstants.IDEMPOTENCY_CONFLICT);
        var page = assetService.records(SHOP, USER, "BALANCE", null, new PageParam());
        assertEquals(1, page.getTotal());
    }

    @Test
    void changeOnceRequiresARequestId() {
        assertServiceException(() -> assetService.changeOnce(SHOP, USER, BarAssetType.BALANCE, 0L, 100L,
                "RECHARGE", null, null, " "), ErrorCodeConstants.INVALID_ARGUMENT);
    }

    private void insertTicket(Long id, int status) {
        BarTicketItemDO ticket = new BarTicketItemDO();
        ticket.setId(id);
        ticket.setShopId(SHOP);
        ticket.setName("券" + id);
        ticket.setDenomFen(8800);
        ticket.setStatus(status);
        ticketItemMapper.insert(ticket);
    }
}
