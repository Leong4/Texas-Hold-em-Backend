package co.yixiang.yshop.module.member.service.user;

import co.yixiang.yshop.framework.test.core.ut.BaseDbUnitTest;
import co.yixiang.yshop.framework.common.enums.ShopCommonEnum;
import co.yixiang.yshop.framework.common.enums.CommonStatusEnum;
import co.yixiang.yshop.framework.common.exception.ServiceException;
import co.yixiang.yshop.module.member.controller.admin.user.vo.UserUpdateMoneyReqVO;
import co.yixiang.yshop.module.member.controller.admin.user.vo.UserCreateReqVO;
import co.yixiang.yshop.module.member.dal.mysql.user.MemberUserMapper;
import co.yixiang.yshop.module.member.service.userbill.UserBillService;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.util.ReflectionTestUtils;

import javax.sql.DataSource;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static co.yixiang.yshop.module.member.enums.ErrorCodeConstants.USER_NOT_EXISTS;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;

@Import(UserServiceImpl.class)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:member_user_create_audit;MODE=MYSQL;DATABASE_TO_UPPER=false;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password="
})
class MemberUserCreateTest extends BaseDbUnitTest {

    @Resource
    private UserServiceImpl userService;

    @Resource
    private MemberUserMapper userMapper;

    @Resource
    private DataSource dataSource;

    private JdbcTemplate jdbc;

    @MockitoBean
    private UserBillService userBillService;

    @BeforeEach
    void createIsolatedYshopUserTable() {
        jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("CREATE SEQUENCE IF NOT EXISTS member_user_seq START WITH 91000");
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS yshop_user (
                    id BIGINT PRIMARY KEY,
                    username VARCHAR(255), password VARCHAR(255), real_name VARCHAR(25),
                    birthday VARCHAR(100), card_id VARCHAR(20), mark VARCHAR(255),
                    partner_id INT, group_id INT, nickname VARCHAR(100), avatar VARCHAR(256),
                    mobile VARCHAR(15), login_date TIMESTAMP, login_ip VARCHAR(255),
                    register_ip VARCHAR(255), add_ip VARCHAR(100), creator VARCHAR(64),
                    create_time TIMESTAMP, updater VARCHAR(64), update_time TIMESTAMP,
                    last_ip VARCHAR(100), now_money DECIMAL(8,2), brokerage_price DECIMAL(8,2),
                    integral DECIMAL(8,2), sign_num INT, status TINYINT, level TINYINT,
                    spread_uid BIGINT, spread_time TIMESTAMP, user_type VARCHAR(32),
                    is_promoter TINYINT, pay_count INT, spread_count INT, addres VARCHAR(255),
                    adminid INT, login_type VARCHAR(36), openid VARCHAR(100),
                    routine_openid VARCHAR(100), legacy_source VARCHAR(32),
                    legacy_member_id VARCHAR(128), legacy_import_batch VARCHAR(128),
                    gender TINYINT, wx_profile CLOB,
                    tenant_id BIGINT, deleted BIT
                )
                """);
        jdbc.update("DELETE FROM yshop_user");
        ReflectionTestUtils.setField(userService, "userMapper", userMapper);
    }

    @Test
    void adminCreatePersistsThroughTheMemberUserMapperTable() {
        UserCreateReqVO request = new UserCreateReqVO();
        request.setUsername("audit-member");
        request.setPassword("test-hash");
        request.setNickname("隔离测试会员");
        request.setMobile("13900009100");
        request.setAddIp("127.0.0.1");
        request.setNowMoney(new BigDecimal("0.00"));
        request.setBrokeragePrice(new BigDecimal("0.00"));
        request.setIntegral(new BigDecimal("0.00"));
        request.setStatus(1);
        request.setIsPromoter(0);
        request.setPayCount(0);
        request.setSpreadCount(0);
        request.setAddres("");
        request.setAdminid(0);
        request.setLoginType("h5");
        request.setSignNum(0);
        request.setLevel(0);
        request.setUserType("");

        Long id = userService.createUser(request);

        assertNotNull(id);
        assertTrue(id >= 91000L);
        assertEquals("audit-member", jdbc.queryForObject(
                "SELECT username FROM yshop_user WHERE id = ?", String.class, id));
        assertEquals("隔离测试会员", jdbc.queryForObject(
                "SELECT nickname FROM yshop_user WHERE id = ?", String.class, id));
        assertEquals("13900009100", jdbc.queryForObject(
                "SELECT mobile FROM yshop_user WHERE id = ?", String.class, id));
        assertEquals(0, new BigDecimal("0.00").compareTo(jdbc.queryForObject(
                "SELECT now_money FROM yshop_user WHERE id = ?", BigDecimal.class, id)));
        assertEquals(0, jdbc.queryForObject(
                "SELECT sign_num FROM yshop_user WHERE id = ?", Integer.class, id));
        assertEquals(0, jdbc.queryForObject(
                "SELECT level FROM yshop_user WHERE id = ?", Integer.class, id));
        assertEquals("", jdbc.queryForObject(
                "SELECT user_type FROM yshop_user WHERE id = ?", String.class, id));
    }

    @Test
    void updateMonyPreservesConcurrentDisableAndBalanceAndIntegralChanges() {
        Long memberId = 91001L;
        jdbc.update("INSERT INTO yshop_user (id, status, now_money, integral, deleted) VALUES (?, ?, ?, ?, 0)",
                memberId, CommonStatusEnum.ENABLE.getStatus(), new BigDecimal("10.00"), new BigDecimal("20.00"));

        AtomicBoolean interleaved = new AtomicBoolean();
        MemberUserMapper racingMapper = (MemberUserMapper) Proxy.newProxyInstance(
                MemberUserMapper.class.getClassLoader(), new Class<?>[]{MemberUserMapper.class},
                (proxy, method, args) -> {
                    if ("selectOne".equals(method.getName())
                            && interleaved.compareAndSet(false, true)) {
                        jdbc.update("UPDATE yshop_user SET status = ?, now_money = now_money + 7.00, "
                                + "integral = integral + 3.00 WHERE id = ?",
                                CommonStatusEnum.DISABLE.getStatus(), memberId);
                    }
                    try {
                        return method.invoke(userMapper, args);
                    } catch (InvocationTargetException exception) {
                        throw exception.getCause();
                    }
                });
        ReflectionTestUtils.setField(userService, "userMapper", racingMapper);

        UserUpdateMoneyReqVO request = new UserUpdateMoneyReqVO();
        request.setId(memberId);
        request.setPtype(ShopCommonEnum.ADD_1.getValue());
        request.setMoney("5.00");
        request.setItype(ShopCommonEnum.ADD_1.getValue());
        request.setIntegral("2.00");

        userService.updateMony(request);

        assertTrue(interleaved.get(), "test must interleave a concurrent disable and balance update");
        assertEquals(CommonStatusEnum.DISABLE.getStatus(), jdbc.queryForObject(
                "SELECT status FROM yshop_user WHERE id = ?", Integer.class, memberId));
        assertEquals(0, new BigDecimal("22.00").compareTo(jdbc.queryForObject(
                "SELECT now_money FROM yshop_user WHERE id = ?", BigDecimal.class, memberId)));
        assertEquals(0, new BigDecimal("25.00").compareTo(jdbc.queryForObject(
                "SELECT integral FROM yshop_user WHERE id = ?", BigDecimal.class, memberId)));
    }

    @Test
    void updateMonyKeepsExistingFloorAtZeroForDebits() {
        Long memberId = 91002L;
        jdbc.update("INSERT INTO yshop_user (id, status, now_money, integral, deleted) VALUES (?, ?, ?, ?, 0)",
                memberId, CommonStatusEnum.ENABLE.getStatus(), new BigDecimal("10.00"), new BigDecimal("20.00"));

        UserUpdateMoneyReqVO request = new UserUpdateMoneyReqVO();
        request.setId(memberId);
        request.setPtype(0);
        request.setMoney("15.00");
        request.setItype(0);
        request.setIntegral("25.00");

        userService.updateMony(request);

        assertEquals(0, new BigDecimal("0.00").compareTo(jdbc.queryForObject(
                "SELECT now_money FROM yshop_user WHERE id = ?", BigDecimal.class, memberId)));
        assertEquals(0, new BigDecimal("0.00").compareTo(jdbc.queryForObject(
                "SELECT integral FROM yshop_user WHERE id = ?", BigDecimal.class, memberId)));
    }

    @Test
    void updateMonyRejectsMissingMemberWithMemberError() {
        UserUpdateMoneyReqVO request = moneyUpdateRequest(91003L);

        ServiceException error = assertThrows(ServiceException.class, () -> userService.updateMony(request));

        assertEquals(USER_NOT_EXISTS.getCode(), error.getCode());
    }

    @Test
    void updateMonyRejectsZeroRowUpdateAndRollsBackTheInterleavedDeletion() {
        Long memberId = 91004L;
        jdbc.update("INSERT INTO yshop_user (id, status, now_money, integral, deleted) VALUES (?, ?, ?, ?, 0)",
                memberId, CommonStatusEnum.ENABLE.getStatus(), new BigDecimal("10.00"), new BigDecimal("20.00"));
        AtomicBoolean interleaved = new AtomicBoolean();
        MemberUserMapper racingMapper = (MemberUserMapper) Proxy.newProxyInstance(
                MemberUserMapper.class.getClassLoader(), new Class<?>[]{MemberUserMapper.class},
                (proxy, method, args) -> {
                    if ("updateById".equals(method.getName()) && interleaved.compareAndSet(false, true)) {
                        jdbc.update("UPDATE yshop_user SET deleted = 1 WHERE id = ?", memberId);
                    }
                    try {
                        return method.invoke(userMapper, args);
                    } catch (InvocationTargetException exception) {
                        throw exception.getCause();
                    }
                });
        ReflectionTestUtils.setField(userService, "userMapper", racingMapper);

        ServiceException error = assertThrows(ServiceException.class,
                () -> userService.updateMony(moneyUpdateRequest(memberId)));

        assertEquals(USER_NOT_EXISTS.getCode(), error.getCode());
        assertTrue(interleaved.get());
        assertFalse(jdbc.queryForObject("SELECT deleted FROM yshop_user WHERE id = ?", Boolean.class, memberId));
        assertEquals(CommonStatusEnum.ENABLE.getStatus(), jdbc.queryForObject(
                "SELECT status FROM yshop_user WHERE id = ?", Integer.class, memberId));
        assertEquals(0, new BigDecimal("10.00").compareTo(jdbc.queryForObject(
                "SELECT now_money FROM yshop_user WHERE id = ?", BigDecimal.class, memberId)));
        assertEquals(0, new BigDecimal("20.00").compareTo(jdbc.queryForObject(
                "SELECT integral FROM yshop_user WHERE id = ?", BigDecimal.class, memberId)));
    }

    @Test
    void updateMonyRollsBackBalanceAndIntegralWhenBillWriteFails() {
        Long memberId = 91005L;
        jdbc.update("INSERT INTO yshop_user (id, status, now_money, integral, deleted) VALUES (?, ?, ?, ?, 0)",
                memberId, CommonStatusEnum.ENABLE.getStatus(), new BigDecimal("10.00"), new BigDecimal("20.00"));
        doThrow(new IllegalStateException("synthetic bill failure")).when(userBillService).income(
                anyLong(), anyString(), anyString(), anyString(), anyDouble(), anyDouble(), anyString(), anyString());

        assertThrows(IllegalStateException.class, () -> userService.updateMony(moneyUpdateRequest(memberId)));

        assertEquals(0, new BigDecimal("10.00").compareTo(jdbc.queryForObject(
                "SELECT now_money FROM yshop_user WHERE id = ?", BigDecimal.class, memberId)));
        assertEquals(0, new BigDecimal("20.00").compareTo(jdbc.queryForObject(
                "SELECT integral FROM yshop_user WHERE id = ?", BigDecimal.class, memberId)));
    }

    private UserUpdateMoneyReqVO moneyUpdateRequest(Long memberId) {
        UserUpdateMoneyReqVO request = new UserUpdateMoneyReqVO();
        request.setId(memberId);
        request.setPtype(ShopCommonEnum.ADD_1.getValue());
        request.setMoney("1.00");
        request.setItype(ShopCommonEnum.ADD_1.getValue());
        request.setIntegral("1.00");
        return request;
    }
}
