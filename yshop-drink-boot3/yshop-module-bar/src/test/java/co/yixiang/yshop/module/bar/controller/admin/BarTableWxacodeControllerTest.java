package co.yixiang.yshop.module.bar.controller.admin;

import cn.binarywang.wx.miniapp.api.WxMaQrcodeService;
import cn.binarywang.wx.miniapp.api.WxMaService;
import co.yixiang.yshop.framework.security.core.service.SecurityFrameworkService;
import co.yixiang.yshop.framework.security.core.util.SecurityFrameworkUtils;
import co.yixiang.yshop.framework.test.core.ut.BaseDbUnitTest;
import co.yixiang.yshop.module.bar.enums.ErrorCodeConstants;
import co.yixiang.yshop.module.bar.service.BarAccess;
import co.yixiang.yshop.module.bar.service.BarWxacodeService;
import co.yixiang.yshop.module.member.api.user.MemberUserApi;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;

import javax.sql.DataSource;
import java.util.Base64;
import java.util.Map;
import java.util.Set;

import static co.yixiang.yshop.framework.test.core.util.AssertUtils.assertServiceException;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 端点守卫：bar:table:write + 门店分配 + 桌位/座位存在性（签发前置校验，全部不触微信）。 */
@Import({co.yixiang.yshop.module.bar.service.BarAdmissionService.class,
        co.yixiang.yshop.module.bar.service.BarAssetService.class,
        co.yixiang.yshop.module.bar.service.BarRoundJoinService.class,
        co.yixiang.yshop.module.bar.service.BarShopService.class,
        co.yixiang.yshop.module.bar.service.BarWxacodeService.class})
@TestPropertySource(properties = {
        "spring.datasource.url=${bar.audit.jdbc-url:jdbc:h2:mem:barwxacode;MODE=MYSQL;DATABASE_TO_UPPER=false;NON_KEYWORDS=value;}",
        "spring.datasource.username=${bar.audit.jdbc-user:sa}",
        "spring.sql.init.schema-locations=${bar.audit.schema:classpath:/sql/bar_full_test.sql}",
        "spring.sql.init.mode=always", "yshop.bar.qr-secret=synthetic-wxacode-unit-secret"})
@Sql(scripts = "/sql/bar_full_clean.sql", executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
class BarTableWxacodeControllerTest extends BaseDbUnitTest {

    private static final Long SHOP = 1001L;
    private static final Long OTHER_SHOP = 1002L;
    private static final Long ADMIN = 9001L;
    private static final byte[] PNG = {1, 2, 3, -4};

    @Resource
    private BarWxacodeService wxacodeService;
    @Resource
    private DataSource dataSource;
    @MockitoBean
    private MemberUserApi members;
    @MockitoBean
    private WxMaService wxMaService;

    private SecurityFrameworkService security;
    private WxMaQrcodeService qrcode;
    private BarTableWxacodeController controller;

    @BeforeEach
    void setup() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("INSERT INTO bar_shop(id,name,status) VALUES(1001,'synthetic shop',0),(1002,'other synthetic shop',0)");
        jdbc.update("INSERT INTO bar_table(id,shop_id,table_code,name,status) VALUES(1,1001,'T1','一号桌',0)");
        jdbc.update("INSERT INTO bar_seat(id,shop_id,table_id,seat_no,status) VALUES(1,1001,1,3,0)");

        security = mock(SecurityFrameworkService.class);
        when(security.hasRole("super_admin")).thenReturn(false);
        var access = new BarAccess(security);
        access.setAdminShops(Map.of(ADMIN, Set.of(SHOP)));
        controller = new BarTableWxacodeController(access, wxacodeService);

        qrcode = mock(WxMaQrcodeService.class);
        when(wxMaService.getQrcodeService()).thenReturn(qrcode);
    }

    @Test
    void issuesBase64WxacodeWithSceneAndFixedPageForAuthorizedAdmin() throws Exception {
        when(qrcode.createWxaCodeUnlimitBytes("s1001cT1n3", "pages-bar/scan/index",
                false, "release", 430, true, null, false)).thenReturn(PNG);
        try (var auth = mockStatic(SecurityFrameworkUtils.class)) {
            auth.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(ADMIN);
            when(security.hasPermission("bar:table:write")).thenReturn(true);
            var response = controller.admissionWxacode(SHOP, 1L, 3);
            assertTrue(response.isSuccess());
            assertEquals("s1001cT1n3", response.getData().scene());
            assertEquals("pages-bar/scan/index", response.getData().page());
            assertEquals(Base64.getEncoder().encodeToString(PNG), response.getData().imageBase64());
        }
    }

    @Test
    void requiresTableWritePermissionAndShopScopeBeforeSigningAnything() throws Exception {
        try (var auth = mockStatic(SecurityFrameworkUtils.class)) {
            auth.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(ADMIN);
            when(security.hasPermission("bar:table:write")).thenReturn(false);
            assertThrows(RuntimeException.class, () -> controller.admissionWxacode(SHOP, 1L, 1));
            when(security.hasPermission("bar:table:write")).thenReturn(true);
            assertThrows(RuntimeException.class, () -> controller.admissionWxacode(OTHER_SHOP, 2L, 1));
            verifyNoInteractions(qrcode);
        }
    }

    @Test
    void rejectsMissingTableOutOfRangeSeatAndMissingSeat() throws Exception {
        try (var auth = mockStatic(SecurityFrameworkUtils.class)) {
            auth.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(ADMIN);
            when(security.hasPermission("bar:table:write")).thenReturn(true);
            assertServiceException(() -> controller.admissionWxacode(SHOP, 999L, 0),
                    ErrorCodeConstants.TABLE_NOT_FOUND);
            assertServiceException(() -> controller.admissionWxacode(SHOP, 1L, 10),
                    ErrorCodeConstants.INVALID_ARGUMENT);
            assertServiceException(() -> controller.admissionWxacode(SHOP, 1L, 9),
                    ErrorCodeConstants.SEAT_NOT_FOUND);
            verifyNoInteractions(qrcode);
        }
    }

    @Test
    void missingLoginNeverReachesSigningOrWechat() throws Exception {
        try (var auth = mockStatic(SecurityFrameworkUtils.class)) {
            auth.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(null);
            when(security.hasPermission("bar:table:write")).thenReturn(true);
            assertThrows(RuntimeException.class, () -> controller.admissionWxacode(SHOP, 1L, 1));
            verifyNoInteractions(qrcode);
            verifyNoInteractions(wxMaService);
        }
    }
}
