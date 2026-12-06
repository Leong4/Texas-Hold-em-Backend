package co.yixiang.yshop.module.member.api.user.dto;

import co.yixiang.yshop.framework.common.enums.CommonStatusEnum;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

/**
 * 用户信息 Response DTO
 *
 * @author yshop
 */
@Data
public class MemberUserRespDTO {

    /**
     * 用户ID
     */
    private Long id;
    /** 服务间授权核对使用，不向店员上下文返回。 */
    @JsonIgnore
    private Long tenantId;
    /**
     * 用户昵称
     */
    private String nickname;

    /**
     * 用户头像 URL（排行榜/店员端展示用；2026-11-16 起随会员资料回传）
     */
    private String avatar;
    /**
     * 帐号状态
     *
     * 枚举 {@link CommonStatusEnum}
     */
    private Integer status;

    /**
     * 手机
     */
    private String mobile;

}
