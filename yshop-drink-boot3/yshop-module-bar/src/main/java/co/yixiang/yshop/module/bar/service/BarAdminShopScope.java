package co.yixiang.yshop.module.bar.service;

import co.yixiang.yshop.framework.security.core.util.SecurityFrameworkUtils;
import co.yixiang.yshop.module.order.enums.AdminShopScope;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.Set;

/** Order 方案二的门店范围：复用 yshop.bar.access.admin-shops（默认拒绝，super_admin 直通由调用方处理）。 */
@Component
@Order(0)
@RequiredArgsConstructor
public class BarAdminShopScope implements AdminShopScope {

    private final BarAccess access;
    private final co.yixiang.yshop.module.bar.dal.mysql.BarShopMapper shops;

    @Override
    public Long resolveMallShopId(Long authorizedBarShopId) {
        var active = shops.activeList();
        if (authorizedBarShopId == null || active == null) throw forbidden();
        Long mallShopId = active.stream().filter(row -> row.get("id") instanceof Number
                && ((Number)row.get("id")).longValue() == authorizedBarShopId)
                .map(row -> row.get("mallShopId"))
                .filter(id -> id instanceof Number && ((Number)id).longValue() > 0)
                .map(id -> ((Number)id).longValue()).findFirst().orElseThrow(this::forbidden);
        if (active.stream().filter(row -> row.get("mallShopId") instanceof Number
                && ((Number)row.get("mallShopId")).longValue() == mallShopId).count() != 1) throw forbidden();
        return mallShopId;
    }

    private RuntimeException forbidden() {
        return co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception(
                co.yixiang.yshop.framework.common.exception.enums.GlobalErrorCodeConstants.FORBIDDEN);
    }

    @Override
    public boolean canManageShop(Long userId, Long shopId) {
        Long loginUserId = SecurityFrameworkUtils.getLoginUserId();
        return loginUserId != null && loginUserId.equals(userId) && shopId != null
                && access.currentAdminShops().contains(shopId);
    }

    @Override
    public boolean isSuperAdmin(Long userId) {
        Long loginUserId = SecurityFrameworkUtils.getLoginUserId();
        return loginUserId != null && loginUserId.equals(userId) && access.isSuperAdmin();
    }

    @Override
    public Set<Long> allowedShops(Long userId) {
        Long loginUserId = SecurityFrameworkUtils.getLoginUserId();
        return loginUserId == null || !loginUserId.equals(userId) ? Set.of() : access.currentAdminShops();
    }
}
