package co.yixiang.yshop.module.order.controller.app.order.param;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import java.io.Serializable;
import java.math.BigDecimal;

/**
 * @ClassName PayDto
 * @Author hupeng <610796224@qq.com>
 * @Date 2013/6/20
 **/
@Data
public class AppPayParam implements Serializable {

    @Schema(description = "来源", required = true)
    private String from;

    @NotBlank(message = "选择支付类型 PayTypeEnum类型(alipay weixin yue)")
    @Schema(description = "支付类型", required = true)
    private String paytype;

    @NotBlank(message = "参数错误")
    @Schema(description = "订单ID", required = true)
    private String uni;

    @DecimalMin(value = "0.00", inclusive = true, message = "确认金额不能为负数")
    @Digits(integer = 6, fraction = 2, message = "确认金额精度无效")
    @Schema(description = "客户端确认的应付金额（元，仅用于与服务端订单金额核对）")
    private BigDecimal confirmedPayPrice;

    @Min(value = 0, message = "确认水卡数量不能为负数")
    @Schema(description = "客户端确认的水卡数量（0.1张整数，仅水卡支付）")
    private Long confirmedDrinkCardTenths;

//    @Schema(description = "服务商id 当不是余额支付必填1-阿里支付 3-微信支付 这里当编号与数据库id对应", required = true)
//    private String detailsId;
}
