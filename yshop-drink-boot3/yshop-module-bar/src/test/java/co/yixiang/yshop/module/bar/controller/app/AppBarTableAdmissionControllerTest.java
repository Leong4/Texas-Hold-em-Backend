package co.yixiang.yshop.module.bar.controller.app;

import co.yixiang.yshop.framework.security.core.annotations.PreAuthenticated;
import co.yixiang.yshop.framework.test.core.ut.BaseDbUnitTest;
import co.yixiang.yshop.module.bar.enums.ErrorCodeConstants;
import co.yixiang.yshop.module.bar.service.BarAdmissionService;
import co.yixiang.yshop.module.bar.service.BarAssetService;
import co.yixiang.yshop.module.bar.service.BarRoundJoinService;
import co.yixiang.yshop.module.bar.service.BarShopService;
import co.yixiang.yshop.module.bar.service.BarWxacodeService;
import co.yixiang.yshop.module.bar.service.engine.BarAdmissionQrToken;
import co.yixiang.yshop.module.member.api.user.MemberUserApi;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.web.bind.annotation.PostMapping;

import javax.sql.DataSource;
import java.lang.reflect.Method;

import static co.yixiang.yshop.framework.test.core.util.AssertUtils.assertServiceException;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 会员端桌编码换签 token：桌位/座位校验、跨店歧义防护与现签 R1 验签。 */
@Import({BarAdmissionService.class, BarAssetService.class, BarRoundJoinService.class,
        BarShopService.class, BarWxacodeService.class})
@TestPropertySource(properties = {
        "spring.datasource.url=${bar.audit.jdbc-url:jdbc:h2:mem:baradmissiontoken;MODE=MYSQL;DATABASE_TO_UPPER=false;NON_KEYWORDS=value;}",
        "spring.datasource.username=${bar.audit.jdbc-user:sa}",
        "spring.sql.init.schema-locations=${bar.audit.schema:classpath:/sql/bar_full_test.sql}",
        "spring.sql.init.mode=always", "yshop.bar.qr-secret=synthetic-wxacode-unit-secret"})
@Sql(scripts = "/sql/bar_full_clean.sql", executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
class AppBarTableAdmissionControllerTest extends BaseDbUnitTest {

    private static final String SECRET = "synthetic-wxacode-unit-secret";

    @Resource
    private BarWxacodeService wxacodeService;
    @Resource
    private DataSource dataSource;
    @MockitoBean
    private MemberUserApi members;

    private AppBarTableAdmissionController controller;

    @BeforeEach
    void setup() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("INSERT INTO bar_shop(id,name,status) VALUES(1001,'synthetic shop',0),(1002,'other synthetic shop',0)");
        jdbc.update("INSERT INTO bar_table(id,shop_id,table_code,name,status) VALUES "
                + "(1,1001,'T1','一号桌',0),(2,1002,'T1','二店一号桌',0),(3,1001,'T9','九号桌',0)");
        jdbc.update("INSERT INTO bar_seat(id,shop_id,table_id,seat_no,status) VALUES "
                + "(1,1001,1,1,0),(2,1002,2,1,0),(3,1001,3,1,0)");
        controller = new AppBarTableAdmissionController(wxacodeService);
    }

    @Test
    void exchangesTableCodeForFreshlySignedTokenWithinShopContext() {
        var vo = controller.admissionToken(req("T1", 1, 1001L)).getData();
        assertEquals("T1", vo.tableCode());
        assertEquals(1, vo.seatNo());
        assertEquals("一号桌", vo.tableName());
        var target = BarAdmissionQrToken.verify(SECRET, vo.token());
        assertEquals(1001, target.shopId());
        assertEquals(1, target.tableId());
        assertEquals("T1", target.tableCode());
        assertEquals(1, target.seatNo());
    }

    @Test
    void resolvesGloballyUniqueTableWithoutShopId() {
        var vo = controller.admissionToken(req("T9", 1, null)).getData();
        assertEquals("九号桌", vo.tableName());
        assertEquals(1001, BarAdmissionQrToken.verify(SECRET, vo.token()).shopId());
    }

    @Test
    void rejectsAmbiguousTableCodeWhenShopIdMissing() {
        assertServiceException(() -> controller.admissionToken(req("T1", 1, null)),
                ErrorCodeConstants.INVALID_ARGUMENT);
    }

    @Test
    void rejectsUnknownTableCodeAndOutOfRangeSeatNo() {
        assertServiceException(() -> controller.admissionToken(req("NOPE", 1, 1001L)),
                ErrorCodeConstants.TABLE_NOT_FOUND);
        assertServiceException(() -> controller.admissionToken(req("T1", 10, 1001L)),
                ErrorCodeConstants.INVALID_ARGUMENT);
        assertServiceException(() -> controller.admissionToken(req("t1", 1, 1001L)),
                ErrorCodeConstants.INVALID_ARGUMENT);
    }

    @Test
    void rejectsSeatThatDoesNotExistInManagedSeatSet() {
        assertServiceException(() -> controller.admissionToken(req("T1", 5, 1001L)),
                ErrorCodeConstants.SEAT_NOT_FOUND);
    }

    @Test
    void declaresMemberAuthenticationAndTableTokenRoute() throws Exception {
        Method method = AppBarTableAdmissionController.class.getMethod("admissionToken",
                AppBarTableAdmissionController.AdmissionTokenReqVO.class);
        assertNotNull(method.getAnnotation(PreAuthenticated.class));
        PostMapping mapping = method.getAnnotation(PostMapping.class);
        assertNotNull(mapping);
        assertEquals("/tables/admission-token", mapping.value()[0]);
    }

    private AppBarTableAdmissionController.AdmissionTokenReqVO req(String tableCode, int seatNo, Long shopId) {
        return new AppBarTableAdmissionController.AdmissionTokenReqVO(tableCode, seatNo, shopId);
    }
}
