package co.yixiang.yshop.module.member.service.user;

import co.yixiang.yshop.framework.common.enums.ShopCommonEnum;
import co.yixiang.yshop.framework.common.exception.ServiceException;
import co.yixiang.yshop.framework.test.core.ut.BaseDbUnitTest;
import co.yixiang.yshop.module.member.controller.admin.user.vo.UserUpdateMoneyReqVO;
import co.yixiang.yshop.module.member.dal.dataobject.userbill.UserBillDO;
import co.yixiang.yshop.module.member.dal.mysql.userbill.UserBillMapper;
import co.yixiang.yshop.module.member.enums.BillDetailEnum;
import co.yixiang.yshop.module.member.service.userbill.UserBillServiceImpl;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static co.yixiang.yshop.framework.common.exception.enums.GlobalErrorCodeConstants.BAD_REQUEST;
import static co.yixiang.yshop.module.member.enums.ErrorCodeConstants.USER_NOT_EXISTS;

@Import({UserServiceImpl.class, UserBillServiceImpl.class})
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:member_user_bill_audit;MODE=MYSQL;DATABASE_TO_UPPER=false;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password="
})
class UserMoneyLedgerIntegrationTest extends BaseDbUnitTest {

    private static final long MEMBER_ID = 92001L;

    @Resource
    private UserServiceImpl userService;

    @Resource
    private UserBillMapper userBillMapper;

    @Resource
    private DataSource dataSource;

    private JdbcTemplate jdbc;

    @BeforeEach
    void createIsolatedMemberAndBillTables() {
        jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("CREATE SEQUENCE IF NOT EXISTS member_user_seq START WITH 92000");
        jdbc.execute("CREATE SEQUENCE IF NOT EXISTS yshop_user_bill_seq START WITH 93000");
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS yshop_user (
                    id BIGINT PRIMARY KEY, username VARCHAR(255), nickname VARCHAR(100),
                    mobile VARCHAR(15), password VARCHAR(255), status TINYINT,
                    now_money DECIMAL(8,2), integral DECIMAL(8,2), brokerage_price DECIMAL(8,2),
                    deleted BIT DEFAULT FALSE, tenant_id BIGINT DEFAULT 0,
                    creator VARCHAR(64), create_time TIMESTAMP, updater VARCHAR(64), update_time TIMESTAMP,
                    real_name VARCHAR(25), birthday VARCHAR(100), card_id VARCHAR(20), mark VARCHAR(255),
                    partner_id INT, group_id INT, avatar VARCHAR(256), register_ip VARCHAR(32),
                    login_ip VARCHAR(50), login_date TIMESTAMP, add_ip VARCHAR(100), last_ip VARCHAR(100),
                    sign_num INT, level TINYINT, spread_uid BIGINT, spread_time TIMESTAMP,
                    user_type VARCHAR(32), is_promoter TINYINT, pay_count INT, spread_count INT,
                    addres VARCHAR(255), adminid INT, login_type VARCHAR(36), openid VARCHAR(100),
                    routine_openid VARCHAR(100), legacy_source VARCHAR(32),
                    legacy_member_id VARCHAR(128), legacy_import_batch VARCHAR(128),
                    gender TINYINT, wx_profile CLOB
                )
                """);
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS yshop_user_bill (
                    id BIGINT PRIMARY KEY, uid BIGINT NOT NULL, link_id VARCHAR(128), pm TINYINT,
                    title VARCHAR(100), category VARCHAR(32), type VARCHAR(32),
                    number DECIMAL(12,2) NOT NULL, balance DECIMAL(12,2) NOT NULL,
                    mark VARCHAR(255), status TINYINT, extend_field VARCHAR(255),
                    deleted BIT DEFAULT FALSE, creator VARCHAR(64), create_time TIMESTAMP,
                    updater VARCHAR(64), update_time TIMESTAMP
                )
                """);
        jdbc.execute("ALTER TABLE yshop_user_bill DROP CONSTRAINT IF EXISTS reject_member_92002");
        jdbc.update("DELETE FROM yshop_user_bill");
        jdbc.update("DELETE FROM yshop_user");
    }

    @Test
    void flooredDeductionBillRecordsOnlyTheAmountActuallyRemoved() {
        insertMember(MEMBER_ID, "10.00", "20.00");

        UserUpdateMoneyReqVO request = request(MEMBER_ID, ShopCommonEnum.ADD_2.getValue(), "15.00",
                ShopCommonEnum.ADD_2.getValue(), "25.00");
        userService.updateMony(request);

        assertMoney("0.00", "SELECT now_money FROM yshop_user WHERE id = ?", MEMBER_ID);
        assertMoney("0.00", "SELECT integral FROM yshop_user WHERE id = ?", MEMBER_ID);
        List<UserBillDO> bills = bills(MEMBER_ID);
        assertEquals(2, bills.size());
        UserBillDO moneyBill = billByCategory(bills, BillDetailEnum.CATEGORY_1.getValue());
        UserBillDO integralBill = billByCategory(bills, BillDetailEnum.CATEGORY_2.getValue());
        assertMoney("10.00", moneyBill.getNumber());
        assertMoney("0.00", moneyBill.getBalance());
        assertTrue(moneyBill.getMark().contains("10.00"));
        assertFalse(moneyBill.getMark().contains("15.00"));
        assertMoney("20.00", integralBill.getNumber());
        assertMoney("0.00", integralBill.getBalance());
        assertTrue(integralBill.getMark().contains("20.00"));
        assertFalse(integralBill.getMark().contains("25.00"));
    }

    @Test
    void concurrentDebitsSerializeAndBillActualTotalReduction() throws Exception {
        insertMember(MEMBER_ID, "10.00", "10.00");
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        try {
            Future<?> first = pool.submit(() -> runAfter(start, failure));
            Future<?> second = pool.submit(() -> runAfter(start, failure));
            start.countDown();
            first.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        if (failure.get() != null) throw new AssertionError("concurrent debit failed", failure.get());

        assertMoney("0.00", "SELECT now_money FROM yshop_user WHERE id = ?", MEMBER_ID);
        assertMoney("0.00", "SELECT integral FROM yshop_user WHERE id = ?", MEMBER_ID);
        assertCategoryLedgerTotals(MEMBER_ID, BillDetailEnum.CATEGORY_1.getValue(), "10.00");
        assertCategoryLedgerTotals(MEMBER_ID, BillDetailEnum.CATEGORY_2.getValue(), "10.00");
    }

    @Test
    void actualBillMapperConstraintFailureRollsBackMemberUpdate() {
        long memberId = 92002L;
        insertMember(memberId, "10.00", "20.00");
        jdbc.execute("ALTER TABLE yshop_user_bill ADD CONSTRAINT reject_member_92002 "
                + "CHECK (uid <> 92002 OR category <> 'integral')");

        assertThrows(RuntimeException.class, () -> userService.updateMony(request(memberId,
                ShopCommonEnum.ADD_1.getValue(), "3.00", ShopCommonEnum.ADD_1.getValue(), "4.00")));

        assertMoney("10.00", "SELECT now_money FROM yshop_user WHERE id = ?", memberId);
        assertMoney("20.00", "SELECT integral FROM yshop_user WHERE id = ?", memberId);
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM yshop_user_bill WHERE uid = ?", Long.class, memberId));
    }

    @Test
    void zeroAmountsKeepBalancesAndWriteZeroAmountReceipts() {
        long memberId = 92003L;
        insertMember(memberId, "10.00", "20.00");

        userService.updateMony(request(memberId, ShopCommonEnum.ADD_2.getValue(), "0.00",
                ShopCommonEnum.ADD_1.getValue(), "0.00"));

        assertMoney("10.00", "SELECT now_money FROM yshop_user WHERE id = ?", memberId);
        assertMoney("20.00", "SELECT integral FROM yshop_user WHERE id = ?", memberId);
        List<UserBillDO> bills = bills(memberId);
        assertEquals(2, bills.size());
        bills.forEach(bill -> assertMoney("0.00", bill.getNumber()));
    }

    @Test
    void missingMemberKeepsUserNotExistsSemanticsWithoutWritingBills() {
        ServiceException error = assertThrows(ServiceException.class, () -> userService.updateMony(request(92004L,
                ShopCommonEnum.ADD_1.getValue(), "1.00", ShopCommonEnum.ADD_1.getValue(), "1.00")));

        assertEquals(USER_NOT_EXISTS.getCode(), error.getCode());
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM yshop_user_bill WHERE uid = 92004", Long.class));
    }

    @Test
    void rejectsNegativeOverPrecisionAndUnknownOperationBeforeUpdating() {
        insertMember(MEMBER_ID, "10.00", "20.00");
        assertBadRequest(request(MEMBER_ID, ShopCommonEnum.ADD_1.getValue(), "-1.00",
                ShopCommonEnum.ADD_1.getValue(), "1.00"));
        assertBadRequest(request(MEMBER_ID, ShopCommonEnum.ADD_1.getValue(), "1.001",
                ShopCommonEnum.ADD_1.getValue(), "1.00"));
        assertBadRequest(request(MEMBER_ID, ShopCommonEnum.ADD_1.getValue(), "1.00",
                ShopCommonEnum.ADD_1.getValue(), "1.001"));
        assertBadRequest(request(MEMBER_ID, 77, "1.00", ShopCommonEnum.ADD_1.getValue(), "1.00"));
        assertBadRequest(request(MEMBER_ID, ShopCommonEnum.ADD_1.getValue(), "1.00", null, "1.00"));

        assertMoney("10.00", "SELECT now_money FROM yshop_user WHERE id = ?", MEMBER_ID);
        assertMoney("20.00", "SELECT integral FROM yshop_user WHERE id = ?", MEMBER_ID);
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM yshop_user_bill WHERE uid = ?", Long.class, MEMBER_ID));
    }

    private void insertMember(long memberId, String money, String integral) {
        jdbc.update("INSERT INTO yshop_user(id,status,now_money,integral,deleted,tenant_id) VALUES(?,?,?,?,FALSE,0)",
                memberId, 0, new BigDecimal(money), new BigDecimal(integral));
    }

    private UserUpdateMoneyReqVO request(Long memberId, Integer ptype, String money, Integer itype, String integral) {
        UserUpdateMoneyReqVO request = new UserUpdateMoneyReqVO();
        request.setId(memberId);
        request.setPtype(ptype);
        request.setMoney(money);
        request.setItype(itype);
        request.setIntegral(integral);
        return request;
    }

    private List<UserBillDO> bills(Long memberId) {
        return userBillMapper.selectList(new LambdaQueryWrapper<UserBillDO>()
                .eq(UserBillDO::getUid, memberId).orderByAsc(UserBillDO::getId));
    }

    private void runAfter(CountDownLatch start, AtomicReference<Throwable> failure) {
        try {
            if (!start.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("concurrent start timed out");
            userService.updateMony(request(MEMBER_ID, ShopCommonEnum.ADD_2.getValue(), "7.00",
                    ShopCommonEnum.ADD_2.getValue(), "7.00"));
        } catch (Throwable throwable) {
            failure.compareAndSet(null, throwable);
        }
    }

    private void assertCategoryLedgerTotals(Long memberId, String category, String expectedTotal) {
        List<UserBillDO> categoryBills = bills(memberId).stream()
                .filter(bill -> category.equals(bill.getCategory())).toList();
        assertEquals(2, categoryBills.size());
        BigDecimal total = categoryBills.stream().map(UserBillDO::getNumber).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertMoney(expectedTotal, total);
        assertMoney("0.00", categoryBills.get(categoryBills.size() - 1).getBalance());
        categoryBills.forEach(bill -> assertTrue(bill.getMark().contains(bill.getNumber().toPlainString())));
    }

    private void assertBadRequest(UserUpdateMoneyReqVO request) {
        ServiceException error = assertThrows(ServiceException.class, () -> userService.updateMony(request));
        assertEquals(BAD_REQUEST.getCode(), error.getCode());
    }

    private UserBillDO billByCategory(List<UserBillDO> bills, String category) {
        return bills.stream().filter(bill -> category.equals(bill.getCategory())).findFirst().orElseThrow();
    }

    private void assertMoney(String expected, String sql, Object... args) {
        assertMoney(expected, jdbc.queryForObject(sql, BigDecimal.class, args));
    }

    private void assertMoney(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual));
    }
}
