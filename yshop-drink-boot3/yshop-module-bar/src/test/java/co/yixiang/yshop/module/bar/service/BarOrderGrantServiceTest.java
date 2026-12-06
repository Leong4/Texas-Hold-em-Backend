package co.yixiang.yshop.module.bar.service;

import co.yixiang.yshop.framework.test.core.ut.BaseDbUnitTest;
import co.yixiang.yshop.framework.common.exception.ServiceException;
import co.yixiang.yshop.framework.security.core.service.SecurityFrameworkService;
import co.yixiang.yshop.framework.security.core.util.SecurityFrameworkUtils;
import co.yixiang.yshop.module.bar.controller.admin.BarAdminController;
import co.yixiang.yshop.module.bar.controller.app.AppBarController;
import co.yixiang.yshop.module.bar.dal.dataobject.BarSkuGrantDO;
import co.yixiang.yshop.module.bar.dal.mysql.*;
import co.yixiang.yshop.module.bar.enums.BarAssetType;
import co.yixiang.yshop.module.member.api.user.MemberUserApi;
import co.yixiang.yshop.module.member.api.user.dto.MemberUserRespDTO;
import co.yixiang.yshop.module.order.api.OrderRefundBenefitApi;
import co.yixiang.yshop.module.pay.mq.message.PayNoticeMessage;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.*;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.context.ApplicationEventPublisher;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Real isolated SQL/transaction regressions; optional ephemeral MySQL parameters reuse the score audit harness. */
@Import({BarAssetService.class,BarOrderGrantService.class,BarShopService.class,BarSkuGrantService.class})
@TestPropertySource(properties={
    "spring.datasource.url=${bar.audit.jdbc-url:jdbc:h2:mem:bargrant;MODE=MYSQL;DATABASE_TO_UPPER=false;NON_KEYWORDS=value;}",
    "spring.sql.init.schema-locations=${bar.audit.schema:classpath:/sql/bar_full_test.sql}","spring.sql.init.mode=always",
    "spring.datasource.username=${bar.audit.jdbc-user:sa}"})
@Sql(scripts="/sql/bar_full_clean.sql",executionPhase=Sql.ExecutionPhase.AFTER_TEST_METHOD)
class BarOrderGrantServiceTest extends BaseDbUnitTest {
    @Resource BarOrderGrantService grants;
    @Resource BarAssetService assets;
    @Resource BarSkuGrantService skuService;
    @Resource BarSkuGrantMapper configs;
    @Resource BarOrderQueryMapper queries;
    @Resource javax.sql.DataSource dataSource;
    @Resource PlatformTransactionManager transactionManager;
    @Resource ApplicationEventPublisher events;
    @MockitoBean MemberUserApi members;
    JdbcTemplate jdbc;
    static final Long SHOP=1001L, USER=90001L;
    @BeforeEach void setup(){
        jdbc=new JdbcTemplate(dataSource);
        jdbc.execute("CREATE TABLE IF NOT EXISTS bar_order_refund_reservation (order_id varchar(32) PRIMARY KEY,"
                + "out_refund_no varchar(32) NOT NULL,status varchar(32) NOT NULL,original_grant_status varchar(32),"
                + "plan_json longtext,assets_reserved bit NOT NULL DEFAULT 0,last_error varchar(255),"
                + "update_time datetime DEFAULT CURRENT_TIMESTAMP)");
        jdbc.update("DELETE FROM bar_order_refund_reservation");
        jdbc.update("INSERT INTO bar_shop(id,name,status) VALUES(1001,'test shop',0),(1002,'other shop',0)");
        jdbc.update("UPDATE bar_shop SET mall_shop_id=id"); // Explicit synthetic mapping, not production ID inference.
        jdbc.update("INSERT INTO bar_ticket_item(id,shop_id,name,denom_fen,status) VALUES(1,1001,'test ticket',0,0)");
        jdbc.update("INSERT INTO yshop_store_product(id,shop_id,deleted) VALUES(77,1001,0),(78,1002,0)");
        paidOrder("o1",SHOP,77,2,1);
        when(members.getUser(anyLong())).thenAnswer(i->{var m=new MemberUserRespDTO();m.setId(i.getArgument(0));m.setStatus(0);return m;});
    }
    void paidOrder(String order,long shop,long product,int num,int id){
        jdbc.update("INSERT INTO yshop_store_order(id,order_id,uid,shop_id,paid) VALUES(?,?,?,?,1)",id,order,USER,shop);
        jdbc.update("INSERT INTO yshop_store_order_cart_info(id,order_id,product_id,number) VALUES(?,?,?,?)",id,order,product,num);
    }
    void config(String type,long qty,long item){skuService.upsert(SHOP,77L,BarAssetType.valueOf(type),item,qty);}
    long flows(String biz){return jdbc.queryForObject("SELECT COUNT(*) FROM bar_asset_flow WHERE biz_type=?",Long.class,biz);}
    void notifyPaid(String order){var event=new PayNoticeMessage();event.setOrderId(order);events.publishEvent(event);}

    @Test void grantsPerQuantityAndRetriesUseFrozenPlanAndAccurateCount(){
        config("CHIP",10,0);config("TICKET",1,1);
        assertEquals(2,grants.onOrderPaid("o1"));
        assertEquals(20,assets.getQty(SHOP,USER,BarAssetType.CHIP,0L));
        assets.change(SHOP,USER,BarAssetType.CHIP,0L,5,"ADJUST",null,"unrelated");
        config("FRAGMENT",5,0);config("CHIP",50,0);
        assertEquals(0,grants.onOrderPaid("o1"));assertEquals(25,assets.getQty(SHOP,USER,BarAssetType.CHIP,0L));
        assertEquals(0,assets.getQty(SHOP,USER,BarAssetType.FRAGMENT,0L));assertEquals(2,flows("ORDER"));
        assertEquals("SUCCESS",grants.status("o1").getStatus());
    }
    @Test void defaultEnabledAndDisabledOrdersAreNotRetroactivelyGranted(){
        config("CHIP",10,0);assertTrue(grants.autoEnabled(SHOP));
        grants.setAutoEnabled(SHOP,false);notifyPaid("o1");
        assertEquals("DISABLED",grants.status("o1").getStatus());assertEquals(0,flows("ORDER"));
        grants.setAutoEnabled(SHOP,true);notifyPaid("o1");assertEquals(0,flows("ORDER"));
        paidOrder("o2",SHOP,77,1,2);notifyPaid("o2");assertEquals(10,assets.getQty(SHOP,USER,BarAssetType.CHIP,0L));
    }
    @Test void manualGrantUsesDisabledOrdersFrozenPlan(){
        config("CHIP",10,0);grants.setAutoEnabled(SHOP,false);notifyPaid("o1");
        config("FRAGMENT",5,0);config("CHIP",50,0);
        assertEquals(1,grants.onOrderPaid("o1"));
        assertEquals(20,assets.getQty(SHOP,USER,BarAssetType.CHIP,0L));
        assertEquals(0,assets.getQty(SHOP,USER,BarAssetType.FRAGMENT,0L));
        assertEquals("SUCCESS",grants.status("o1").getStatus());
    }
    @Test void disabledOverflowNeverRecapturesEnabledPolicyOnRetry(){
        config("CHIP",Long.MAX_VALUE,0);grants.setAutoEnabled(SHOP,false);notifyPaid("o1");
        assertEquals("FAILED",grants.status("o1").getStatus());assertEquals(false,grants.status("o1").getAutoAllowed());
        config("CHIP",10,0);grants.setAutoEnabled(SHOP,true);notifyPaid("o1");
        assertEquals("FAILED",grants.status("o1").getStatus());assertEquals(0,flows("ORDER"));
        assertEquals(1,grants.onOrderPaid("o1"));assertEquals(20,assets.getQty(SHOP,USER,BarAssetType.CHIP,0L));
    }
    @Test void explicitManualFirstGrantWorksWhenAutomaticDisabled(){
        config("CHIP",10,0);grants.setAutoEnabled(SHOP,false);
        assertEquals(1,grants.onOrderPaid("o1"));assertEquals(20,assets.getQty(SHOP,USER,BarAssetType.CHIP,0L));
    }
    @Test void eventOnlyRunsAfterCommitAndRollbackDoesNotGrant(){
        config("CHIP",10,0);var tx=new TransactionTemplate(transactionManager);
        tx.executeWithoutResult(status->{notifyPaid("o1");assertNull(grants.status("o1"));status.setRollbackOnly();});
        assertNull(grants.status("o1"));assertEquals(0,flows("ORDER"));
        tx.executeWithoutResult(status->{notifyPaid("o1");assertNull(grants.status("o1"));});
        assertEquals("SUCCESS",grants.status("o1").getStatus());assertEquals(1,flows("ORDER"));
    }
    @Test void oneBadAssetRollsBackAllAndStoresFailureThenRetryWorks(){
        config("CHIP",10,0);config("TICKET",1,1);
        when(members.getUser(USER)).thenReturn(null);
        assertThrows(ServiceException.class,()->grants.onOrderPaid("o1"));
        assertEquals("FAILED",grants.status("o1").getStatus());assertEquals(0,flows("ORDER"));
        var member=new MemberUserRespDTO();member.setId(USER);member.setStatus(0);when(members.getUser(USER)).thenReturn(member);
        assertEquals(2,grants.onOrderPaid("o1"));assertEquals("SUCCESS",grants.status("o1").getStatus());
    }
    @Test void failureOfSecondAssetCannotLeaveFirstAssetCredited(){
        config("CHIP",10,0);config("TICKET",1,1);
        // First validation succeeds when freezing; ticket gets disabled before apply via mocked member callback.
        when(members.getUser(USER)).thenAnswer(i->{jdbc.update("UPDATE bar_ticket_item SET status=1 WHERE id=1");var m=new MemberUserRespDTO();m.setId(USER);m.setStatus(0);return m;});
        assertThrows(ServiceException.class,()->grants.onOrderPaid("o1"));
        assertEquals(0,assets.getQty(SHOP,USER,BarAssetType.CHIP,0L));assertEquals(0,flows("ORDER"));
        assertEquals("FAILED",grants.status("o1").getStatus());
    }
    @Test void negativeConfigurationNeverDebitsAndCanBeCorrectedBeforeFreeze(){
        assets.change(SHOP,USER,BarAssetType.CHIP,0L,100,"ADJUST",null,"seed");
        jdbc.update("INSERT INTO bar_sku_grant(shop_id,product_id,asset_type,item_id,qty) VALUES(1001,77,'CHIP',0,-10)");
        assertThrows(ServiceException.class,()->grants.onOrderPaid("o1"));
        assertEquals(100,assets.getQty(SHOP,USER,BarAssetType.CHIP,0L));assertEquals("FAILED",grants.status("o1").getStatus());
        config("CHIP",10,0);assertEquals(1,grants.onOrderPaid("o1"));assertEquals(120,assets.getQty(SHOP,USER,BarAssetType.CHIP,0L));
    }
    @Test void invalidAndCrossShopConfigsRejectedAndDeletedConfigRestored(){
        assertThrows(ServiceException.class,()->skuService.upsert(SHOP,77L,BarAssetType.CHIP,0L,-10));
        assertThrows(ServiceException.class,()->skuService.upsert(SHOP,78L,BarAssetType.CHIP,0L,10));
        assertThrows(ServiceException.class,()->skuService.upsert(SHOP,77L,BarAssetType.TICKET,999L,1));
        assertThrows(ServiceException.class,()->skuService.upsert(SHOP,77L,BarAssetType.DRINK_CARD,0L,1));
        long id=skuService.upsert(SHOP,77L,BarAssetType.CHIP,0L,10);
        skuService.delete(id,SHOP);assertNull(configs.selectById(id));
        assertEquals(id,skuService.upsert(SHOP,77L,BarAssetType.CHIP,0L,15));assertEquals(15,configs.selectById(id).getQty());
    }
    @Test void refundedPendingRefundDeletedAndUnpaidOrdersRejectedByRealSQL(){
        config("CHIP",10,0);
        for(String clause:List.of("refund_status=1","refund_status=2","deleted=1","is_system_del=1","status=-1","paid=0")){
            jdbc.update("UPDATE yshop_store_order SET paid=1,refund_status=0,deleted=0,is_system_del=0,status=0 WHERE order_id='o1'");
            jdbc.update("UPDATE yshop_store_order SET "+clause+" WHERE order_id='o1'");
            assertNull(queries.findPaidOrder("o1"));assertThrows(ServiceException.class,()->grants.onOrderPaid("o1"));
        }
        assertEquals(0,flows("ORDER"));
    }
    @Test void legacyAlreadyGrantedOrderCannotGainNewBenefits(){
        assets.changeOnce(SHOP,USER,BarAssetType.CHIP,0L,20,"ORDER",null,"订单联动发放","order:o1:77:CHIP:0");
        config("CHIP",10,0);config("FRAGMENT",5,0);
        assertThrows(ServiceException.class,()->grants.onOrderPaid("o1"));
        assertEquals("LEGACY_REVIEW",grants.status("o1").getStatus());assertEquals(0,assets.getQty(SHOP,USER,BarAssetType.FRAGMENT,0L));
    }

    @Test void legacyGiftLedgerWithoutFrozenPlanRequiresManualRefundReview(){
        assets.changeOnce(SHOP,USER,BarAssetType.CHIP,0L,20,"ORDER",null,"旧订单赠送流水","order:o1:77:CHIP:0");
        assertEquals(OrderRefundBenefitApi.Preparation.MANUAL_REVIEW_REQUIRED,grants.prepareRefund("o1","refund-legacy"));
        assertEquals("LEGACY_REVIEW",grants.status("o1").getStatus());
        assertEquals("MANUAL_REVIEW_REQUIRED",jdbc.queryForObject(
                "SELECT status FROM bar_order_refund_reservation WHERE order_id='o1'",String.class));
        assertEquals(20,assets.getQty(SHOP,USER,BarAssetType.CHIP,0L));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM bar_asset_flow WHERE biz_type='ORDER_REFUND'",Integer.class));
    }

    @Test void reservedGiftIsDebitedBeforeRefundAndTerminalReleaseOrSuccessIsIdempotent(){
        config("CHIP",10,0);
        assertEquals(1,grants.onOrderPaid("o1"));
        assertEquals(OrderRefundBenefitApi.Preparation.READY,grants.prepareRefund("o1","refund-close"));
        assertEquals(0,assets.getQty(SHOP,USER,BarAssetType.CHIP,0L));
        assertEquals(OrderRefundBenefitApi.Preparation.READY,grants.prepareRefund("o1","refund-close"));
        jdbc.update("UPDATE yshop_store_order SET refund_status=1 WHERE order_id='o1'");
        grants.releaseRefund("o1","refund-close");
        grants.releaseRefund("o1","refund-close");
        assertEquals(20,assets.getQty(SHOP,USER,BarAssetType.CHIP,0L));
        assertEquals("RELEASED",jdbc.queryForObject(
                "SELECT status FROM bar_order_refund_reservation WHERE order_id='o1'",String.class));

        paidOrder("o2",SHOP,77,1,2);
        assertEquals(1,grants.onOrderPaid("o2"));
        assertEquals(OrderRefundBenefitApi.Preparation.READY,grants.prepareRefund("o2","refund-success"));
        assertEquals(20,assets.getQty(SHOP,USER,BarAssetType.CHIP,0L));
        jdbc.update("UPDATE yshop_store_order SET refund_status=1 WHERE order_id='o2'");
        grants.completeRefund("o2","refund-success");
        grants.completeRefund("o2","refund-success");
        assertEquals(20,assets.getQty(SHOP,USER,BarAssetType.CHIP,0L));
        assertEquals("REFUNDED",jdbc.queryForObject(
                "SELECT status FROM bar_order_refund_reservation WHERE order_id='o2'",String.class));
    }

    @Test void consumedGiftCannotBeSubtractedBelowZeroForRefund(){
        config("CHIP",10,0);
        assertEquals(1,grants.onOrderPaid("o1"));
        assets.change(SHOP,USER,BarAssetType.CHIP,0L,-20,"CONSUME",null,"synthetic usage");
        assertEquals(OrderRefundBenefitApi.Preparation.MANUAL_REVIEW_REQUIRED,grants.prepareRefund("o1","refund-used"));
        assertEquals(0,assets.getQty(SHOP,USER,BarAssetType.CHIP,0L));
        assertEquals("MANUAL_REVIEW_REQUIRED",jdbc.queryForObject(
                "SELECT status FROM bar_order_refund_reservation WHERE order_id='o1'",String.class));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM bar_asset_flow WHERE biz_type='ORDER_REFUND'",Integer.class));
    }
    @Test void duplicateRedemptionsConsumeOneAndConflictRejected(){
        assets.change(SHOP,USER,BarAssetType.TICKET,1L,2,"GRANT",null,"seed");
        assertEquals(1,assets.redeemTicket(SHOP,USER,1L,1L,"redeem-1"));
        assertEquals(1,assets.redeemTicket(SHOP,USER,1L,1L,"redeem-1"));
        assertThrows(ServiceException.class,()->assets.redeemTicket(SHOP,USER,1L,2L,"redeem-1"));
        assertEquals(1,flows("CONSUME"));assertEquals(0,assets.redeemTicket(SHOP,USER,1L,1L,"redeem-2"));
        assertThrows(ServiceException.class,()->assets.redeemTicket(SHOP,USER,1L,1L,"redeem-3"));
    }
    @Test void concurrentSameRedemptionKeyConsumesExactlyOnce() throws Exception {
        assets.change(SHOP,USER,BarAssetType.TICKET,1L,2,"GRANT",null,"seed");
        var pool=Executors.newFixedThreadPool(4);
        try{List<Future<Long>> results=new ArrayList<>();for(int i=0;i<8;i++)results.add(pool.submit(()->assets.redeemTicket(SHOP,USER,1L,1L,"concurrent")));
            for(var f:results)assertEquals(1,f.get(15,TimeUnit.SECONDS));
        }finally{pool.shutdownNow();}
        assertEquals(1,flows("CONSUME"));assertEquals(1,assets.getQty(SHOP,USER,BarAssetType.TICKET,1L));
    }
    @Test void concurrentOrderRetriesDoNotDoubleGrant() throws Exception {
        config("CHIP",10,0);var pool=Executors.newFixedThreadPool(4);
        try{List<Future<Integer>> results=new ArrayList<>();for(int i=0;i<8;i++)results.add(pool.submit(()->grants.onOrderPaid("o1")));
            int added=0;for(var f:results)added+=f.get(15,TimeUnit.SECONDS);assertEquals(1,added);
        }finally{pool.shutdownNow();}
        assertEquals(1,flows("ORDER"));assertEquals(20,assets.getQty(SHOP,USER,BarAssetType.CHIP,0L));
    }
    BarAdminController controller(BarAccess access) throws Exception {
        var ctor=BarAdminController.class.getConstructors()[0];List<Object> args=new ArrayList<>();
        for(Class<?> type:ctor.getParameterTypes())args.add(type==BarAccess.class?access:type==BarSkuGrantService.class?skuService:type==BarSkuGrantMapper.class?configs:type==BarOrderGrantService.class?grants:mock(type));
        return (BarAdminController)ctor.newInstance(args.toArray());
    }
    @Test void shopLimitedAdminCannotDeleteOrTriggerForeignObjects() throws Exception {
        long id=skuService.upsert(1002L,78L,BarAssetType.CHIP,0L,10);paidOrder("other",1002L,78,1,2);
        var security=mock(SecurityFrameworkService.class);when(security.hasPermission(anyString())).thenReturn(true);
        var access=new BarAccess(security);access.setAdminShops(Map.of(42L,Set.of(SHOP)));var admin=controller(access);
        try(var auth=mockStatic(SecurityFrameworkUtils.class)){
            auth.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(42L);
            assertThrows(ServiceException.class,()->admin.skuGrantDelete(id,SHOP));
            var request=new BarAdminController.OrderTriggerReqVO();request.setOrderId("other");
            assertThrows(ServiceException.class,()->admin.orderTrigger(request));
            assertThrows(ServiceException.class,()->admin.schedule(SHOP));
        }
        assertNotNull(configs.selectById(id));assertEquals(0,flows("ORDER"));
    }
    @Test void orderStatusAndManualTriggerRejectSelectedShopMismatchButAllowSameShop() throws Exception {
        paidOrder("o2",1002L,78,1,3);
        var security=mock(SecurityFrameworkService.class);when(security.hasPermission("bar:asset:read")).thenReturn(true);
        when(security.hasPermission("bar:asset:write")).thenReturn(true);
        var access=new BarAccess(security);access.setAdminShops(Map.of(42L,Set.of(SHOP,1002L)));
        var admin=controller(access);
        try(var auth=mockStatic(SecurityFrameworkUtils.class)){
            auth.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(42L);
            assertNull(admin.grantStatus("o1",SHOP).getData());
            assertThrows(ServiceException.class,()->admin.grantStatus("o2",SHOP));
            assertThrows(ServiceException.class,()->admin.orderTrigger(trigger("o2",SHOP)));
            assertEquals(0,admin.orderTrigger(trigger("o1",SHOP)).getData());
            // The optional scope keeps older clients compatible.
            assertNotNull(admin.orderTrigger(trigger("o1",null)));
        }
        assertEquals(0,flows("ORDER"));
    }

    private BarAdminController.OrderTriggerReqVO trigger(String orderId,Long shopId){
        var request=new BarAdminController.OrderTriggerReqVO();request.setOrderId(orderId);request.setShopId(shopId);return request;
    }
    @Test void noConfigFreezesEmptyPlanRatherThanAddingFutureBenefits(){
        assertEquals(0,grants.onOrderPaid("o1"));config("CHIP",10,0);
        assertEquals(0,grants.onOrderPaid("o1"));assertEquals(0,flows("ORDER"));
    }
}
