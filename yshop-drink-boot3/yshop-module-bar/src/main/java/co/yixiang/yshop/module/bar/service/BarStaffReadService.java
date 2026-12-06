package co.yixiang.yshop.module.bar.service;

import co.yixiang.yshop.framework.common.enums.UserTypeEnum;
import co.yixiang.yshop.framework.common.pojo.PageParam;
import co.yixiang.yshop.framework.common.pojo.PageResult;
import co.yixiang.yshop.framework.security.core.util.SecurityFrameworkUtils;
import co.yixiang.yshop.module.member.api.user.MemberUserApi;
import co.yixiang.yshop.module.order.api.StaffOrderReadApi;
import co.yixiang.yshop.module.product.api.product.StaffInventoryReadApi;
import co.yixiang.yshop.module.system.api.permission.PermissionApi;
import co.yixiang.yshop.module.system.api.user.AdminUserApi;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static co.yixiang.yshop.framework.common.exception.enums.GlobalErrorCodeConstants.BAD_REQUEST;
import static co.yixiang.yshop.framework.common.exception.enums.GlobalErrorCodeConstants.FORBIDDEN;
import static co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception;

/** MEMBER session -> explicit server binding -> current RBAC -> explicit active shop scope. */
@Service
@RequiredArgsConstructor
public class BarStaffReadService {
    public static final String ORDERS_READ = "ORDERS_READ";
    public static final String INVENTORY_READ = "INVENTORY_READ";
    private final BarStaffProperties properties;
    private final BarAccess access;
    private final BarShopService shops;
    private final MemberUserApi members;
    private final AdminUserApi admins;
    private final PermissionApi permissions;
    private final StaffOrderReadApi orders;
    private final StaffInventoryReadApi inventory;

    public record Shop(Long id, String name) {}
    public record Context(boolean staff, List<Shop> shops, List<String> capabilities) {}
    private record Scope(List<Shop> shops, List<String> capabilities, Map<Long, Long> mallShops) {
        Context context() { return new Context(!shops.isEmpty() && !capabilities.isEmpty(), shops, capabilities); }
    }

    public Context context() { return scope().context(); }

    public PageResult<StaffOrderReadApi.Row> orders(Long shopId, PageParam page) {
        Long mallShopId = requireShop(shopId, ORDERS_READ);
        validatePage(page);
        return orders.page(mallShopId, page);
    }

    public PageResult<StaffInventoryReadApi.Row> inventory(Long shopId, PageParam page) {
        Long mallShopId = requireShop(shopId, INVENTORY_READ);
        validatePage(page);
        return inventory.page(mallShopId, page);
    }

    private Long requireShop(Long shopId, String capability) {
        Scope scope = scope(); // Never reuse a previous request's grant after role/account revocation.
        if (shopId == null || shopId <= 0 || !scope.capabilities.contains(capability)
                || !scope.mallShops.containsKey(shopId)) throw exception(FORBIDDEN);
        return scope.mallShops.get(shopId);
    }

    private Scope scope() {
        var user = SecurityFrameworkUtils.getLoginUser();
        if (user == null || !UserTypeEnum.MEMBER.getValue().equals(user.getUserType())
                || user.getId() == null || user.getId() <= 0 || user.getTenantId() == null
                || user.getTenantId() <= 0 || !properties.isEnabled() || properties.getBindings() == null) return empty();
        var binding = properties.getBindings().get(user.getId());
        if (binding == null || binding.getAdminUserId() == null || binding.getAdminUserId() <= 0
                || !Objects.equals(user.getTenantId(), binding.getTenantId())) return empty();
        var member = members.getUser(user.getId());
        if (member == null || !Objects.equals(member.getId(), user.getId())
                || !Objects.equals(member.getTenantId(), user.getTenantId())
                || !Integer.valueOf(0).equals(member.getStatus())) return empty();
        var admin = admins.getUser(binding.getAdminUserId());
        if (admin == null || !Objects.equals(admin.getId(), binding.getAdminUserId())
                || !Objects.equals(admin.getTenantId(), user.getTenantId())
                || !Integer.valueOf(0).equals(admin.getStatus())) return empty();
        var assigned = access.getAdminShops() == null ? null : access.getAdminShops().get(binding.getAdminUserId());
        if (assigned == null || assigned.isEmpty()) return empty(); // No super-admin all-shops bypass.

        List<String> capabilities = new ArrayList<>();
        if (permissions.hasAnyPermissions(binding.getAdminUserId(), "order:store-order:query")) capabilities.add(ORDERS_READ);
        if (permissions.hasAnyPermissions(binding.getAdminUserId(), "shop:store-product:query")) capabilities.add(INVENTORY_READ);
        if (capabilities.isEmpty()) return empty();

        var active = shops.shops();
        if (active == null) return empty();
        Map<Long, Integer> barCounts = new HashMap<>();
        Map<Long, Integer> mallCounts = new HashMap<>();
        for (var row : active) {
            if (row == null) continue;
            Long bar = positiveId(row.get("id")), mall = positiveId(row.get("mallShopId"));
            if (bar != null) barCounts.merge(bar, 1, Integer::sum);
            if (mall != null) mallCounts.merge(mall, 1, Integer::sum);
        }
        Map<Long, Long> mapped = new HashMap<>();
        List<Shop> visible = new ArrayList<>();
        for (var row : active) {
            if (row == null) continue;
            Long bar = positiveId(row.get("id")), mall = positiveId(row.get("mallShopId"));
            if (bar == null || mall == null || !assigned.contains(bar)
                    || barCounts.get(bar) != 1 || mallCounts.get(mall) != 1) continue;
            String name = row.get("name") instanceof String value && !value.isBlank() ? value : "门店";
            visible.add(new Shop(bar, name));
            mapped.put(bar, mall);
        }
        if (visible.isEmpty()) return empty();
        return new Scope(List.copyOf(visible), List.copyOf(capabilities), Map.copyOf(mapped));
    }

    private static Long positiveId(Object raw) {
        if (!(raw instanceof Number value)) return null;
        try {
            long id = new java.math.BigDecimal(value.toString()).longValueExact();
            return id > 0 ? id : null;
        } catch (NumberFormatException | ArithmeticException ignored) { return null; }
    }

    private static Scope empty() { return new Scope(List.of(), List.of(), Map.of()); }

    private static void validatePage(PageParam page) {
        if (page == null || page.getPageNo() == null || page.getPageNo() < 1
                || page.getPageSize() == null || page.getPageSize() < 1 || page.getPageSize() > 50) throw exception(BAD_REQUEST);
    }
}
