package co.yixiang.yshop.module.bar.dal.mysql;

import co.yixiang.yshop.framework.mybatis.core.mapper.BaseMapperX;
import co.yixiang.yshop.module.bar.dal.dataobject.BarTableDO;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface BarTableMapper extends BaseMapperX<BarTableDO> {
}
