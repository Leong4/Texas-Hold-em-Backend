package co.yixiang.yshop.module.bar.dal.mysql;

import co.yixiang.yshop.framework.mybatis.core.mapper.BaseMapperX;
import co.yixiang.yshop.module.bar.dal.dataobject.BarSkuGrantDO;
import org.apache.ibatis.annotations.*;

@Mapper
public interface BarSkuGrantMapper extends BaseMapperX<BarSkuGrantDO> {
    @Select("SELECT * FROM bar_sku_grant WHERE shop_id=#{shopId} AND product_id=#{productId} " +
            "AND asset_type=#{type} AND item_id=#{itemId} LIMIT 1")
    BarSkuGrantDO includingDeleted(@Param("shopId") Long shopId, @Param("productId") Long productId,
                                   @Param("type") String type, @Param("itemId") Long itemId);

    @Update("UPDATE bar_sku_grant SET qty=#{qty},deleted=0,update_time=CURRENT_TIMESTAMP WHERE id=#{id}")
    int restore(@Param("id") Long id, @Param("qty") Long qty);
}
