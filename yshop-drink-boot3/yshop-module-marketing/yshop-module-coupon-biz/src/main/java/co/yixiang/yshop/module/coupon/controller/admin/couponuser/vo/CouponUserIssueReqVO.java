package co.yixiang.yshop.module.coupon.controller.admin.couponuser.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

@Data
@Schema(description = "管理后台 - 向单个会员发放优惠券")
public class CouponUserIssueReqVO {

    @NotNull
    @Positive
    @Max(Integer.MAX_VALUE)
    @Schema(description = "优惠券模板编号", requiredMode = Schema.RequiredMode.REQUIRED)
    private Long couponId;

    @NotNull
    @Positive
    @Max(Integer.MAX_VALUE)
    @Schema(description = "会员编号", requiredMode = Schema.RequiredMode.REQUIRED)
    private Long userId;

    @NotNull
    @Positive
    @Schema(description = "唯一授权映射后的商城门店编号", requiredMode = Schema.RequiredMode.REQUIRED)
    private Long mallShopId;
}
