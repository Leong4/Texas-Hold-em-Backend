package co.yixiang.yshop.module.product.api.product;

import co.yixiang.yshop.framework.common.pojo.PageParam;
import co.yixiang.yshop.module.product.dal.mysql.storeproduct.StoreProductMapper;
import co.yixiang.yshop.module.product.dal.mysql.storeproductattrvalue.StoreProductAttrValueMapper;
import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.baomidou.mybatisplus.spring.MybatisSqlSessionFactoryBean;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StaffInventoryReadApiDatabaseTest {

    @Test
    void appliesShopAndDeletionFiltersBeforeStableDatabasePaging() throws Exception {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:staff_inventory_" + UUID.randomUUID().toString().replace("-", "")
                + ";MODE=MYSQL;DATABASE_TO_UPPER=false;DB_CLOSE_DELAY=-1");
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("CREATE TABLE yshop_store_product (" +
                "id BIGINT PRIMARY KEY, shop_id INT NOT NULL, deleted TINYINT NOT NULL, " +
                "store_name VARCHAR(100) NOT NULL, is_show INT NOT NULL)");
        jdbc.execute("CREATE TABLE yshop_store_product_attr_value (" +
                "id BIGINT PRIMARY KEY, product_id BIGINT NOT NULL, sku VARCHAR(100) NOT NULL, " +
                "stock INT NOT NULL, drink_card_price_tenths INT)");
        jdbc.update("INSERT INTO yshop_store_product VALUES (1, 1001, 0, '本店商品', 1)");
        jdbc.update("INSERT INTO yshop_store_product VALUES (2, 1001, 1, '已删除商品', 1)");
        jdbc.update("INSERT INTO yshop_store_product VALUES (3, 1002, 0, '其他门店商品', 1)");
        jdbc.update("INSERT INTO yshop_store_product_attr_value VALUES (101, 1, '小杯', 7, 10)");
        jdbc.update("INSERT INTO yshop_store_product_attr_value VALUES (102, 1, '大杯', 4, 15)");
        jdbc.update("INSERT INTO yshop_store_product_attr_value VALUES (201, 2, '删除SKU', 9, 20)");
        jdbc.update("INSERT INTO yshop_store_product_attr_value VALUES (301, 3, '越店SKU', 8, 25)");

        MybatisConfiguration configuration = new MybatisConfiguration();
        configuration.setMapUnderscoreToCamelCase(true);
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.H2));
        configuration.addInterceptor(interceptor);
        configuration.addMapper(StoreProductMapper.class);
        configuration.addMapper(StoreProductAttrValueMapper.class);

        MybatisSqlSessionFactoryBean factoryBean = new MybatisSqlSessionFactoryBean();
        factoryBean.setDataSource(dataSource);
        factoryBean.setConfiguration(configuration);
        factoryBean.afterPropertiesSet();
        SqlSessionFactory factory = factoryBean.getObject();

        try (SqlSession session = factory.openSession(true)) {
            StaffInventoryReadApiImpl api = new StaffInventoryReadApiImpl();
            ReflectionTestUtils.setField(api, "storeProductMapper", session.getMapper(StoreProductMapper.class));
            ReflectionTestUtils.setField(api, "storeProductAttrValueMapper",
                    session.getMapper(StoreProductAttrValueMapper.class));

            var firstPage = api.page(1001L, page(1, 1));
            assertEquals(2L, firstPage.getTotal());
            assertEquals(102L, firstPage.getList().get(0).skuId());
            assertEquals("大杯", firstPage.getList().get(0).sku());
            assertEquals(4, firstPage.getList().get(0).stock());

            var secondPage = api.page(1001L, page(2, 1));
            assertEquals(101L, secondPage.getList().get(0).skuId());
            var emptyPage = api.page(1001L, page(3, 1));
            assertEquals(2L, emptyPage.getTotal());
            assertTrue(emptyPage.getList().isEmpty());
        }
    }

    private static PageParam page(int pageNo, int pageSize) {
        PageParam page = new PageParam();
        page.setPageNo(pageNo);
        page.setPageSize(pageSize);
        return page;
    }
}
