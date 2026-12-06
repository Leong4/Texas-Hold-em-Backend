package co.yixiang.yshop.module.system.service.logger;

import co.yixiang.yshop.framework.common.pojo.PageResult;
import co.yixiang.yshop.framework.test.core.ut.BaseDbUnitTest;
import co.yixiang.yshop.module.system.api.logger.dto.LoginLogCreateReqDTO;
import co.yixiang.yshop.module.system.controller.admin.logger.vo.loginlog.LoginLogPageReqVO;
import co.yixiang.yshop.module.system.dal.dataobject.logger.LoginLogDO;
import co.yixiang.yshop.module.system.dal.mysql.logger.LoginLogMapper;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import jakarta.annotation.Resource;

import static co.yixiang.yshop.framework.common.util.date.LocalDateTimeUtils.buildBetweenTime;
import static co.yixiang.yshop.framework.common.util.date.LocalDateTimeUtils.buildTime;
import static co.yixiang.yshop.framework.common.util.object.ObjectUtils.cloneIgnoreId;
import static co.yixiang.yshop.framework.test.core.util.AssertUtils.assertPojoEquals;
import static co.yixiang.yshop.framework.test.core.util.RandomUtils.randomPojo;
import static co.yixiang.yshop.module.system.enums.logger.LoginResultEnum.CAPTCHA_CODE_ERROR;
import static co.yixiang.yshop.module.system.enums.logger.LoginResultEnum.SUCCESS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static co.yixiang.yshop.module.system.enums.logger.LoginResultEnum.USER_DISABLED;

@Import(LoginLogServiceImpl.class)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:login_audit_rollback;MODE=MYSQL;DATABASE_TO_UPPER=false;DB_CLOSE_DELAY=-1;",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password="
})
public class LoginLogServiceImplTest extends BaseDbUnitTest {

    @Resource
    private LoginLogServiceImpl loginLogService;

    @Resource
    private LoginLogMapper loginLogMapper;

    @Resource
    private PlatformTransactionManager transactionManager;

    @Test
    public void failedLoginAuditSurvivesCallerTransactionRollback() {
        LoginLogCreateReqDTO request = new LoginLogCreateReqDTO();
        request.setLogType(100);
        request.setTraceId("synthetic-disabled-login");
        request.setUserId(990001L);
        request.setUserType(1);
        request.setUsername("synthetic-member");
        request.setUserIp("127.0.0.1");
        request.setUserAgent("isolated-login-audit-test");
        request.setResult(USER_DISABLED.getResult());

        TransactionTemplate caller = new TransactionTemplate(transactionManager);
        assertThrows(IllegalStateException.class, () -> caller.executeWithoutResult(status -> {
            loginLogService.createLoginLog(request);
            throw new IllegalStateException("synthetic denied-login rollback");
        }));

        LoginLogDO persisted = loginLogMapper.selectOne(null);
        assertNotNull(persisted, "denied-login evidence must survive the caller rollback");
        assertPojoEquals(request, persisted);
    }

    @Test
    public void successfulLoginAuditDoesNotOutliveCallerRollback() {
        LoginLogCreateReqDTO request = randomPojo(LoginLogCreateReqDTO.class);
        request.setResult(SUCCESS.getResult());
        TransactionTemplate caller = new TransactionTemplate(transactionManager);
        assertThrows(IllegalStateException.class, () -> caller.executeWithoutResult(status -> {
            loginLogService.createLoginLog(request);
            throw new IllegalStateException("synthetic token issuance failure");
        }));
        assertNull(loginLogMapper.selectOne(null));
    }

    @Test
    public void testGetLoginLogPage() {
        // mock 数据
        LoginLogDO loginLogDO = randomPojo(LoginLogDO.class, o -> {
            o.setUserIp("192.168.199.16");
            o.setUsername("wang");
            o.setResult(SUCCESS.getResult());
            o.setCreateTime(buildTime(2021, 3, 6));
        });
        loginLogMapper.insert(loginLogDO);
        // 测试 status 不匹配
        loginLogMapper.insert(cloneIgnoreId(loginLogDO, o -> o.setResult(CAPTCHA_CODE_ERROR.getResult())));
        // 测试 ip 不匹配
        loginLogMapper.insert(cloneIgnoreId(loginLogDO, o -> o.setUserIp("192.168.128.18")));
        // 测试 username 不匹配
        loginLogMapper.insert(cloneIgnoreId(loginLogDO, o -> o.setUsername("yshop")));
        // 测试 createTime 不匹配
        loginLogMapper.insert(cloneIgnoreId(loginLogDO, o -> o.setCreateTime(buildTime(2021, 2, 6))));
        // 构造调用参数
        LoginLogPageReqVO reqVO = new LoginLogPageReqVO();
        reqVO.setUsername("wang");
        reqVO.setUserIp("192.168.199");
        reqVO.setStatus(true);
        reqVO.setCreateTime(buildBetweenTime(2021, 3, 5, 2021, 3, 7));

        // 调用
        PageResult<LoginLogDO> pageResult = loginLogService.getLoginLogPage(reqVO);
        // 断言，只查到了一条符合条件的
        assertEquals(1, pageResult.getTotal());
        assertEquals(1, pageResult.getList().size());
        assertPojoEquals(loginLogDO, pageResult.getList().get(0));
    }

    @Test
    public void testCreateLoginLog() {
        LoginLogCreateReqDTO reqDTO = randomPojo(LoginLogCreateReqDTO.class);

        // 调用
        loginLogService.createLoginLog(reqDTO);
        // 断言
        LoginLogDO loginLogDO = loginLogMapper.selectOne(null);
        assertPojoEquals(reqDTO, loginLogDO);
    }

}
