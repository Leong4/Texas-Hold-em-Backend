package co.yixiang.yshop.module.order.dal.mysql.recharge;

import co.yixiang.yshop.module.order.dal.dataobject.recharge.RechargeOrderDO;
import co.yixiang.yshop.framework.mybatis.core.mapper.BaseMapperX;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface RechargeOrderMapper extends BaseMapperX<RechargeOrderDO> {

    @Select("SELECT * FROM yshop_recharge_order WHERE out_trade_no=#{outTradeNo} AND deleted=0 LIMIT 1 FOR UPDATE")
    RechargeOrderDO lockByOutTradeNo(@Param("outTradeNo") String outTradeNo);

    @Select("SELECT * FROM yshop_recharge_order WHERE id=#{id} AND uid=#{uid} AND deleted=0 LIMIT 1")
    RechargeOrderDO selectByIdAndUid(@Param("id") Long id, @Param("uid") Long uid);

    default RechargeOrderDO getByOutTradeNo(String outTradeNo) {
        return selectOne(new LambdaQueryWrapper<RechargeOrderDO>()
                .eq(RechargeOrderDO::getOutTradeNo, outTradeNo));
    }
}
