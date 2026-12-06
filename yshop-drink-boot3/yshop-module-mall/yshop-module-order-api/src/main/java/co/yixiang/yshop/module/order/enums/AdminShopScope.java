package co.yixiang.yshop.module.order.enums;

/**
 * 管理端门店数据范围校验（方案二）。
 *
 * order-biz 面向本接口编程；bar 模块提供基于 yshop.bar.access.admin-shops 的实现，
 * 无实现时 fallback 仅放行超管。默认拒绝，防止误把全平台数据下放给店员。
 */
public interface AdminShopScope {

    /** 该登录账号是否被明确授权管理该门店。 */
    boolean canManageShop(Long userId, Long shopId);

    /** 是否超级管理员（直通全部门店）。 */
    boolean isSuperAdmin(Long userId);

    /** 该登录账号被授权的门店集合（用于缺省 shopId 时自动选定唯一门店）。 */
    java.util.Set<Long> allowedShops(Long userId);

    /**
     * Resolve an authorized bar shop id to the mall shop id used by order rows.
     * The fallback is identity for deployments where the admin shop id is already
     * the mall shop id. Bar integrations should override this with their mapping.
     */
    default Long resolveMallShopId(Long authorizedBarId) {
        return authorizedBarId;
    }

    /** Global order statistics are restricted to global administrators by default. */
    default boolean canReadGlobal(Long userId) {
        return isSuperAdmin(userId);
    }
}
