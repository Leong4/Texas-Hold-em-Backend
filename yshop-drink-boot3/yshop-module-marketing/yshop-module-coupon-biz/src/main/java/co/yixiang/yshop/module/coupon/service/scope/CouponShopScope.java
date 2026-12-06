package co.yixiang.yshop.module.coupon.service.scope;

import co.yixiang.yshop.framework.common.enums.UserTypeEnum;
import co.yixiang.yshop.framework.common.exception.ServiceException;
import co.yixiang.yshop.framework.common.exception.enums.GlobalErrorCodeConstants;
import co.yixiang.yshop.framework.security.core.LoginUser;
import co.yixiang.yshop.framework.security.core.util.SecurityFrameworkUtils;
import co.yixiang.yshop.module.order.enums.AdminShopScope;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception;

/**
 * Resolves coupon operations through the same explicit bar-to-mall shop grant used by orders.
 * An empty scope, a super-admin role without an explicit shop mapping, or an identity fallback
 * with no configured shops never grants access.
 */
@Component
public class CouponShopScope {

    private final List<AdminShopScope> scopes;

    public CouponShopScope(List<AdminShopScope> scopes) {
        this.scopes = scopes == null ? List.of() : List.copyOf(scopes);
    }

    public Long requireAuthorizedMallShop(Long requestedMallShopId) {
        requirePositive(requestedMallShopId);
        LoginUser user = requireAdmin();
        List<Mapping> matches = mappings(user.getId()).stream()
                .filter(mapping -> mapping.mallShopId().equals(requestedMallShopId))
                .toList();
        if (matches.size() != 1) throw forbidden();
        return requestedMallShopId;
    }

    /** Resolves only when the current account has exactly one usable store mapping. */
    public Long requireSoleAuthorizedMallShop() {
        LoginUser user = requireAdmin();
        List<Mapping> mappings = mappings(user.getId());
        if (mappings.size() != 1) throw forbidden();
        return mappings.get(0).mallShopId();
    }

    public boolean templateAppliesTo(String templateShopIds, Long mallShopId, boolean allowCommon) {
        if (templateShopIds == null || mallShopId == null || mallShopId <= 0
                || !templateShopIds.equals(templateShopIds.trim())) return false;
        if ("0".equals(templateShopIds)) return allowCommon;
        String[] tokens = templateShopIds.split(",", -1);
        Set<Long> ids = new LinkedHashSet<>();
        for (String token : tokens) {
            if (!token.matches("[1-9][0-9]*")) return false;
            try {
                long parsed = Long.parseLong(token);
                if (!Long.toString(parsed).equals(token) || !ids.add(parsed)) return false;
            } catch (NumberFormatException ignored) {
                return false;
            }
        }
        return ids.contains(mallShopId);
    }

    public boolean isDedicatedToShop(String templateShopId, Long mallShopId) {
        return mallShopId != null && mallShopId > 0
                && Long.toString(mallShopId).equals(templateShopId);
    }

    public Long parseDedicatedShopId(String shopId) {
        if (shopId == null || !shopId.matches("[1-9][0-9]*")) throw forbidden();
        try {
            long value = Long.parseLong(shopId);
            if (value <= 0 || !Long.toString(value).equals(shopId)) throw forbidden();
            return value;
        } catch (NumberFormatException ignored) {
            throw forbidden();
        }
    }

    public void requireAdminContext() {
        requireAdmin();
    }

    private List<Mapping> mappings(Long userId) {
        List<Mapping> result = new ArrayList<>();
        for (AdminShopScope scope : scopes) {
            if (scope == null) continue;
            Set<Long> allowed;
            try {
                allowed = scope.allowedShops(userId);
            } catch (RuntimeException failure) {
                throw forbidden(String.valueOf(failure.getMessage()));
            }
            if (allowed == null) throw forbidden("门店授权集合为空(null)");
            if (allowed.isEmpty()) continue;
            for (Long barShopId : allowed) {
                if (barShopId == null || barShopId <= 0) throw forbidden("非法 bar 门店 id=" + barShopId);
                try {
                    if (!scope.canManageShop(userId, barShopId))
                        throw forbidden("当前账号不可管理 bar 门店 " + barShopId + "（请核对 yshop.bar.access.admin-shops 与登录账号一致性）");
                    Long mallShopId = scope.resolveMallShopId(barShopId);
                    if (mallShopId == null || mallShopId <= 0) throw forbidden("bar 门店 " + barShopId + " 无有效 mall_shop_id 映射");
                    Mapping mapping = new Mapping(barShopId, mallShopId);
                    if (!result.contains(mapping)) result.add(mapping);
                } catch (RuntimeException failure) {
                    // One broken explicit grant invalidates the whole scope instead of shrinking it.
                    throw forbidden(String.valueOf(failure.getMessage()));
                }
            }
        }
        return result;
    }

    private LoginUser requireAdmin() {
        LoginUser user = SecurityFrameworkUtils.getLoginUser();
        if (user == null) throw new ServiceException(403, "操作权限不足：登录态缺失（token 未携带或已过期）");
        if (user.getId() == null || user.getId() <= 0) throw new ServiceException(403, "操作权限不足：管理员身份缺失 uid=" + user.getId());
        if (user.getTenantId() == null || user.getTenantId() <= 0)
            throw new ServiceException(403, "操作权限不足：租户上下文缺失 uid=" + user.getId()
                    + "（请求头 tenant-id 与登录 token 租户不一致时会出现）");
        if (!UserTypeEnum.ADMIN.getValue().equals(user.getUserType()))
            throw new ServiceException(403, "操作权限不足：用户类型非管理员 userType=" + user.getUserType());
        return user;
    }

    private static void requirePositive(Long id) {
        if (id == null || id <= 0) throw forbidden();
    }

    private static RuntimeException forbidden() {
        return exception(GlobalErrorCodeConstants.FORBIDDEN);
    }

    /** 带原因的权限拒绝（403；用于门店映射链路的具体失败点，便于管理员定位配置缺口）。 */
    private static RuntimeException forbidden(String reason) {
        return new ServiceException(403, "操作权限不足：门店映射失败 - " + reason);
    }

    private record Mapping(Long barShopId, Long mallShopId) {}
}
