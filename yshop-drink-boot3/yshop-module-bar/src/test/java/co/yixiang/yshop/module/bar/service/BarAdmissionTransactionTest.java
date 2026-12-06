package co.yixiang.yshop.module.bar.service;

import co.yixiang.yshop.framework.test.core.ut.BaseDbUnitTest;
import co.yixiang.yshop.module.bar.enums.BarAssetType;
import co.yixiang.yshop.module.bar.service.engine.BarAdmissionQrToken;
import co.yixiang.yshop.module.bar.service.engine.BarQrToken;
import co.yixiang.yshop.module.member.api.user.MemberUserApi;
import co.yixiang.yshop.module.member.api.user.dto.MemberUserRespDTO;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.jdbc.Sql;

import javax.sql.DataSource;
import java.time.Instant;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static co.yixiang.yshop.framework.test.core.util.AssertUtils.assertServiceException;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.INVALID_ARGUMENT;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.SEAT_NOT_FOUND;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.TABLE_SEAT_RANGE_INVALID;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;

@Import({BarAdmissionService.class, BarAssetService.class, BarShopService.class, BarBattlesService.class, BarRoundJoinService.class})
@TestPropertySource(properties={
        "spring.datasource.url=${bar.audit.jdbc-url:jdbc:h2:mem:baradmission;MODE=MYSQL;DATABASE_TO_UPPER=false;NON_KEYWORDS=value;}",
        "spring.datasource.username=${bar.audit.jdbc-user:sa}",
        "spring.sql.init.schema-locations=${bar.audit.schema:classpath:/sql/bar_full_test.sql}",
        "spring.sql.init.mode=always", "yshop.bar.qr-secret=synthetic-admission-unit-secret"})
@Sql(scripts="/sql/bar_full_clean.sql", executionPhase=Sql.ExecutionPhase.AFTER_TEST_METHOD)
class BarAdmissionTransactionTest extends BaseDbUnitTest {
    @Resource BarAdmissionService admission;
    @Resource BarAssetService assets;
    @Resource BarBattlesService battles;
    @Resource DataSource dataSource;
    @MockitoBean MemberUserApi members;
    JdbcTemplate jdbc;
    static final long SHOP=1001, USER=90001;
    static final String KEY="admission_unit_00000000000000000001";
    static final String SECRET="synthetic-admission-unit-secret";

    @BeforeEach void setup() {
        jdbc=new JdbcTemplate(dataSource);
        jdbc.update("INSERT INTO bar_shop(id,name,status) VALUES(1001,'synthetic shop',0),(1002,'other synthetic shop',0)");
        jdbc.update("INSERT INTO bar_table(id,shop_id,table_code,name,status) VALUES(1,1001,'T1','synthetic table',0),(2,1002,'T2','foreign table',0)");
        jdbc.update("INSERT INTO bar_seat(id,shop_id,table_id,seat_no,status) VALUES(1,1001,1,1,0),(2,1002,2,1,0)");
        jdbc.update("INSERT INTO bar_ticket_item(id,shop_id,name,denom_fen,status) VALUES(1,1001,'synthetic entrance',0,0),(2,1002,'foreign entrance',0,0)");
        when(members.getUser(anyLong())).thenAnswer(call -> {
            var member=new MemberUserRespDTO();member.setId(call.getArgument(0));member.setStatus(0);return member;
        });
        assets.change(SHOP,USER,BarAssetType.TICKET,1L,2,"GRANT",null,"synthetic fixture");
    }
    String token() { return admission.longLivedToken(SHOP,1L,0); }
    BarAdmissionService.Receipt claim(long user,String request,String qr) { return admission.claim(SHOP,user,"T1",0,1L,request,qr); }
    long qty(long user) { return assets.getQty(SHOP,user,BarAssetType.TICKET,1L); }
    long claims() { return jdbc.queryForObject("SELECT COUNT(*) FROM bar_asset_flow WHERE biz_type='SEAT_CLAIM'",Long.class); }

    @Test void duplicateRequestReturnsOnePermanentReceiptWithoutSecondDebit() {
        String qr=token();var first=claim(USER,KEY,qr);var replay=claim(USER,KEY,qr);
        assertEquals(first,replay);assertEquals(1,qty(USER));assertEquals(1,claims());assertTrue(first.active());
        assertThrows(RuntimeException.class,()->admission.claim(SHOP,USER,"T1",1,1L,KEY,qr));
        assertThrows(RuntimeException.class,()->admission.claim(SHOP,USER,"T1",0,2L,KEY,qr));
        assertEquals(1,qty(USER));
    }
    @Test void clearThenReplayCannotCreateAFreeNewOccupationEvenInSameSecond() {
        String qr=token();claim(USER,KEY,qr);battles.clear(SHOP,1L);
        assertFalse(claim(USER,KEY,qr).active());assertEquals(1,qty(USER));
        var newer=claim(USER,"admission_unit_00000000000000000002",qr);
        assertTrue(newer.active());assertFalse(claim(USER,KEY,qr).active());assertEquals(0,qty(USER));assertEquals(2,claims());
    }
    @Test void disabledTicketDoesNotInvalidateAnExistingReceipt() {
        String qr=token();var first=claim(USER,KEY,qr);jdbc.update("UPDATE bar_ticket_item SET status=1 WHERE id=1");
        assertEquals(first,claim(USER,KEY,qr));assertEquals(1,qty(USER));
    }
    @Test void fullSeatOrMissingTicketNeverDebitsOrOccupies() {
        String qr=token();jdbc.update("UPDATE bar_seat SET status=1,user_id=90009 WHERE id=1");
        assertThrows(RuntimeException.class,()->claim(USER,KEY,qr));assertEquals(2,qty(USER));assertEquals(0,claims());
        jdbc.update("UPDATE bar_seat SET status=0,user_id=NULL WHERE id=1");
        assertThrows(RuntimeException.class,()->claim(90002,KEY,qr));assertEquals(0,claims());
        assertEquals(0,jdbc.queryForObject("SELECT status FROM bar_seat WHERE id=1",Integer.class));
    }
    @Test void anotherMemberCanUseAnEmptySeatWhenTheTableIsAlreadyOccupied() {
        String qr=token();claim(USER,KEY,qr);
        jdbc.update("INSERT INTO bar_seat(id,shop_id,table_id,seat_no,status) VALUES(3,1001,1,2,0)");
        assets.change(SHOP,90002L,BarAssetType.TICKET,1L,1,"GRANT",null,"synthetic fixture");
        var result=claim(90002,KEY,qr);
        assertEquals(2,result.seatNo());assertEquals(0,qty(90002));assertEquals(2,claims());
    }
    @Test void activeHistoricalSeatAboveNineBlocksNewClaimBeforeTicketDebit() {
        jdbc.update("INSERT INTO bar_seat(id,shop_id,table_id,seat_no,status,user_id) VALUES(10,1001,1,10,1,90009)");
        String anySeatToken = admission.longLivedToken(SHOP, 1L, 0);

        assertServiceException(() -> claim(USER, KEY, anySeatToken), TABLE_SEAT_RANGE_INVALID);
        assertEquals(2, qty(USER));
        assertEquals(0, claims());
        assertEquals(1, jdbc.queryForObject("SELECT status FROM bar_seat WHERE id=10", Integer.class));
    }
    @Test void managedSeatNineIsValidButSeatTenAndUnmanagedSeatsAreRejected() {
        String anySeatToken = admission.longLivedToken(SHOP, 1L, 0);
        assertServiceException(() -> admission.claim(SHOP, USER, "T1", 10, 1L, KEY, anySeatToken), INVALID_ARGUMENT);
        assertServiceException(() -> admission.claim(SHOP, USER, "T1", 9, 1L, KEY, anySeatToken), SEAT_NOT_FOUND);
        assertServiceException(() -> admission.longLivedToken(SHOP, 1L, 10), INVALID_ARGUMENT);
        assertServiceException(() -> admission.longLivedToken(SHOP, 1L, 9), SEAT_NOT_FOUND);
        assertEquals(2, qty(USER));
        assertEquals(0, claims());

        battles.upsertTable(SHOP, 1L, "T1", "synthetic table", 9, null);
        String fixedNineToken = admission.longLivedToken(SHOP, 1L, 9);
        assertEquals(9, BarAdmissionQrToken.verify(SECRET, fixedNineToken).seatNo());
        var selectedNine = admission.claim(SHOP, USER, "T1", 0, 1L, KEY, fixedNineToken);
        assertEquals(9, selectedNine.seatNo());
        assertEquals(USER, jdbc.queryForObject("SELECT user_id FROM bar_seat WHERE table_id=1 AND seat_no=9", Long.class));

        assets.change(SHOP, 90002L, BarAssetType.TICKET, 1L, 1, "GRANT", null, "synthetic fixture");
        var selectedEight = admission.claim(SHOP, 90002L, "T1", 8, 1L,
                "admission_unit_00000000000000000002", anySeatToken);
        assertEquals(8, selectedEight.seatNo());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM bar_seat WHERE table_id=1 AND seat_no>9", Integer.class));
    }
    @Test void databaseFailureAfterTicketDebitRollsBackBalanceFlowAndOccupation() throws Exception {
        String qr=token();jdbc.execute("ALTER TABLE bar_seat ADD CONSTRAINT reject_admission_write CHECK(user_id IS NULL)");
        try {
            assertThrows(RuntimeException.class,()->claim(USER,KEY,qr));assertEquals(2,qty(USER));assertEquals(0,claims());
            assertEquals(0,jdbc.queryForObject("SELECT status FROM bar_seat WHERE id=1",Integer.class));
        } finally {
            try(var connection=dataSource.getConnection()) {
                boolean mysql=connection.getMetaData().getDatabaseProductName().contains("MySQL");
                jdbc.execute("ALTER TABLE bar_seat DROP " + (mysql ? "CHECK " : "CONSTRAINT ") + "reject_admission_write");
            }
        }
        assertTrue(claim(USER,KEY,qr).active());assertEquals(1,qty(USER));
    }
    @Test void concurrentMembersCompeteForOneSeatAndOnlyOneTicketIsConsumed() throws Exception {
        assets.change(SHOP,90002L,BarAssetType.TICKET,1L,2,"GRANT",null,"synthetic fixture");
        String qr=token();var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);
        try {
            var a=pool.submit(()->{start.await();try{claim(USER,KEY,qr);return true;}catch(RuntimeException e){return false;}});
            var b=pool.submit(()->{start.await();try{claim(90002,KEY,qr);return true;}catch(RuntimeException e){return false;}});
            start.countDown();assertNotEquals(a.get(10,TimeUnit.SECONDS),b.get(10,TimeUnit.SECONDS));
            assertEquals(3,qty(USER)+qty(90002));assertEquals(1,claims());
        } finally {pool.shutdownNow();}
    }
    @Test void concurrentSameRequestHasOneDebitAndOneSeat() throws Exception {
        String qr=token();var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);
        try {
            Callable<BarAdmissionService.Receipt> action=()->{start.await();return claim(USER,KEY,qr);};
            var a=pool.submit(action);var b=pool.submit(action);start.countDown();
            assertEquals(a.get(10,TimeUnit.SECONDS),b.get(10,TimeUnit.SECONDS));assertEquals(1,qty(USER));assertEquals(1,claims());
        } finally {pool.shutdownNow();}
    }
    @Test void expiredTamperedForeignAndWrongSeatCodesAreRejected() {
        String qr=token();
        for(String bad:new String[]{qr.substring(0,qr.length()-1)+(qr.endsWith("0")?"1":"0"),
                BarQrToken.sign(SECRET,1,1,Instant.now().minusSeconds(60)),
                BarAdmissionQrToken.sign(SECRET,1002,2,"T2",0)}) {
            assertThrows(RuntimeException.class,()->claim(USER,KEY,bad));
        }
        String fixed=admission.longLivedToken(SHOP,1L,1);
        assertThrows(RuntimeException.class,()->admission.claim(SHOP,USER,"T1",2,1L,KEY,fixed));
        assertEquals(2,qty(USER));assertEquals(0,claims());
        assertTrue(claim(USER,KEY,fixed).active());
    }
    @Test void legacyFreeSeatPathIsClosedByDefault() {
        assertThrows(RuntimeException.class,()->battles.scanJoin(SHOP,USER,BarQrToken.sign(SECRET,1,600,Instant.now())));
        assertEquals(2,qty(USER));assertEquals(0,claims());
    }
}
