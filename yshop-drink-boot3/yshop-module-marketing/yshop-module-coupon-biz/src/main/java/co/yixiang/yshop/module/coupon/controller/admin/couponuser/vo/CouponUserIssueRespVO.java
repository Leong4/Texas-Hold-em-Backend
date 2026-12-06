package co.yixiang.yshop.module.coupon.controller.admin.couponuser.vo;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "管理后台 - 优惠券发放结果")
public record CouponUserIssueRespVO(
        @Schema(description = "会员优惠券记录编号") Integer id,
        @Schema(description = "是否为同一请求的既有发放") boolean alreadyReceived) {
}
