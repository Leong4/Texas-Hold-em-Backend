package co.yixiang.yshop.module.order.service.recharge;

import co.yixiang.yshop.framework.test.core.ut.BaseMockitoUnitTest;
import co.yixiang.yshop.module.member.api.user.MemberUserApi;
import co.yixiang.yshop.module.member.service.user.MemberUserService;
import co.yixiang.yshop.module.member.service.userbill.UserBillService;
import co.yixiang.yshop.module.order.dal.dataobject.recharge.RechargeOrderDO;
import co.yixiang.yshop.module.order.dal.mysql.recharge.RechargeOrderMapper;
import co.yixiang.yshop.module.pay.v3.api.WechatJsapiPayParameters;
import co.yixiang.yshop.module.pay.v3.api.WechatMerchantIdentity;
import co.yixiang.yshop.module.pay.v3.api.WechatPaymentFact;
import co.yixiang.yshop.module.pay.v3.api.WechatPaymentQuery;
import co.yixiang.yshop.module.pay.v3.api.WechatV3Gateway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** #033 充值：金额校验 / 下单 / 回调幂等入账 / 查单兜底。 */
public class MemberRechargeServiceTest extends co.yixiang.yshop.framework.test.core.ut.BaseMockitoUnitTest {

    @Mock
    private WechatV3Gateway gateway;
    @Mock
    private RechargeOrderMapper rechargeOrders;
    @Mock
    private MemberUserApi memberUserApi;
    @Mock
    private MemberUserService memberUserService;
    @Mock
    private UserBillService billService;
    @Mock
    private PlatformTransactionManager transactionManager;

    private MemberRechargeService service;
    private RechargeOrderDO currentOrder;
    private RechargeOrderDO order() { return currentOrder; }

    private static final Long UID = 7L;
    private static final String OPENID = "openid-r";

    @BeforeEach
    void setUp() {
        // 纯 Mockito 环境下初始化 MP lambda 列缓存（LambdaUpdateWrapper 需要）
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(
                new org.apache.ibatis.builder.MapperBuilderAssistant(
                        new com.baomidou.mybatisplus.core.MybatisConfiguration(), ""),
                co.yixiang.yshop.module.order.dal.dataobject.recharge.RechargeOrderDO.class);
        service = new MemberRechargeService(gateway, rechargeOrders, memberUserApi,
                memberUserService, billService, transactionManager, 1000L);
        lenient().when(gateway.isEnabled()).thenReturn(true);
        lenient().when(gateway.merchantIdentity()).thenReturn(new WechatMerchantIdentity("wx-app", "mch-r"));
        lenient().when(memberUserApi.getVerifiedRoutineOpenId(UID)).thenReturn(OPENID);
        lenient().when(rechargeOrders.insert(any(RechargeOrderDO.class))).thenAnswer(inv -> {
            inv.getArgument(0, RechargeOrderDO.class).setId(66L);
            return 1;
        });
        lenient().when(rechargeOrders.update(org.mockito.ArgumentMatchers.isNull(), org.mockito.ArgumentMatchers.any())).thenAnswer(inv -> {
            // 模拟 DB：wrapper 含 PAID/CLOSED 终态时同步内存对象，使后续 selectById 反映状态
            com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<RechargeOrderDO> w = inv.getArgument(1);
            if (w != null && w.getParamNameValuePairs() != null) {
                if (w.getParamNameValuePairs().containsValue("PAID")) order().setStatus("PAID");
                if (w.getParamNameValuePairs().containsValue("CLOSED")) order().setStatus("CLOSED");
            }
            return 1;
        });
        lenient().when(rechargeOrders.updateById(any(RechargeOrderDO.class))).thenReturn(1);
    }

    private WechatPaymentFact paidFact(String outTradeNo, long fen) {
        return new WechatPaymentFact(outTradeNo, "wx-txn-1", "wx-app", "mch-r", fen, "CNY",
                "SUCCESS", OffsetDateTime.now());
    }

    @Test
    void createValidatesAmountAndPresets() {
        assertThrows(RuntimeException.class, () -> service.create(UID, 0L));
        assertThrows(RuntimeException.class, () -> service.create(UID, 250_001L));
        assertThrows(RuntimeException.class, () -> service.create(UID, 999L)); // 非整数元
        assertEquals(List.of(5000L, 10000L, 20000L, 50000L), service.presetAmounts());
    }

    @Test
    void createReturnsJsapiParametersAndMarksOrderNumber() {
        lenient().when(gateway.prepay(any())).thenReturn(new WechatJsapiPayParameters(
                "wx-app", "ts", "nonce", "prepay_id=r", "RSA", "sign"));
        Map<String, Object> resp = service.create(UID, 5000L);
        assertEquals(66L, ((Number) resp.get("rechargeId")).longValue());
        assertEquals("RC66", resp.get("outTradeNo"));
        verify(gateway).prepay(org.mockito.ArgumentMatchers.argThat(req ->
                "RC66".equals(req.outTradeNo()) && req.amountFen() == 5000L && OPENID.equals(req.openid())));
    }

    @Test
    void prepayFailureClosesOrderAndRejects() {
        lenient().when(gateway.prepay(any())).thenThrow(new IllegalStateException("gateway down"));
        assertThrows(RuntimeException.class, () -> service.create(UID, 5000L));
        verify(rechargeOrders, atLeastOnce()).update(org.mockito.ArgumentMatchers.isNull(),
                org.mockito.ArgumentMatchers.argThat(w -> w != null));
    }

    @Test
    void callbackCreditsOnceAndIsIdempotent() {
        RechargeOrderDO order = new RechargeOrderDO();
        order.setId(66L);
        order.setOutTradeNo("RC66");
        order.setUid(UID);
        order.setAmountFen(5000L);
        order.setStatus("CREATED");
        currentOrder = order;
        lenient().when(rechargeOrders.lockByOutTradeNo("RC66")).thenReturn(order);
        lenient().when(memberUserService.incMoneyAndReturn(eq(UID), eq(new BigDecimal("50.00")))).thenReturn(new BigDecimal("50.00"));

        assertTrue(service.applyPaymentFact(paidFact("RC66", 5000L)));
        verify(memberUserService).incMoneyAndReturn(eq(UID), eq(new BigDecimal("50.00")));
        verify(billService).save(org.mockito.ArgumentMatchers.argThat(b ->
                "余额充值".equals(b.getTitle()) && b.getNumber().compareTo(new BigDecimal("50.00")) == 0));

        // 幂等：PAID 后重复回调不再入账
        order.setStatus("PAID");
        assertTrue(service.applyPaymentFact(paidFact("RC66", 5000L)));
        verify(memberUserService).incMoneyAndReturn(eq(UID), eq(new BigDecimal("50.00"))); // 仍只 1 次
    }

    @Test
    void callbackAmountMismatchIsRejectedWithoutCredit() {
        RechargeOrderDO order = new RechargeOrderDO();
        order.setId(66L);
        order.setOutTradeNo("RC66");
        order.setUid(UID);
        order.setAmountFen(5000L);
        order.setStatus("CREATED");
        currentOrder = order;
        lenient().when(rechargeOrders.lockByOutTradeNo("RC66")).thenReturn(order);
        assertThrows(RuntimeException.class, () -> service.applyPaymentFact(paidFact("RC66", 4999L)));
        verify(memberUserService, never()).incMoneyAndReturn(anyLong(), any());
    }

    @Test
    void statusQueryFallbackCreditsPaidFact() {
        RechargeOrderDO order = new RechargeOrderDO();
        order.setId(66L);
        order.setOutTradeNo("RC66");
        order.setUid(UID);
        order.setAmountFen(5000L);
        order.setStatus("CREATED");
        currentOrder = order;
        lenient().when(rechargeOrders.selectByIdAndUid(66L, UID)).thenReturn(order);
        lenient().when(rechargeOrders.selectById(66L)).thenReturn(order);
        lenient().when(rechargeOrders.lockByOutTradeNo("RC66")).thenReturn(order);
        lenient().when(gateway.query(org.mockito.ArgumentMatchers.any(WechatPaymentQuery.class)))
                .thenReturn(paidFact("RC66", 5000L));
        lenient().when(memberUserService.incMoneyAndReturn(eq(UID), eq(new BigDecimal("50.00")))).thenReturn(new BigDecimal("50.00"));

        Map<String, Object> state = service.status(UID, 66L);
        assertEquals("PAID", state.get("status"));
        verify(memberUserService).incMoneyAndReturn(eq(UID), eq(new BigDecimal("50.00")));
    }

    @Test
    void unknownOutTradeNoIsSwallowedToStopWechatRetries() {
        lenient().when(rechargeOrders.lockByOutTradeNo("RC999")).thenReturn(null);
        assertTrue(service.applyPaymentFact(paidFact("RC999", 5000L)));
        verify(memberUserService, never()).incMoneyAndReturn(anyLong(), any());
    }
}
