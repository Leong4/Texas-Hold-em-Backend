package co.yixiang.yshop.module.bar.dal.mysql;

import co.yixiang.yshop.framework.mybatis.core.mapper.BaseMapperX;
import co.yixiang.yshop.module.bar.dal.dataobject.BarSeatDO;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface BarSeatMapper extends BaseMapperX<BarSeatDO> {

    /**
     * 按 id 物理删除（绕过 @TableLogic 软删）：用于桌台座位收缩。
     * 不能走软删——bar_seat 唯一键 uk_table_seat(table_id, seat_no) 不含 deleted 位，
     * 软删残留行会阻断同号座位重新插入。
     */
    @Delete("DELETE FROM bar_seat WHERE id = #{id}")
    int physicalDeleteById(@Param("id") Long id);

    /**
     * 物理清除指定桌台的软删残留行（deleted=1），防御历史脏数据。
     * 残留行被 @TableLogic 过滤，业务上不可见也不可占用，物理删除无风险。
     */
    @Delete("DELETE FROM bar_seat WHERE table_id = #{tableId} AND deleted = 1")
    int physicalDeleteSoftDeletedByTableId(@Param("tableId") Long tableId);

    /** Read all physical seat numbers, including soft-deleted legacy rows, before any table resize. */
    @Select("SELECT COUNT(*) FROM bar_seat WHERE table_id = #{tableId} AND seat_no > #{maxSeatNo}")
    int countPhysicalRowsAbove(@Param("tableId") Long tableId, @Param("maxSeatNo") int maxSeatNo);
}
