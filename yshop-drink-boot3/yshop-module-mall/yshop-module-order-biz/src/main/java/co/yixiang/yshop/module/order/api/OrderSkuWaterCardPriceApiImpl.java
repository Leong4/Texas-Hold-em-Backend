package co.yixiang.yshop.module.order.api;

import co.yixiang.yshop.module.product.dal.dataobject.storeproduct.StoreProductDO;
import co.yixiang.yshop.module.product.dal.dataobject.storeproductattrvalue.StoreProductAttrValueDO;
import co.yixiang.yshop.module.product.dal.mysql.storeproduct.StoreProductMapper;
import co.yixiang.yshop.module.product.service.storeproductattrvalue.StoreProductAttrValueService;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception;
import static co.yixiang.yshop.module.order.enums.ErrorCodeConstants.INVALID_PRODUCT;
import static co.yixiang.yshop.module.order.enums.ErrorCodeConstants.PARAM_ERROR;

/** Order-module implementation of the narrow per-SKU configuration bridge. */
@Service
public class OrderSkuWaterCardPriceApiImpl implements OrderSkuWaterCardPriceApi {

    @Resource
    private StoreProductAttrValueService skuService;
    @Resource
    private StoreProductMapper productMapper;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void update(Long mallShopId, Long skuId, Integer drinkCardPriceTenths) {
        if (mallShopId == null || mallShopId <= 0 || skuId == null || skuId <= 0
                || (drinkCardPriceTenths != null && drinkCardPriceTenths < 0)) {
            throw exception(PARAM_ERROR);
        }

        StoreProductAttrValueDO sku = skuService.getOne(Wrappers.<StoreProductAttrValueDO>lambdaQuery()
                .eq(StoreProductAttrValueDO::getId, skuId)
                .last("FOR UPDATE"));
        if (sku == null || sku.getProductId() == null) {
            throw exception(INVALID_PRODUCT);
        }
        StoreProductDO product = productMapper.selectOne(Wrappers.<StoreProductDO>lambdaQuery()
                .eq(StoreProductDO::getId, sku.getProductId())
                .last("FOR UPDATE"));
        if (product == null || product.getShopId() == null
                || mallShopId.longValue() != product.getShopId().longValue()) {
            throw exception(INVALID_PRODUCT);
        }

        boolean updated = skuService.update(Wrappers.<StoreProductAttrValueDO>lambdaUpdate()
                .eq(StoreProductAttrValueDO::getId, skuId)
                .eq(StoreProductAttrValueDO::getProductId, sku.getProductId())
                .set(StoreProductAttrValueDO::getDrinkCardPriceTenths, drinkCardPriceTenths));
        if (!updated) {
            throw exception(INVALID_PRODUCT);
        }
    }
}
