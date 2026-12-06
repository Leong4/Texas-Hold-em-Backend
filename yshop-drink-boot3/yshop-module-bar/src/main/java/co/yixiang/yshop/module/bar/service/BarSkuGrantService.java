package co.yixiang.yshop.module.bar.service;

import co.yixiang.yshop.module.bar.dal.dataobject.BarSkuGrantDO;
import co.yixiang.yshop.module.bar.dal.mysql.BarOrderQueryMapper;
import co.yixiang.yshop.module.bar.dal.mysql.BarSkuGrantMapper;
import co.yixiang.yshop.module.bar.enums.BarAssetType;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import java.util.List;
import static co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.INVALID_ARGUMENT;

@Service
@RequiredArgsConstructor
public class BarSkuGrantService {
    private final BarSkuGrantMapper mapper;
    private final BarOrderQueryMapper orders;
    private final BarShopService shops;
    private final BarAssetService assets;

    @Transactional(readOnly = true)
    public List<BarSkuGrantDO> list(Long shopId, Long productId) {
        shops.requireShop(shopId);
        if (productId != null && orders.productExists(shopId, productId) != 1) {
            throw exception(INVALID_ARGUMENT);
        }
        return mapper.selectList(new LambdaQueryWrapper<BarSkuGrantDO>()
                .eq(BarSkuGrantDO::getShopId, shopId)
                .eq(productId != null, BarSkuGrantDO::getProductId, productId)
                .orderByAsc(BarSkuGrantDO::getId));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Long upsert(Long shopId, Long productId, BarAssetType type, Long itemId, long qty) {
        shops.lockShop(shopId);
        if (productId == null || orders.productExists(shopId, productId) != 1) throw exception(INVALID_ARGUMENT);
        long normalizedItem = assets.validateGrant(shopId, type, itemId, qty);
        BarSkuGrantDO row = mapper.includingDeleted(shopId, productId, type.name(), normalizedItem);
        if (row != null) {
            mapper.restore(row.getId(), qty);
            return row.getId();
        }
        row = new BarSkuGrantDO();
        row.setShopId(shopId); row.setProductId(productId); row.setAssetType(type.name());
        row.setItemId(normalizedItem); row.setQty(qty);
        mapper.insert(row);
        return row.getId();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void delete(Long id, Long shopId) {
        shops.lockShop(shopId);
        BarSkuGrantDO row = mapper.selectById(id);
        if (row == null || !shopId.equals(row.getShopId())) throw exception(INVALID_ARGUMENT);
        mapper.deleteById(id);
    }
}
