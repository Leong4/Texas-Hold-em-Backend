package co.yixiang.yshop.module.bar.service;

import co.yixiang.yshop.framework.common.exception.ServiceException;
import co.yixiang.yshop.framework.test.core.ut.BaseDbUnitTest;
import co.yixiang.yshop.module.bar.enums.BarAssetType;
import co.yixiang.yshop.module.bar.service.engine.BarBusinessDay;
import co.yixiang.yshop.module.member.api.user.MemberUserApi;
import co.yixiang.yshop.module.member.api.user.dto.MemberUserRespDTO;
import co.yixiang.yshop.module.pay.mq.message.PayNoticeMessage;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.jdbc.Sql;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/** Separate reviewer-owned scenarios; synthetic fixtures only, no running service or production DB. */
@Import({BarAssetService.class, BarOrderGrantService.class, BarShopService.class,
        BarSkuGrantService.class, BarSeasonService.class, BarScoreService.class, ObjectMapper.class})
@TestPropertySource(properties={
        "spring.datasource.url=${bar.audit.jdbc-url:jdbc:h2:mem:barindependent;MODE=MYSQL;DATABASE_TO_UPPER=false;NON_KEYWORDS=value;}",
        "spring.sql.init.schema-locations=${bar.audit.schema:classpath:/sql/bar_full_test.sql}",
        "spring.sql.init.mode=always", "spring.datasource.username=${bar.audit.jdbc-user:sa}"})
@Sql(scripts="/sql/bar_full_clean.sql", executionPhase=Sql.ExecutionPhase.AFTER_TEST_METHOD)
class BarIndependentAcceptanceTest extends BaseDbUnitTest {
    @Resource BarOrderGrantService grants;
    @Resource BarAssetService assets;
    @Resource BarSkuGrantService skus;
    @Resource BarSeasonService seasons;
    @Resource BarScoreService scores;
    @Resource javax.sql.DataSource dataSource;
    @MockitoBean MemberUserApi members;
    JdbcTemplate jdbc;
    static final long SHOP=1001, USER=90001;

    @BeforeEach void setup() {
        jdbc=new JdbcTemplate(dataSource);
        jdbc.update("INSERT INTO bar_shop(id,name,status) VALUES(1001,'reviewer shop',0),(1002,'reviewer other shop',0)");
        jdbc.update("UPDATE bar_shop SET mall_shop_id=id"); // Explicit legacy test mapping.
        jdbc.update("INSERT INTO bar_ticket_item(id,shop_id,name,denom_fen,status) VALUES(1,1001,'local',0,0),(2,1002,'foreign',0,0)");
        jdbc.update("INSERT INTO yshop_store_product(id,shop_id,deleted) VALUES(77,1001,0)");
        jdbc.update("INSERT INTO yshop_store_order(id,order_id,uid,shop_id,paid) VALUES(1,'review1',90001,1001,1)");
        jdbc.update("INSERT INTO yshop_store_order_cart_info(id,order_id,product_id,number) VALUES(1,'review1',77,2)");
        when(members.getUser(anyLong())).thenAnswer(i -> member(i.getArgument(0)));
    }
    MemberUserRespDTO member(long user) {
        var member=new MemberUserRespDTO(); member.setId(user); member.setStatus(0); return member;
    }
    void configured() {
        skus.upsert(SHOP,77L,BarAssetType.CHIP,0L,10);
        skus.upsert(SHOP,77L,BarAssetType.TICKET,1L,1);
    }
    long flowCount() { return jdbc.queryForObject("SELECT COUNT(*) FROM bar_asset_flow WHERE biz_type='ORDER'",Long.class); }

    @Test void distinctMallDomainUsesBarMappingForConfigurationAndCashGrants() {
        jdbc.update("UPDATE bar_shop SET mall_shop_id=2 WHERE id=1001");
        jdbc.update("UPDATE yshop_store_product SET shop_id=2 WHERE id=77");
        jdbc.update("UPDATE yshop_store_order SET shop_id=2 WHERE order_id='review1'");
        configured();assertEquals(1001L,grants.paidOrderShop("review1"));
        assertEquals(2,grants.onOrderPaid("review1"));assertEquals(20,assets.getQty(SHOP,USER,BarAssetType.CHIP,0L));
        assertEquals(0,assets.getQty(2L,USER,BarAssetType.CHIP,0L));
    }

    @Test void missingAmbiguousAndChangedFrozenCardMappingNeverGrantToAnotherStore() {
        jdbc.update("UPDATE bar_shop SET mall_shop_id=2 WHERE id=1001");
        jdbc.update("UPDATE yshop_store_product SET shop_id=2 WHERE id=77");
        jdbc.update("UPDATE yshop_store_order SET shop_id=2,pay_asset='DRINK_CARD',drink_card_shop_id=1002 WHERE order_id='review1'");
        configured();assertThrows(RuntimeException.class,()->grants.onOrderPaid("review1"));assertEquals(0,flowCount());
        jdbc.update("UPDATE yshop_store_order SET drink_card_shop_id=1001 WHERE order_id='review1'");
        jdbc.update("UPDATE bar_shop SET mall_shop_id=2 WHERE id=1002");
        assertThrows(RuntimeException.class,()->grants.onOrderPaid("review1"));
        jdbc.update("UPDATE bar_shop SET mall_shop_id=NULL");
        assertThrows(RuntimeException.class,()->grants.onOrderPaid("review1"));assertEquals(0,flowCount());
        jdbc.update("UPDATE bar_shop SET mall_shop_id=2 WHERE id=1001");
        assertEquals(2,grants.onOrderPaid("review1"));assertEquals(20,assets.getQty(SHOP,USER,BarAssetType.CHIP,0L));
    }

    @Test void secondItemFailureRollsBackFirstAndRetryIgnoresChangedSkuPlan() {
        configured();
        when(members.getUser(USER)).thenAnswer(i -> {
            jdbc.update("UPDATE bar_ticket_item SET status=1 WHERE id=1"); return member(USER);
        });
        assertThrows(ServiceException.class,()->grants.onOrderPaid("review1"));
        String frozen=grants.status("review1").getPlanJson();
        assertEquals("FAILED",grants.status("review1").getStatus());
        assertEquals(0,assets.getQty(SHOP,USER,BarAssetType.CHIP,0L)); assertEquals(0,flowCount());
        jdbc.update("UPDATE bar_ticket_item SET status=0 WHERE id=1");
        doReturn(member(USER)).when(members).getUser(USER);
        skus.upsert(SHOP,77L,BarAssetType.CHIP,0L,99);
        skus.upsert(SHOP,77L,BarAssetType.FRAGMENT,0L,5);
        assertEquals(2,grants.onOrderPaid("review1"));
        assertEquals(frozen,grants.status("review1").getPlanJson());
        assertEquals(20,assets.getQty(SHOP,USER,BarAssetType.CHIP,0L));
        assertEquals(2,assets.getQty(SHOP,USER,BarAssetType.TICKET,1L));
        assertEquals(0,assets.getQty(SHOP,USER,BarAssetType.FRAGMENT,0L)); assertEquals(2,flowCount());
    }

    @Test void refundedFailedOrderCannotRetryItsFrozenPlan() {
        configured(); when(members.getUser(USER)).thenReturn(null);
        assertThrows(ServiceException.class,()->grants.onOrderPaid("review1"));
        String frozen=grants.status("review1").getPlanJson();
        jdbc.update("UPDATE yshop_store_order SET refund_status=1 WHERE order_id='review1'");
        when(members.getUser(USER)).thenReturn(member(USER));
        assertThrows(ServiceException.class,()->grants.onOrderPaid("review1"));
        assertEquals(frozen,grants.status("review1").getPlanJson()); assertEquals(0,flowCount());
    }

    @Test void foreignTicketInLegacyConfigurationCannotCreditAnyAsset() {
        skus.upsert(SHOP,77L,BarAssetType.CHIP,0L,10);
        jdbc.update("INSERT INTO bar_sku_grant(shop_id,product_id,asset_type,item_id,qty) VALUES(1001,77,'TICKET',2,1)");
        assertThrows(ServiceException.class,()->grants.onOrderPaid("review1"));
        assertEquals("FAILED",grants.status("review1").getStatus()); assertEquals(0,flowCount());
        assertEquals(0,assets.getQty(SHOP,USER,BarAssetType.CHIP,0L));
    }

    @Test void redemptionKeysAreScopedToShopButCannotChangeTicketOrTable() {
        assets.change(SHOP,USER,BarAssetType.TICKET,1L,2,"GRANT",null,"synthetic");
        assets.change(1002L,USER,BarAssetType.TICKET,2L,2,"GRANT",null,"synthetic");
        assertEquals(1,assets.redeemTicket(SHOP,USER,1L,1L,"review-redemption"));
        assertEquals(1,assets.redeemTicket(SHOP,USER,1L,1L,"review-redemption"));
        assertThrows(ServiceException.class,()->assets.redeemTicket(SHOP,USER,1L,2L,"review-redemption"));
        assertThrows(ServiceException.class,()->assets.redeemTicket(SHOP,USER,2L,1L,"review-redemption"));
        assertEquals(1,assets.redeemTicket(1002L,USER,2L,1L,"review-redemption"));
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM bar_asset_flow WHERE biz_type='CONSUME'",Long.class));
    }

    @Test void utcHostUsesShanghaiClockForCurrentSeasonAndSettlementGuard() {
        TimeZone original=TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
            LocalDateTime shanghaiNow=LocalDateTime.now(ZoneId.of("Asia/Shanghai"));
            assertTrue(Math.abs(Duration.between(shanghaiNow,BarBusinessDay.now()).toSeconds())<2);
            LocalDate day=BarBusinessDay.bizDateOf(shanghaiNow);
            Long season=seasons.createSeason(SHOP,"UTC reviewer",day.atTime(12,0),day.plusDays(2).atTime(12,0),0,0);
            assertEquals(season,seasons.currentSeason(SHOP).getId());
            jdbc.update("INSERT INTO bar_score_rule(shop_id,season_id,format_code,format_name,seat_point,status) VALUES(1001,0,'REVIEW','review',1,0)");
            // DATETIME(0) rounds fractional seconds in MySQL. A started fixture must
            // use the stored precision, otherwise rounding may move it into the future.
            Long game=scores.createTournament(SHOP,"REVIEW","UTC reviewer",shanghaiNow.withNano(0));
            assertEquals(1,scores.settle(game,List.of(new BarScoreService.SettleItem(USER,1,0,null))).totalPoints());
            assertThrows(ServiceException.class,()->scores.dailyAbsentSettle(SHOP,day));
        } finally { TimeZone.setDefault(original); }
    }

    @Test void successfulRedemptionRetryStillReturnsReceiptAfterTicketIsDisabled() {
        assets.change(SHOP,USER,BarAssetType.TICKET,1L,2,"GRANT",null,"synthetic");
        assertEquals(1,assets.redeemTicket(SHOP,USER,1L,1L,"lost-response"));
        jdbc.update("UPDATE bar_ticket_item SET status=1 WHERE id=1");
        assertEquals(1,assets.redeemTicket(SHOP,USER,1L,1L,"lost-response"));
        assertEquals(1,assets.getQty(SHOP,USER,BarAssetType.TICKET,1L));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM bar_asset_flow WHERE biz_type='CONSUME'",Long.class));
    }

    @Test void disabledOrderWithInactiveTicketMustNotBeAutomaticallyGrantedAfterReenable() {
        configured(); grants.setAutoEnabled(SHOP,false);
        jdbc.update("UPDATE bar_ticket_item SET status=1 WHERE id=1");
        var event=new PayNoticeMessage(); event.setOrderId("review1");
        grants.onPayNotice(event);
        String firstStatus=grants.status("review1").getStatus();
        String firstPlan=grants.status("review1").getPlanJson();
        jdbc.update("UPDATE bar_ticket_item SET status=0 WHERE id=1");
        skus.upsert(SHOP,77L,BarAssetType.CHIP,0L,99);
        grants.setAutoEnabled(SHOP,true); grants.onPayNotice(event);
        assertAll(
                ()->assertEquals("DISABLED",firstStatus),
                ()->assertNotNull(firstPlan),
                ()->assertEquals("DISABLED",grants.status("review1").getStatus()),
                ()->assertEquals(0,flowCount()),
                ()->assertEquals(0,assets.getQty(SHOP,USER,BarAssetType.CHIP,0L)));
        assertEquals(2,grants.onOrderPaid("review1"));
        assertEquals(firstPlan,grants.status("review1").getPlanJson());
        assertEquals(20,assets.getQty(SHOP,USER,BarAssetType.CHIP,0L));
        assertEquals(2,assets.getQty(SHOP,USER,BarAssetType.TICKET,1L));
    }
}
