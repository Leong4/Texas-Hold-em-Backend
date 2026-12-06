package co.yixiang.yshop.module.product.dal.mysql.storeproduct;

import java.util.*;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.convert.Convert;
import co.yixiang.yshop.framework.common.enums.ShopCommonEnum;
import co.yixiang.yshop.framework.common.pojo.PageResult;
import co.yixiang.yshop.framework.mybatis.core.query.LambdaQueryWrapperX;
import co.yixiang.yshop.framework.mybatis.core.mapper.BaseMapperX;
import co.yixiang.yshop.framework.security.core.util.SecurityFrameworkUtils;
import co.yixiang.yshop.module.product.dal.dataobject.storeproduct.StoreProductDO;
import co.yixiang.yshop.module.product.enums.product.DefaultEnum;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.apache.ibatis.annotations.Mapper;
import co.yixiang.yshop.module.product.controller.admin.storeproduct.vo.*;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

/**
 * 商品 Mapper
 *
 * @author yshop
 */
@Mapper
public interface StoreProductMapper extends BaseMapperX<StoreProductDO> {

    default PageResult<StoreProductDO> selectPage(StoreProductPageReqVO reqVO) {
        LambdaQueryWrapperX<StoreProductDO> wrapper = new LambdaQueryWrapperX<>();

        Long shopId = SecurityFrameworkUtils.getLoginUser().getShopId();
        if(shopId > 0) {
            wrapper.eq(StoreProductDO::getShopId,shopId);
        }

        wrapper.likeIfPresent(StoreProductDO::getStoreName, reqVO.getStoreName())
                .likeIfPresent(StoreProductDO::getShopName, reqVO.getShopName())
                .eqIfPresent(StoreProductDO::getIsPostage, reqVO.getIsPostage())
                .eqIfPresent(StoreProductDO::getCateId,reqVO.getCateId())
                .orderByDesc(StoreProductDO::getId);

        // 2026-11-12 修复（v2）：原始写法 Convert.toInt(null)=null 直接拼 eq 导致恒空（只查下架）；
        // 首版修复 Convert.toInt(null).intValue() 又引入 NPE。最终口径：仅当显式传入合法数值时才过滤。
        String isShowFilter = reqVO.getIsShow();
        if (isShowFilter != null && !isShowFilter.isBlank()
                && Convert.toInt(isShowFilter, 0) != null && Convert.toInt(isShowFilter, 0) > 0) {
            wrapper.eq(StoreProductDO::getIsShow, isShowFilter);
        }
        if(DefaultEnum.DEFAULT_0.getValue().equals(Convert.toInt(reqVO.getStock()))){
            wrapper.eq(StoreProductDO::getStock,DefaultEnum.DEFAULT_0.getValue());
        }
//
//        if(CollUtil.isNotEmpty(reqVO.getCatIds())){
//            wrapper.in(StoreProductDO::getCateId,reqVO.getCatIds());
//        }

        return selectPage(reqVO, wrapper);

    }

    default List<StoreProductDO> selectList(StoreProductExportReqVO reqVO) {
        return selectList(new LambdaQueryWrapperX<StoreProductDO>()
                .likeIfPresent(StoreProductDO::getStoreName, reqVO.getStoreName())
                .eqIfPresent(StoreProductDO::getIsPostage, reqVO.getIsPostage())
                .orderByDesc(StoreProductDO::getId));
    }

    @Update("update yshop_store_product set is_show = #{status} where id = #{id}")
    void updateOnsale(@Param("status") Integer status, @Param("id") Long id);


    /**
     * 正常商品库存 加库存 减销量
     * @param num
     * @param productId
     * @return
     */
    @Update("update yshop_store_product set stock=stock+#{num}, sales=sales-#{num}" +
            " where id=#{productId}")
    int incStockDecSales(@Param("num") Integer num,@Param("productId") Long productId);

    /**
     * 正常商品库存 减库存 加销量
     * @param num
     * @param productId
     * @return
     */
    @Update("update yshop_store_product set stock=stock-#{num}, sales=sales+#{num}" +
            " where id=#{productId} and stock >= #{num}")
    int decStockIncSales(@Param("num") Integer num,@Param("productId") Long productId);

    /**
     * 不限库存（stock 为 NULL）的商品：不扣库存，仅累计销量（内测 #010 库存语义）
     */
    @Update("update yshop_store_product set sales=sales+#{num}" +
            " where id=#{productId}")
    int incSalesOnly(@Param("num") Integer num,@Param("productId") Long productId);

}
