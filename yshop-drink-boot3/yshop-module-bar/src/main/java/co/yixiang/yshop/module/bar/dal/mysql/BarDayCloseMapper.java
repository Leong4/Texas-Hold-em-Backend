package co.yixiang.yshop.module.bar.dal.mysql;

import org.apache.ibatis.annotations.*;
import java.time.LocalDate;
import java.util.List;

/** Closing receipts exist even when nobody needs a penalty. */
@Mapper
public interface BarDayCloseMapper {
    @Select("SELECT season_id FROM bar_day_close WHERE shop_id=#{shopId} AND biz_date=#{date}")
    Long closedSeason(@Param("shopId") Long shopId,@Param("date") LocalDate date);
    @Select("SELECT COUNT(*) FROM bar_day_close WHERE shop_id=#{shopId} AND season_id=#{seasonId} AND biz_date>=#{date}")
    long closedFrom(@Param("shopId") Long shopId,@Param("seasonId") Long seasonId,@Param("date") LocalDate date);
    @Select("SELECT COUNT(*) FROM bar_day_close WHERE shop_id=#{shopId} AND season_id=#{seasonId} AND biz_date>=#{start} AND biz_date<#{end}")
    long countClosed(@Param("shopId") Long shopId,@Param("seasonId") Long seasonId,@Param("start") LocalDate start,@Param("end") LocalDate end);
    @Insert("INSERT INTO bar_day_close(shop_id,season_id,biz_date) VALUES(#{shopId},#{seasonId},#{date})")
    void close(@Param("shopId") Long shopId,@Param("seasonId") Long seasonId,@Param("date") LocalDate date);
    @Select("SELECT biz_date FROM bar_day_close WHERE shop_id=#{shopId} AND season_id=#{seasonId} ORDER BY biz_date")
    List<LocalDate> list(@Param("shopId") Long shopId,@Param("seasonId") Long seasonId);
}
