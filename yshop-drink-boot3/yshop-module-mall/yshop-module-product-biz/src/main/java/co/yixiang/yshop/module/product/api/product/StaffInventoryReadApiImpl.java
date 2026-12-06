package co.yixiang.yshop.module.product.api.product;

import co.yixiang.yshop.framework.common.pojo.PageParam;
import co.yixiang.yshop.framework.common.pojo.PageResult;
import co.yixiang.yshop.module.product.dal.dataobject.storeproduct.StoreProductDO;
import co.yixiang.yshop.module.product.dal.dataobject.storeproductattrvalue.StoreProductAttrValueDO;
import co.yixiang.yshop.module.product.dal.mysql.storeproduct.StoreProductMapper;
import co.yixiang.yshop.module.product.dal.mysql.storeproductattrvalue.StoreProductAttrValueMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Read-only staff inventory projection over real product and SKU rows. */
@Service
public class StaffInventoryReadApiImpl implements StaffInventoryReadApi {

    private static final int MAX_PAGE_SIZE = 50;

    @Resource
    private StoreProductMapper storeProductMapper;
    @Resource
    private StoreProductAttrValueMapper storeProductAttrValueMapper;

    @Override
    public PageResult<Row> page(Long mallShopId, PageParam page) {
        validate(mallShopId, page);

        LambdaQueryWrapper<StoreProductAttrValueDO> skuQuery = new LambdaQueryWrapper<StoreProductAttrValueDO>()
                .select(StoreProductAttrValueDO::getId, StoreProductAttrValueDO::getProductId,
                        StoreProductAttrValueDO::getSku, StoreProductAttrValueDO::getStock,
                        StoreProductAttrValueDO::getDrinkCardPriceTenths)
                // mallShopId has been validated as a positive Long, so this numeric literal cannot
                // carry SQL syntax. The subquery keeps the SKU count and page bounded in the DB.
                .inSql(StoreProductAttrValueDO::getProductId, productIdsInShopSql(mallShopId))
                .orderByDesc(StoreProductAttrValueDO::getId);
        PageResult<StoreProductAttrValueDO> source = storeProductAttrValueMapper.selectPage(page, skuQuery);
        if (source == null || source.getList() == null || source.getTotal() == null) {
            throw new IllegalStateException("SKU read returned an incomplete page");
        }
        if (source.getList().isEmpty()) {
            return new PageResult<>(List.of(), source.getTotal());
        }

        Set<Long> productIds = new LinkedHashSet<>();
        for (StoreProductAttrValueDO sku : source.getList()) {
            if (sku == null || sku.getId() == null || sku.getId() <= 0 || sku.getProductId() == null) {
                throw new IllegalStateException("SKU read returned an invalid row");
            }
            productIds.add(sku.getProductId());
        }
        List<StoreProductDO> products = storeProductMapper.selectList(new LambdaQueryWrapper<StoreProductDO>()
                .select(StoreProductDO::getId, StoreProductDO::getShopId, StoreProductDO::getDeleted,
                        StoreProductDO::getStoreName, StoreProductDO::getIsShow)
                .in(StoreProductDO::getId, productIds)
                .eq(StoreProductDO::getShopId, mallShopId)
                // Product DO inherits BaseDO's logical-delete flag.
                .eq(StoreProductDO::getDeleted, false));
        if (products == null) {
            throw new IllegalStateException("Product read returned no result list");
        }
        Map<Long, StoreProductDO> productById = new HashMap<>();
        for (StoreProductDO product : products) {
            if (product == null || product.getId() == null || product.getId() <= 0
                    || product.getShopId() == null || product.getShopId().longValue() != mallShopId
                    || !Boolean.FALSE.equals(product.getDeleted())) {
                throw new IllegalStateException("Product read returned an invalid or out-of-scope product");
            }
            productById.put(product.getId(), product);
        }
        if (productById.size() != productIds.size() || !productById.keySet().containsAll(productIds)) {
            throw new IllegalStateException("SKU read returned a product outside the authorized shop");
        }
        List<Row> rows = source.getList().stream().map(sku -> toRow(sku, productById)).toList();
        return new PageResult<>(rows, source.getTotal());
    }

    private static String productIdsInShopSql(Long mallShopId) {
        return "SELECT id FROM yshop_store_product WHERE shop_id = " + mallShopId + " AND deleted = 0";
    }

    private static void validate(Long mallShopId, PageParam page) {
        if (mallShopId == null || mallShopId <= 0) {
            throw new IllegalArgumentException("mallShopId must be positive");
        }
        if (page == null || page.getPageNo() == null || page.getPageNo() < 1) {
            throw new IllegalArgumentException("pageNo must be at least 1");
        }
        if (page.getPageSize() == null || page.getPageSize() < 1 || page.getPageSize() > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("pageSize must be between 1 and 50");
        }
    }

    private static Row toRow(StoreProductAttrValueDO sku, Map<Long, StoreProductDO> productById) {
        if (sku == null || sku.getId() == null || sku.getId() <= 0 || sku.getProductId() == null) {
            throw new IllegalStateException("SKU read returned an invalid row");
        }
        StoreProductDO product = productById.get(sku.getProductId());
        if (product == null) {
            throw new IllegalStateException("SKU read returned a product outside the authorized shop");
        }
        if (product.getStoreName() == null || product.getStoreName().isBlank()
                || product.getIsShow() == null
                || sku.getSku() == null || sku.getSku().isBlank()
                || sku.getStock() == null || sku.getStock() < 0
                || (sku.getDrinkCardPriceTenths() != null && sku.getDrinkCardPriceTenths() < 0)) {
            throw new IllegalStateException("Product or SKU read returned incomplete inventory data");
        }
        return new Row(product.getId(), sku.getId(), product.getStoreName(), sku.getSku(),
                sku.getStock(), product.getIsShow(), sku.getDrinkCardPriceTenths());
    }
}
