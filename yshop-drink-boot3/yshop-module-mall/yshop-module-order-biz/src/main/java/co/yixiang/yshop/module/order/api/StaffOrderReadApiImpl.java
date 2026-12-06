package co.yixiang.yshop.module.order.api;

import co.yixiang.yshop.framework.common.enums.ShopCommonEnum;
import co.yixiang.yshop.framework.common.pojo.PageParam;
import co.yixiang.yshop.framework.common.pojo.PageResult;
import co.yixiang.yshop.module.order.dal.dataobject.storeorder.StoreOrderDO;
import co.yixiang.yshop.module.order.dal.mysql.storeorder.StoreOrderMapper;
import co.yixiang.yshop.module.order.enums.StoreOrderStatusCode;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;

/** Read-only staff order projection. Caller owns staff identity and shop authorization. */
@Service
public class StaffOrderReadApiImpl implements StaffOrderReadApi {

    private static final int MAX_PAGE_SIZE = 50;
    private static final String CASH = "CASH";

    @Resource
    private StoreOrderMapper storeOrderMapper;

    @Override
    public PageResult<Row> page(Long mallShopId, PageParam page) {
        validate(mallShopId, page);

        LambdaQueryWrapper<StoreOrderDO> query = new LambdaQueryWrapper<StoreOrderDO>()
                .select(StoreOrderDO::getId, StoreOrderDO::getShopId, StoreOrderDO::getDeleted,
                        StoreOrderDO::getIsSystemDel, StoreOrderDO::getOrderId, StoreOrderDO::getCreateTime,
                        StoreOrderDO::getPaid, StoreOrderDO::getStatus, StoreOrderDO::getRefundStatus,
                        StoreOrderDO::getTotalNum, StoreOrderDO::getPayAsset, StoreOrderDO::getPayPrice,
                        StoreOrderDO::getDrinkCardTenthsPayable)
                .eq(StoreOrderDO::getShopId, mallShopId)
                // BaseDO logical deletion represents customer deletion; this explicit condition
                // keeps the staff scope clear even when the query is reviewed without MyBatis.
                .eq(StoreOrderDO::getDeleted, false)
                // Admin soft deletion is separate from BaseDO.deleted.
                .ne(StoreOrderDO::getIsSystemDel, ShopCommonEnum.DELETE_1.getValue())
                .orderByDesc(StoreOrderDO::getId);

        PageResult<StoreOrderDO> source = storeOrderMapper.selectPage(page, query);
        if (source == null || source.getList() == null || source.getTotal() == null) {
            throw new IllegalStateException("Order read returned an incomplete page");
        }
        List<Row> rows = source.getList().stream().map(order -> toRow(order, mallShopId)).toList();
        return new PageResult<>(rows, source.getTotal());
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

    private static Row toRow(StoreOrderDO order, Long mallShopId) {
        if (order == null || !mallShopId.equals(order.getShopId())
                || !Boolean.FALSE.equals(order.getDeleted())
                || order.getIsSystemDel() == null
                || ShopCommonEnum.DELETE_1.getValue().equals(order.getIsSystemDel())) {
            throw new IllegalStateException("Order read returned an invalid or out-of-scope row");
        }
        return new Row(
                order.getOrderId(),
                order.getCreateTime(),
                StoreOrderStatusCode.codeOf(order.getPaid(), order.getStatus(),
                        order.getRefundStatus(), order.getIsSystemDel()).name(),
                order.getTotalNum(),
                order.getPayAsset() == null ? CASH : order.getPayAsset(),
                toFen(order.getPayPrice()),
                order.getDrinkCardTenthsPayable());
    }

    private static long toFen(BigDecimal payPrice) {
        if (payPrice == null || payPrice.signum() < 0) {
            throw new IllegalStateException("Order payPrice is missing or negative");
        }
        try {
            return payPrice.movePointRight(2).longValueExact();
        } catch (ArithmeticException ex) {
            throw new IllegalStateException("Order payPrice is not an exact amount in fen", ex);
        }
    }
}
