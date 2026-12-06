package co.yixiang.yshop.module.bar.dal.dataobject;

import co.yixiang.yshop.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 店内活动公告（2026-11-10 店主需求：工作台发布，小程序公告栏拉取展示）。
 */
@TableName("bar_notice")
@Data
@EqualsAndHashCode(callSuper = true)
public class BarNoticeDO extends BaseDO {

    @TableId
    private Long id;
    private Long shopId;
    /** 标题 */
    private String title;
    /** 眉题（如 POSTER / 本周活动） */
    private String kicker;
    /** 海报图 URL（infra 文件上传后的可访问地址） */
    private String img;
    /** 排序（大者在前） */
    private Integer sortNo;
    /** 0 上架 1 下架 */
    private Integer status;
}
