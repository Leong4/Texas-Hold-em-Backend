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
import org.springframework.test.context.jdbc.Sql;

import javax.sql.DataSource;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** bar_shop.mall_shop_id 显式结算映射：未配置必须为 null（fail-closed），配置后按原样透出。 */
@Import({BarShopService.class})
@TestPropertySource(properties={
        "spring.datasource.url=${bar.audit.jdbc-url:jdbc:h2:mem:barshopmapping;MODE=MYSQL;DATABASE_TO_UPPER=false;NON_KEYWORDS=value;}",
        "spring.sql.init.schema-locations=${bar.audit.schema:classpath:/sql/bar_full_test.sql}",
        "spring.sql.init.mode=always", "spring.datasource.username=${bar.audit.jdbc-user:sa}"})
@Sql(scripts="/sql/bar_full_clean.sql", executionPhase=Sql.ExecutionPhase.AFTER_TEST_METHOD)
class BarShopMappingContextTest extends BaseDbUnitTest {
    @Resource BarShopService shops;
    @Resource javax.sql.DataSource dataSource;
    @MockitoBean MemberUserApi members;
    JdbcTemplate jdbc;

    @BeforeEach void setup() {
        jdbc = new JdbcTemplate(dataSource);
    }

    @Test void unconfiguredMappingStaysNullAndActiveShopsStayOrdered() {
        jdbc.update("INSERT INTO bar_shop(id,name,status) VALUES(1001,'one',0),(1002,'two',0)");

        List<Map<String,Object>> list = shops.shops();

        assertEquals(2, list.size());
        assertEquals(1001, ((Number) list.get(0).get("id")).longValue());
        assertTrue(list.stream().allMatch(row -> row.get("mallShopId") == null),
                "未配置映射时 mallShopId 必须为 null，不得回退猜测");
    }

    @Test void configuredMappingIsExposedAsMallShopId() {
        jdbc.update("INSERT INTO bar_shop(id,name,status,mall_shop_id) VALUES(1001,'one',0,2),(1002,'two',0,NULL)");

        List<Map<String,Object>> list = shops.shops();

        assertEquals(2, list.size());
        assertEquals(2L, ((Number) list.get(0).get("mallShopId")).longValue());
        assertNull(list.get(1).get("mallShopId"));
    }
}
