package co.yixiang.yshop.module.order.service.storeordercartinfo;

import co.yixiang.yshop.module.order.dal.dataobject.storeordercartinfo.StoreOrderCartInfoDO;
import co.yixiang.yshop.module.order.dal.mysql.storeordercartinfo.StoreOrderCartInfoMapper;
import co.yixiang.yshop.module.product.dal.dataobject.storeproduct.StoreProductDO;
import co.yixiang.yshop.module.product.dal.dataobject.storeproductattrvalue.StoreProductAttrValueDO;
import co.yixiang.yshop.module.product.service.storeproduct.AppStoreProductService;
import co.yixiang.yshop.module.product.service.storeproductattrvalue.StoreProductAttrValueService;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.test.util.AopTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class StoreOrderCartInfoTransactionTest {
    @Configuration
    @EnableAsync
    @EnableTransactionManagement(proxyTargetClass = true)
    static class Config {
        @Bean DataSource dataSource() {
            JdbcDataSource source = new JdbcDataSource();
            source.setURL("jdbc:h2:mem:cart_tx_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
            return source;
        }
        @Bean PlatformTransactionManager transactionManager(DataSource source) { return new DataSourceTransactionManager(source); }
        @Bean JdbcTemplate jdbc(DataSource source) { return new JdbcTemplate(source); }
        @Bean AppStoreProductService appStoreProductService() { return mock(AppStoreProductService.class); }
        @Bean StoreProductAttrValueService storeProductAttrValueService() { return mock(StoreProductAttrValueService.class); }
        @Bean StoreOrderCartInfoMapper storeOrderCartInfoMapper() { return mock(StoreOrderCartInfoMapper.class); }
        @Bean StoreOrderCartInfoServiceImpl snapshotService() { return spy(new StoreOrderCartInfoServiceImpl()); }
        @Bean ThreadPoolTaskExecutor taskExecutor() {
            ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
            executor.setCorePoolSize(1); executor.setMaxPoolSize(1); executor.setWaitForTasksToCompleteOnShutdown(true);
            return executor;
        }
    }

    @Test
    void orderLinesShareTheOuterTransactionEvenWhenAsyncSupportIsEnabled() throws Exception {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(Config.class)) {
            JdbcTemplate jdbc = context.getBean(JdbcTemplate.class);
            jdbc.execute("CREATE TABLE order_line_snapshot(id BIGINT PRIMARY KEY, price DECIMAL(8,2))");
            StoreProductDO product = new StoreProductDO(); product.setStoreName("test"); product.setImage("");
            StoreProductAttrValueDO sku = new StoreProductAttrValueDO(); sku.setPrice(new BigDecimal("12.50"));
            when(context.getBean(AppStoreProductService.class).getById("1")).thenReturn(product);
            when(context.getBean(StoreProductAttrValueService.class).getOne(any())).thenReturn(sku);
            StoreOrderCartInfoServiceImpl service = context.getBean(StoreOrderCartInfoServiceImpl.class);
            AtomicBoolean insideTransaction = new AtomicBoolean();
            CountDownLatch written = new CountDownLatch(1);
            doAnswer(invocation -> {
                insideTransaction.set(TransactionSynchronizationManager.isActualTransactionActive());
                Collection<StoreOrderCartInfoDO> rows = invocation.getArgument(0);
                jdbc.update("INSERT INTO order_line_snapshot VALUES (?,?)", 71L, rows.iterator().next().getPrice());
                written.countDown(); return true;
            }).when((StoreOrderCartInfoServiceImpl) AopTestUtils.getUltimateTargetObject(service)).saveBatch(any(Collection.class));
            TransactionTemplate transaction = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
            assertThrows(IllegalStateException.class, () -> transaction.execute(status -> {
                service.saveCartInfo(71L, "order-71", List.of("1"), List.of("1"), List.of("cup"));
                try { assertTrue(written.await(3, TimeUnit.SECONDS)); }
                catch (InterruptedException e) { throw new IllegalStateException(e); }
                throw new IllegalStateException("synthetic post-snapshot order failure");
            }));
            assertTrue(insideTransaction.get(), "order lines must not escape to an async transaction");
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM order_line_snapshot", Integer.class));
        }
    }

    @Test
    void anOrderLineWriteWithoutAnOrderTransactionIsRejected() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(Config.class)) {
            StoreOrderCartInfoService service = context.getBean(StoreOrderCartInfoService.class);
            assertThrows(IllegalTransactionStateException.class,
                    () -> service.saveCartInfo(1L, "no-order", List.of(), List.of(), List.of()));
        }
    }
}
