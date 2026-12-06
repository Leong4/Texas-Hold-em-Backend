package co.yixiang.yshop.module.bar.service;

import co.yixiang.yshop.module.bar.dal.mysql.BarShopMapper;
import co.yixiang.yshop.module.member.api.user.MemberUserApi;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.util.List;
import java.util.Map;
import static co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.*;

@Service
@RequiredArgsConstructor
public class BarShopService {
    private final BarShopMapper mapper;
    private final MemberUserApi members;

    /** ponytail: one database mutex per shop; use ordered per-member locks if write throughput requires it. */
    public void lockShop(Long shopId) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("bar shop lock requires an active transaction");
        }
        if (shopId == null || mapper.lockActive(shopId) == null) throw exception(SHOP_NOT_FOUND);
    }

    public void requireShop(Long shopId) {
        if (shopId == null || mapper.findActive(shopId) == null) throw exception(SHOP_NOT_FOUND);
    }

    public void requireMember(Long userId) {
        var member = userId == null ? null : members.getUser(userId);
        if (member == null || member.getStatus() == null || member.getStatus() != 0) throw exception(MEMBER_NOT_FOUND);
    }

    public List<Map<String,Object>> shops() { return mapper.activeList(); }
}
