package co.yixiang.yshop.module.coupon.service.couponuser;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CouponAuditJdbcUrlGuardTest {

    @Test
    void acceptsOnlyExplicitlyApprovedDisposableLoopbackTarget() {
        String url = "jdbc:mysql://127.0.0.1:54321/coupon_audit";

        assertEquals(url, CouponIssuanceDatabaseTest.requireDisposableAuditUrl(url, "true"));
    }

    @Test
    void requiresExplicitDisposableApprovalBeforeAcceptingAnyDatabaseUrl() {
        String url = "jdbc:mysql://127.0.0.1:54321/coupon_audit";

        assertThrows(IllegalArgumentException.class,
                () -> CouponIssuanceDatabaseTest.requireDisposableAuditUrl(url, null));
        assertThrows(IllegalArgumentException.class,
                () -> CouponIssuanceDatabaseTest.requireDisposableAuditUrl(url, "false"));
    }

    @Test
    void rejectsDefaultOrNonEphemeralPortsOtherHostsAndWrongSchemas() {
        List<String> unsafeUrls = List.of(
                "jdbc:mysql://127.0.0.1:3306/coupon_audit",
                "jdbc:mysql://127.0.0.1:49151/coupon_audit",
                "jdbc:mysql://127.0.0.1:65536/coupon_audit",
                "jdbc:mysql://localhost:54321/coupon_audit",
                "jdbc:mysql://127.0.0.2:54321/coupon_audit",
                "jdbc:mysql://192.0.2.1:54321/coupon_audit",
                "jdbc:mysql://127.0.0.1:54321/mysql",
                "jdbc:mysql://127.0.0.1:54321/coupon_audit/../mysql",
                "jdbc:mysql://user:secret@127.0.0.1:54321/coupon_audit",
                "jdbc:mysql:loadbalance://127.0.0.1:54321/coupon_audit");

        for (String url : unsafeUrls) {
            assertThrows(IllegalArgumentException.class,
                    () -> CouponIssuanceDatabaseTest.requireDisposableAuditUrl(url, "true"), url);
        }
    }

    @Test
    void rejectsAllQueryOptionsAndMultiHostRedirectForms() {
        List<String> unsafeUrls = List.of(
                "jdbc:mysql://127.0.0.1:54321/coupon_audit?allowMultiQueries=true",
                "jdbc:mysql://127.0.0.1:54321/coupon_audit?host=192.0.2.1",
                "jdbc:mysql://127.0.0.1:54321/coupon_audit?useConfigs=maxPerformance",
                "jdbc:mysql://127.0.0.1:54321/coupon_audit#redirect",
                "jdbc:mysql://127.0.0.1:54321,127.0.0.1:54322/coupon_audit",
                "jdbc:mysql://127.0.0.1:54321/coupon_audit,address=(host=192.0.2.1:3306)");

        for (String url : unsafeUrls) {
            assertThrows(IllegalArgumentException.class,
                    () -> CouponIssuanceDatabaseTest.requireDisposableAuditUrl(url, "true"), url);
        }
    }
}
