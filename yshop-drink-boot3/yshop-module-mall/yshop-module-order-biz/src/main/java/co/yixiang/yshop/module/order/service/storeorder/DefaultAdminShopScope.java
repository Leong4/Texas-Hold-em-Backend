package co.yixiang.yshop.module.order.service.storeorder;

import co.yixiang.yshop.framework.security.core.service.SecurityFrameworkService;
import co.yixiang.yshop.framework.security.core.util.SecurityFrameworkUtils;
import co.yixiang.yshop.module.order.enums.AdminShopScope;
import lombok.RequiredArgsConstructor;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.Set;

/** Fallback scope: only super admins pass; the bar module overrides with admin-shops config. */
@Component
@Order(Ordered.LOWEST_PRECEDENCE)
@RequiredArgsConstructor
public class DefaultAdminShopScope implements AdminShopScope {
    private final SecurityFrameworkService security;

    @Override
    public boolean canManageShop(Long userId, Long shopId) {
        return shopId != null && isSuperAdmin(userId);
    }

    @Override
    public boolean isSuperAdmin(Long userId) {
        Long loginUserId = SecurityFrameworkUtils.getLoginUserId();
        return loginUserId != null && loginUserId.equals(userId) && security.hasRole("super_admin");
    }

    @Override
    public Set<Long> allowedShops(Long userId) {
        return Set.of();
    }
}
