package co.yixiang.yshop.module.bar.dal.mysql;

import co.yixiang.yshop.framework.mybatis.core.mapper.BaseMapperX;
import co.yixiang.yshop.module.bar.dal.dataobject.BarRewardRuleDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface BarRewardRuleMapper extends BaseMapperX<BarRewardRuleDO> {

    /** 唯一键 uk_reward 含逻辑删行：reward-upsert 前按含删行查找，命中已删行走 restore 复位。 */
    @Select("SELECT * FROM bar_reward_rule WHERE shop_id=#{shopId} AND season_id=#{seasonId} " +
            "AND format_code=#{formatCode} AND `rank`=#{rank} AND asset_type=#{assetType} " +
            "AND asset_item_id=#{itemId} LIMIT 1")
    BarRewardRuleDO includingDeleted(@Param("shopId") Long shopId, @Param("seasonId") Long seasonId,
                                     @Param("formatCode") String formatCode, @Param("rank") Integer rank,
                                     @Param("assetType") String assetType, @Param("itemId") Long itemId);

    @Update("UPDATE bar_reward_rule SET asset_amount=#{amount}, status=#{status}, " +
            "deleted=0, update_time=CURRENT_TIMESTAMP WHERE id=#{id}")
    int restore(@Param("id") Long id, @Param("amount") Long amount, @Param("status") Integer status);
}
