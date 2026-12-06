package co.yixiang.yshop.module.system.service.logger;

import co.yixiang.yshop.framework.test.core.ut.BaseDbUnitTest;
import co.yixiang.yshop.module.system.api.logger.dto.LoginLogCreateReqDTO;
import co.yixiang.yshop.module.system.dal.mysql.logger.LoginLogMapper;
import com.alibaba.druid.pool.DruidDataSource;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static co.yixiang.yshop.module.system.enums.logger.LoginResultEnum.USER_DISABLED;
import static org.junit.jupiter.api.Assertions.*;

/** Real mapper/transaction/pool evidence, using H2 only; not a production capacity benchmark. */
@Import(LoginLogServiceImpl.class)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:login_audit_capacity;MODE=MYSQL;DATABASE_TO_UPPER=false;DB_CLOSE_DELAY=-1;",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.type=com.alibaba.druid.pool.DruidDataSource",
        "spring.datasource.username=sa",
        "spring.datasource.password="
})
class LoginAuditConnectionCapacityTest extends BaseDbUnitTest {
    @Resource private DataSource dataSource;
    @Resource private PlatformTransactionManager transactionManager;
    @Resource private LoginLogServiceImpl loginLogService;
    @Resource private LoginLogMapper loginLogMapper;

    @Test
    void oneSpareConnectionAllowsBothIndependentAuditsToCommit() throws Exception {
        DruidDataSource pool = dataSource.unwrap(DruidDataSource.class);
        configureTestPool(pool, 3);
        assertEquals(3, pool.getMaxActive());
        List<Throwable> failures = runTwoOuterTransactions();
        assertTrue(failures.isEmpty(), "two parents plus one inner connection must complete");
        assertEquals(2, loginLogMapper.selectCount(null));
        assertEquals(0, pool.getActiveCount());
    }

    @Test
    void insufficientHeadroomTimesOutThenReleasesConnectionsAndCanRecover() throws Exception {
        DruidDataSource pool = dataSource.unwrap(DruidDataSource.class);
        configureTestPool(pool, 2);
        try {
            List<Throwable> failures = runTwoOuterTransactions();
            assertFalse(failures.isEmpty(), "two held parents leave no connection for REQUIRES_NEW");
            assertTrue(failures.stream().allMatch(this::isPoolAcquisitionTimeout),
                    "barrier, SQL and unrelated failures must not masquerade as pool-saturation evidence");
            assertEquals(0, pool.getActiveCount(), "failed acquisition must release caller connections");
            long before = loginLogMapper.selectCount(null);
            assertTrue(before < 2, "saturation is a real audit-persistence gap, not a successful load test");
            loginLogService.createLoginLog(request(3));
            assertEquals(before + 1, loginLogMapper.selectCount(null));
            assertEquals(0, pool.getActiveCount());
        } finally {
            pool.setMaxActive(3);
        }
    }

    private boolean isPoolAcquisitionTimeout(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof com.alibaba.druid.pool.GetConnectionTimeoutException) return true;
        }
        return false;
    }

    private void configureTestPool(DruidDataSource pool, int connections) {
        // This generic test datasource does not bind the starter's nested Druid settings.
        // Set and verify the actual pool; these are not asserted production settings.
        pool.setMinIdle(1);
        pool.setMaxWait(300);
        pool.setMaxActive(connections);
        pool.shrink(false);
        assertEquals(connections, pool.getMaxActive());
        assertEquals(300, pool.getMaxWait());
    }

    private List<Throwable> runTwoOuterTransactions() throws Exception {
        CyclicBarrier bothHoldingConnections = new CyclicBarrier(2);
        ExecutorService workers = Executors.newFixedThreadPool(2);
        List<Future<?>> tasks = new ArrayList<>();
        try {
            for (int number = 1; number <= 2; number++) {
                final int id = number;
                tasks.add(workers.submit(() -> new TransactionTemplate(transactionManager)
                        .executeWithoutResult(status -> {
                            new JdbcTemplate(dataSource).queryForObject("SELECT 1", Integer.class);
                            try {
                                bothHoldingConnections.await(5, TimeUnit.SECONDS);
                            } catch (Exception failure) {
                                throw new IllegalStateException("synthetic capacity barrier failed", failure);
                            }
                            loginLogService.createLoginLog(request(id));
                            status.setRollbackOnly();
                        })));
            }
            List<Throwable> failures = new ArrayList<>();
            for (Future<?> task : tasks) {
                try {
                    task.get(8, TimeUnit.SECONDS);
                } catch (ExecutionException failure) {
                    failures.add(failure.getCause());
                }
            }
            return failures;
        } finally {
            workers.shutdownNow();
            assertTrue(workers.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    private LoginLogCreateReqDTO request(int id) {
        return new LoginLogCreateReqDTO().setLogType(100).setTraceId("synthetic-capacity-" + id)
                .setUserId(990000L + id).setUserType(1).setUsername("synthetic-capacity-user-" + id)
                .setUserIp("127.0.0.1").setUserAgent("isolated-capacity-test")
                .setResult(USER_DISABLED.getResult());
    }
}
