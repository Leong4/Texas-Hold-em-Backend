package co.yixiang.yshop.module.bar.service;

import co.yixiang.yshop.framework.test.core.ut.BaseDbUnitTest;
import co.yixiang.yshop.module.bar.dal.dataobject.BarSkuGrantDO;
import co.yixiang.yshop.module.member.api.user.MemberUserApi;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import javax.sql.DataSource;
import java.util.List;

import static co.yixiang.yshop.framework.test.core.util.AssertUtils.assertServiceException;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.INVALID_ARGUMENT;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.SHOP_NOT_FOUND;
import static org.junit.jupiter.api.Assertions.assertEquals;

@Import({BarSkuGrantService.class, BarShopService.class})
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:bar_sku_grant_read_audit;MODE=MYSQL;DATABASE_TO_UPPER=false;NON_KEYWORDS=value;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.sql.init.schema-locations=classpath:/sql/bar_full_test.sql",
        "spring.sql.init.mode=always"
})
class BarSkuGrantReadTest extends BaseDbUnitTest {

    @Resource
    private BarSkuGrantService service;

    @Resource
    private DataSource dataSource;

    private JdbcTemplate jdbc;

    @MockitoBean
    private BarAssetService assets;

    @MockitoBean
    private MemberUserApi memberUserApi;

    @BeforeEach
    void seedIsolatedReadFixtures() {
        jdbc = new JdbcTemplate(dataSource);
        jdbc.update("DELETE FROM bar_sku_grant");
        jdbc.update("DELETE FROM yshop_store_product");
        jdbc.update("DELETE FROM bar_shop");
        jdbc.update("INSERT INTO bar_shop (id, name, status) VALUES (?, ?, ?), (?, ?, ?), (?, ?, ?)",
                81001L, "营业门店", 0, 81002L, "另一门店", 0, 81003L, "停业门店", 1);
        jdbc.update("UPDATE bar_shop SET mall_shop_id=id"); // Only these isolated fixtures share numeric IDs.
        jdbc.update("INSERT INTO yshop_store_product (id, shop_id, deleted) VALUES (?, ?, ?), (?, ?, ?)",
                91001L, 81001L, false, 91002L, 81002L, false);
        jdbc.update("INSERT INTO bar_sku_grant (id, shop_id, product_id, asset_type, item_id, qty, deleted) " +
                        "VALUES (?, ?, ?, ?, ?, ?, ?), (?, ?, ?, ?, ?, ?, ?), (?, ?, ?, ?, ?, ?, ?)",
                92001L, 81001L, 91001L, "CHIP", 0L, 5L, false,
                92002L, 81001L, 91001L, "BALANCE", 0L, 100L, false,
                92003L, 81002L, 91002L, "CHIP", 0L, 9L, false);
    }

    @Test
    void readsOnlyTheRequestedProductAndKeepsNullProductAsShopList() {
        assertEquals(List.of(92001L, 92002L), service.list(81001L, 91001L).stream()
                .map(BarSkuGrantDO::getId).toList());
        assertEquals(List.of(92001L, 92002L), service.list(81001L, null).stream()
                .map(BarSkuGrantDO::getId).toList());
    }

    @Test
    void rejectsInactiveOrMissingShopAndCrossShopProduct() {
        assertServiceException(() -> service.list(81003L, 91001L), SHOP_NOT_FOUND);
        assertServiceException(() -> service.list(81999L, null), SHOP_NOT_FOUND);
        assertServiceException(() -> service.list(81001L, 91002L), INVALID_ARGUMENT);
    }
}
