package co.yixiang.yshop.module.member.controller.app.user.vo;

import lombok.*;

/**
 * 用户信息 vo
 *
 * @author yshop
 */
@Data
@ToString(callSuper = true)
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AppUserNickVO {

    /**
     * 用户nickname
     */
    // 2026-11-16：资料改为分步保存（头像/昵称各自可单独提交），全部字段可选；
    // service 仅更新本次提交的非空字段，避免清空其它资料。
    private String nickname;
    /**
     * 用户birthday
     */
    // 2026-11-16：小程序侧先设置昵称/头像即可保存（微信已不随登录下发资料），
    // 生日与头像改为可选；service 仅更新非空字段。
    private String birthday;
    /**
     * avatar
     */
    private String avatar;
    /**
     * gender
     */
    private Integer gender;
    /**
     * mobile
     */
    private String mobile;




}
