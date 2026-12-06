package co.yixiang.yshop.module.order.controller.admin.storeorder.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.ToString;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

@Schema(description = "管理后台 - 订单退款申请（全额/部分）Request VO")
@Data
@ToString(callSuper = true)
public class StoreOrderRefundApplyVO {

    @Schema(description = "订单ID", requiredMode = Schema.RequiredMode.REQUIRED, example = "31716")
    @NotNull(message = "订单ID不能为空")
    private Long id;

    @Schema(description = "本次退款金额（分，全链路分运算；可退余额以预览接口为准）", requiredMode = Schema.RequiredMode.REQUIRED, example = "1000")
    @NotNull(message = "退款金额不能为空")
    @Positive(message = "退款金额必须大于 0")
    private Long refundAmountFen;

    @Schema(description = "退款原因（必填）", requiredMode = Schema.RequiredMode.REQUIRED, example = "顾客协商退款")
    @NotBlank(message = "退款原因不能为空")
    @Size(max = 64, message = "退款原因过长")
    private String refundReason;

    @Schema(description = "退款备注", example = "两杯饮品未出杯")
    @Size(max = 255, message = "退款备注过长")
    private String refundReasonRemark;
}
