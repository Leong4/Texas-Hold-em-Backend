package co.yixiang.yshop.module.order.api;

import co.yixiang.yshop.framework.common.pojo.PageParam;
import co.yixiang.yshop.module.order.dal.mysql.storeorder.StoreOrderMapper;
import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.baomidou.mybatisplus.spring.MybatisSqlSessionFactoryBean;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class StaffOrderReadApiDatabaseTest {
    @Test void databaseFiltersScopeAndDeletionBeforePagingAndSelectsNoPrivateColumns() throws Exception {
        var dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:staff_order_" + UUID.randomUUID().toString().replace("-", "")
                + ";MODE=MYSQL;DATABASE_TO_UPPER=false;DB_CLOSE_DELAY=-1");
        var jdbc = new JdbcTemplate(dataSource);
        // Deliberately omit every customer contact/remark column. SELECT * / full DO projection fails.
        jdbc.execute("CREATE TABLE yshop_store_order (id BIGINT PRIMARY KEY, shop_id BIGINT, deleted TINYINT, "
                + "is_system_del INT, order_id VARCHAR(64), create_time TIMESTAMP, paid INT, status INT, cancel_status TINYINT DEFAULT 0, "
                + "refund_status INT, total_num INT, pay_asset VARCHAR(32), pay_price DECIMAL(18,2), "
                + "drink_card_tenths_payable BIGINT)"
            );
        jdbc.update("INSERT INTO yshop_store_order VALUES (1,1001,0,0,'cash-order',CURRENT_TIMESTAMP,0,0,0,0,2,NULL,12.50,NULL)");
        jdbc.update("INSERT INTO yshop_store_order VALUES (2,1001,0,0,'card-order',CURRENT_TIMESTAMP,1,0,0,0,1,'DRINK_CARD',0,15)");
        jdbc.update("INSERT INTO yshop_store_order VALUES (3,1002,0,0,'other-shop',CURRENT_TIMESTAMP,1,0,0,0,1,'CASH',1,NULL)");
        jdbc.update("INSERT INTO yshop_store_order VALUES (4,1001,1,0,'customer-deleted',CURRENT_TIMESTAMP,1,0,0,0,1,'CASH',1,NULL)");
        jdbc.update("INSERT INTO yshop_store_order VALUES (5,1001,0,1,'admin-deleted',CURRENT_TIMESTAMP,1,0,0,0,1,'CASH',1,NULL)");

        var config = new MybatisConfiguration(); config.setMapUnderscoreToCamelCase(true);
        var interceptor = new MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.H2)); config.addInterceptor(interceptor);
        config.addMapper(StoreOrderMapper.class);
        var factoryBean = new MybatisSqlSessionFactoryBean();
        factoryBean.setDataSource(dataSource); factoryBean.setConfiguration(config); factoryBean.afterPropertiesSet();
        try (var session = factoryBean.getObject().openSession(true)) {
            var api = new StaffOrderReadApiImpl();
            ReflectionTestUtils.setField(api, "storeOrderMapper", session.getMapper(StoreOrderMapper.class));
            var first = api.page(1001L, page(1));
            assertEquals(2L, first.getTotal());
            assertEquals("card-order", first.getList().get(0).orderId());
            assertEquals("DRINK_CARD", first.getList().get(0).payAsset());
            assertEquals(15L, first.getList().get(0).drinkCardTenthsPayable());
            assertEquals("PAID_UNSHIPPED", first.getList().get(0).statusCode());
            var second = api.page(1001L, page(2));
            assertEquals("cash-order", second.getList().get(0).orderId());
            assertEquals(1250L, second.getList().get(0).payPriceFen());
            assertEquals("CASH", second.getList().get(0).payAsset());
            assertEquals("UNPAID", second.getList().get(0).statusCode());
            var empty = api.page(1001L, page(3));
            assertEquals(2L, empty.getTotal()); assertTrue(empty.getList().isEmpty());
        }
    }
    private static PageParam page(int no) { var page = new PageParam(); page.setPageNo(no); page.setPageSize(1); return page; }
}
