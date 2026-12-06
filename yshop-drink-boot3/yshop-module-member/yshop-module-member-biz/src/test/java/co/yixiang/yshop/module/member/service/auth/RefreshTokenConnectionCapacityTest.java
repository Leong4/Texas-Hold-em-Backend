package co.yixiang.yshop.module.member.service.auth;

import co.yixiang.yshop.framework.common.enums.CommonStatusEnum;
import co.yixiang.yshop.framework.common.enums.UserTypeEnum;
import co.yixiang.yshop.module.member.controller.app.auth.vo.AppAuthLoginRespVO;
import co.yixiang.yshop.module.member.dal.dataobject.user.MemberUserDO;
import co.yixiang.yshop.module.member.dal.mysql.user.MemberUserMapper;
import co.yixiang.yshop.module.system.api.oauth2.OAuth2TokenApi;
import co.yixiang.yshop.module.system.api.oauth2.dto.OAuth2AccessTokenRespDTO;
import com.alibaba.druid.pool.DruidDataSource;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.AbstractDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Actual service transaction proxy and actual pool; external token and member stores are synthetic. */
class RefreshTokenConnectionCapacityTest {
    @Test
    void twoConcurrentRefreshesDoNotReserveAnUnusedOuterConnection() throws Exception {
        try (DruidDataSource pool = new DruidDataSource()) {
            pool.setUrl("jdbc:h2:mem:refresh_capacity_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
            pool.setDriverClassName("org.h2.Driver");
            pool.setUsername("sa");
            pool.setPassword("");
            pool.setInitialSize(1);
            pool.setMinIdle(1);
            pool.setMaxActive(2);
            pool.setMaxWait(300);
            JdbcTemplate setup = new JdbcTemplate(pool);
            setup.execute("CREATE TABLE refresh_effects(id INT PRIMARY KEY)");

            CyclicBarrier firstConnectionsHeld = new CyclicBarrier(2);
            AtomicInteger borrows = new AtomicInteger();
            AbstractDataSource gated = new AbstractDataSource() {
                @Override
                public Connection getConnection() throws SQLException {
                    Connection connection = pool.getConnection();
                    if (borrows.incrementAndGet() <= 2) {
                        try {
                            firstConnectionsHeld.await(5, TimeUnit.SECONDS);
                        } catch (Exception failure) {
                            connection.close();
                            throw new SQLException("synthetic first-connection barrier failed", failure);
                        }
                    }
                    return connection;
                }
                @Override
                public Connection getConnection(String username, String password) throws SQLException {
                    throw new SQLException("credential overrides are not used by this isolated fixture");
                }
            };
            JdbcTemplate jdbc = new JdbcTemplate(gated);
            DataSourceTransactionManager manager = new DataSourceTransactionManager(gated);
            MemberAuthServiceImpl implementation = new MemberAuthServiceImpl();
            MemberUserMapper members = mock(MemberUserMapper.class);
            OAuth2TokenApi tokens = mock(OAuth2TokenApi.class);
            ReflectionTestUtils.setField(implementation, "transactionManager", manager);
            ReflectionTestUtils.setField(implementation, "userMapper", members);
            ReflectionTestUtils.setField(implementation, "oauth2TokenApi", tokens);
            TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), MemberUserDO.class);
            MemberUserDO enabled = new MemberUserDO();
            enabled.setId(90001L);
            enabled.setStatus(CommonStatusEnum.ENABLE.getStatus());
            when(members.selectOne(any(Wrapper.class))).thenAnswer(invocation -> {
                assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
                return enabled;
            });
            AtomicInteger issued = new AtomicInteger();
            when(tokens.refreshAccessToken(anyString(), anyString())).thenAnswer(invocation -> {
                assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
                int id = issued.incrementAndGet();
                jdbc.update("INSERT INTO refresh_effects(id) VALUES (?)", id);
                OAuth2AccessTokenRespDTO token = new OAuth2AccessTokenRespDTO();
                token.setUserId(90001L);
                token.setUserType(UserTypeEnum.MEMBER.getValue());
                token.setAccessToken("synthetic-access-" + id);
                token.setRefreshToken("synthetic-refresh-" + id);
                token.setExpiresTime(LocalDateTime.now().plusMinutes(5));
                return token;
            });
            ProxyFactory factory = new ProxyFactory(implementation);
            factory.setProxyTargetClass(true);
            factory.addAdvice(new TransactionInterceptor(manager, new AnnotationTransactionAttributeSource()));
            MemberAuthServiceImpl service = (MemberAuthServiceImpl) factory.getProxy();
            var workers = Executors.newFixedThreadPool(2);
            List<Future<AppAuthLoginRespVO>> tasks = new ArrayList<>();
            List<Throwable> failures = new ArrayList<>();
            try {
                for (int id = 0; id < 2; id++) {
                    final int number = id;
                    tasks.add(workers.submit(() -> service.refreshToken("synthetic-request-" + number)));
                }
                for (Future<AppAuthLoginRespVO> task : tasks) {
                    try {
                        assertNotNull(task.get(8, TimeUnit.SECONDS).getAccessToken());
                    } catch (ExecutionException failure) {
                        failures.add(failure.getCause());
                    }
                }
                assertTrue(failures.stream().allMatch(this::isPoolAcquisitionTimeout),
                        "an unrelated exception must not be counted as the pool-saturation regression");
                assertTrue(failures.isEmpty(), () -> "Refresh connection-acquisition failures: "
                        + failures.stream().map(this::causeTypes).toList());
                assertEquals(2, setup.queryForObject("SELECT COUNT(*) FROM refresh_effects", Integer.class));
                assertEquals(0, pool.getActiveCount());
                verify(tokens, never()).removeAccessToken(anyString());
            } finally {
                workers.shutdownNow();
                assertTrue(workers.awaitTermination(5, TimeUnit.SECONDS));
            }
        }
    }

    private boolean isPoolAcquisitionTimeout(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof com.alibaba.druid.pool.GetConnectionTimeoutException) return true;
        }
        return false;
    }

    private String causeTypes(Throwable failure) {
        java.util.StringJoiner names = new java.util.StringJoiner(" -> ");
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) names.add(cause.getClass().getName());
        return names.toString();
    }
}
