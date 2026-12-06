package co.yixiang.yshop.module.order.dal.mysql.ordercreaterequest;

import co.yixiang.yshop.framework.mybatis.core.mapper.BaseMapperX;
import co.yixiang.yshop.module.order.dal.dataobject.ordercreaterequest.AppOrderCreateRequestDO;
import org.apache.ibatis.annotations.Mapper;

/** Mapper for permanent order-creation idempotency records. */
@Mapper
public interface AppOrderCreateRequestMapper extends BaseMapperX<AppOrderCreateRequestDO> {
}
