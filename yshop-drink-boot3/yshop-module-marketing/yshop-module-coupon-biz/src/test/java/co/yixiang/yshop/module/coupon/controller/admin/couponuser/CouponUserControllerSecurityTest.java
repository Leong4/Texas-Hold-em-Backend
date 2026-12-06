package co.yixiang.yshop.module.coupon.controller.admin.couponuser;

import co.yixiang.yshop.module.coupon.controller.admin.couponuser.vo.CouponUserIssueReqVO;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;

import static org.junit.jupiter.api.Assertions.*;

class CouponUserControllerSecurityTest {
    @Test void issueUsesTheExistingNarrowCreatePermissionAndReceiptReadsRequireQuery() throws Exception {
        var issue = CouponUserController.class.getMethod("issue", CouponUserIssueReqVO.class);
        assertEquals("/issue", issue.getAnnotation(PostMapping.class).value()[0]);
        assertEquals("@ss.hasPermission('coupon:user:create')", issue.getAnnotation(PreAuthorize.class).value());

        assertEquals("@ss.hasPermission('coupon:user:query')",
                CouponUserController.class.getMethod("getUserList", Integer.class).getAnnotation(PreAuthorize.class).value());
        assertEquals("@ss.hasPermission('coupon:user:query')",
                CouponUserController.class.getMethod("getUserPage",
                        co.yixiang.yshop.module.coupon.controller.admin.couponuser.vo.CouponUserPageReqVO.class)
                        .getAnnotation(PreAuthorize.class).value());
        assertEquals("@ss.hasPermission('coupon:user:query')",
                CouponUserController.class.getMethod("getUser", Integer.class).getAnnotation(PreAuthorize.class).value());
        assertEquals("@ss.hasPermission('coupon:user:export')",
                CouponUserController.class.getMethod("exportUserExcel",
                        co.yixiang.yshop.module.coupon.controller.admin.couponuser.vo.CouponUserExportReqVO.class,
                        jakarta.servlet.http.HttpServletResponse.class).getAnnotation(PreAuthorize.class).value());
    }
}
