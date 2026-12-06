package co.yixiang.yshop.module.order.controller.admin.storeorder.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.ToString;

import java.math.BigDecimal;

@Schema(description = "管理后台 - 退款预览（实付/已退/退款中/可退余额）Response VO")
@Data
@ToString(callSuper = true)
public class StoreOrderRefundPreviewVO {

    @Schema(description = "订单ID", example = "31716")
    private Long id;

    @Schema(description = "订单号", example = "TS176324000000085359360")
    private String orderId;

    @Schema(description = "订单实付（分）", example = "1000")
    private Long payPriceFen;

    @Schema(description = "订单实付（元，展示用）", example = "10.00")
    private BigDecimal payPrice;

    @Schema(description = "已成功退款累计（分）", example = "300")
    private Long refundedFen;

    @Schema(description = "退款中预占（分）", example = "0")
    private Long refundingFen;

    @Schema(description = "可退余额（分）", example = "700")
    private Long refundableFen;

    @Schema(description = "支付资产类型（DRINK_CARD=水卡，走水卡退回）", example = "DRINK_CARD")
    private String payAsset;

    @Schema(description = "支付方式", example = "weixin")
    private String payType;

    @Schema(description = "退款状态（0 未退 1 退款中 2 已退款 3 部分退款）", example = "0")
    private Integer refundStatus;

    @Schema(description = "是否已支付", example = "1")
    private Integer paid;
}
