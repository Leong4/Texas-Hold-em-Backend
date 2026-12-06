package co.yixiang.yshop.module.bar.service;

import co.yixiang.yshop.framework.security.core.service.SecurityFrameworkService;
import co.yixiang.yshop.framework.security.core.util.SecurityFrameworkUtils;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import java.util.*;
import static co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception;
import static co.yixiang.yshop.framework.common.exception.enums.GlobalErrorCodeConstants.FORBIDDEN;

/** Permissions use upstream RBAC; shop assignments are explicit and default-deny. */
@Component
@ConfigurationProperties(prefix="yshop.bar.access")
@Data
@RequiredArgsConstructor
public class BarAccess {
    private static final List<String> BAR_PERMISSIONS = List.of(
            "bar:season:read", "bar:season:write",
            "bar:rule:read", "bar:rule:write",
            "bar:format:write", "bar:staffbind:write",
            "bar:tournament:read", "bar:tournament:write",
            "bar:score:read", "bar:score:write",
            "bar:asset:read", "bar:asset:write",
            "bar:wine:read", "bar:wine:write",
            "bar:table:write");

    private final SecurityFrameworkService security;
    private Map<Long,Set<Long>> adminShops = new HashMap<>();

    /** Existing Bar RBAC permission points the current user effectively has. */
    public List<String> currentBarPermissions() {
        if (SecurityFrameworkUtils.getLoginUserId() == null) return List.of();
        return BAR_PERMISSIONS.stream().filter(security::hasPermission).toList();
    }

    public void requireAnyBarPermission() {
        if (currentBarPermissions().isEmpty()) throw exception(FORBIDDEN);
    }

    public boolean isSuperAdmin() {
        return security.hasRole("super_admin");
    }

    /** Configured shop scope only; super_admin handling is done by the caller. */
    public Set<Long> currentAdminShops() {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        if (userId == null || adminShops == null) return Set.of();
        Set<Long> shopIds = adminShops.get(userId);
        return shopIds == null ? Set.of() : Set.copyOf(shopIds);
    }

    /** 全局权限校验（无门店维度，如调度配置） */
    public void require(String permission) {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        if (userId == null || !security.hasPermission(permission)) throw exception(FORBIDDEN);
    }

    public void requireGlobal(String permission) {
        require(permission);
        if (!security.hasRole("super_admin")) throw exception(FORBIDDEN);
    }

    public void require(String permission,Long shopId){
        Long userId=SecurityFrameworkUtils.getLoginUserId();
        if(userId==null || shopId==null || !security.hasPermission(permission)
                || (!security.hasRole("super_admin") && !adminShops.getOrDefault(userId,Set.of()).contains(shopId))) throw exception(FORBIDDEN);
    }
}
