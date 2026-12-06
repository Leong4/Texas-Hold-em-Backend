package co.yixiang.yshop.module.bar.dal.mysql;

import org.apache.ibatis.annotations.*;
import java.util.List;
import java.util.Map;

@Mapper
public interface BarShopMapper {
    @Select("SELECT id FROM bar_shop WHERE id=#{id} AND status=0 FOR UPDATE")
    Long lockActive(@Param("id") Long id);

    @Select("SELECT id FROM bar_shop WHERE id=#{id} AND status=0")
    Long findActive(@Param("id") Long id);

    @Select("SELECT id,name,status,mall_shop_id AS mallShopId FROM bar_shop WHERE status=0 ORDER BY id")
    List<Map<String,Object>> activeList();
}
