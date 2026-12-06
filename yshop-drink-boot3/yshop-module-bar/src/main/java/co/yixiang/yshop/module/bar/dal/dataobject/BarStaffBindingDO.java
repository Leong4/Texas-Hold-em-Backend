package co.yixiang.yshop.module.bar.dal.dataobject;

import co.yixiang.yshop.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 门店员工绑定（会员 ↔ 员工账号，替代配置文件）
 */
@TableName("bar_staff_binding")
@Data
@EqualsAndHashCode(callSuper = true)
public class BarStaffBindingDO extends BaseDO {

    @TableId
    private Long id;
    private Long shopId;
    /** 会员编号（yshop_user.id，小程序登录主体） */
    private Long userId;
    /** 员工账号编号（system_users.id，RBAC 权限载体） */
    private Long adminUserId;
    /** 角色 DEALER 工作人员 / STAFF 店员（预留） */
    private String roleType;
    /** 0 启用 1 停用（停用即校验失效） */
    private Integer status;
}
