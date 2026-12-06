package co.yixiang.yshop.module.bar.service;

import co.yixiang.yshop.framework.test.core.ut.BaseDbUnitTest;
import co.yixiang.yshop.module.member.api.user.MemberUserApi;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import javax.sql.DataSource;
import static co.yixiang.yshop.framework.test.core.util.AssertUtils.assertServiceException;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.SHOP_NOT_FOUND;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

@Import(BarShopService.class)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:bar_shop_active_audit;MODE=MYSQL;DATABASE_TO_UPPER=false;NON_KEYWORDS=value;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.sql.init.schema-locations=classpath:/sql/bar_full_test.sql",
        "spring.sql.init.mode=always"
})
class BarShopServiceActiveShopTest extends BaseDbUnitTest {

    @Resource
    private BarShopService shopService;

    @Resource
    private DataSource dataSource;

    private JdbcTemplate jdbc;

    @MockitoBean
    private MemberUserApi memberUserApi;

    @BeforeEach
    void seedIsolatedShopRows() {
        jdbc = new JdbcTemplate(dataSource);
        jdbc.update("DELETE FROM bar_shop");
        jdbc.update("INSERT INTO bar_shop (id, name, status) VALUES (?, ?, ?)", 81001L, "启用门店", 0);
        jdbc.update("INSERT INTO bar_shop (id, name, status) VALUES (?, ?, ?)", 81002L, "停用门店", 1);
    }

    @Test
    void requireShopUsesTheRealActiveShopMapperQuery() {
        assertDoesNotThrow(() -> shopService.requireShop(81001L));
        assertServiceException(() -> shopService.requireShop(81002L), SHOP_NOT_FOUND);
        assertServiceException(() -> shopService.requireShop(81999L), SHOP_NOT_FOUND);
        assertServiceException(() -> shopService.requireShop(null), SHOP_NOT_FOUND);
    }
}
