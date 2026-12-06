package co.yixiang.yshop.module.order.controller.app.order.param;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.io.Serializable;
import java.util.List;

/**
 * @ClassName OrderParam
 * @Author hupeng <610796224@qq.com>
 * @Date 2023/8/22
 **/
@Data
public class AppOrderParam implements Serializable {

    @Schema(description = "地址ID", required = true)
    private String addressId;

    @Schema(description = "门店ID", required = true)
    @NotBlank
    @Pattern(regexp = "[1-9][0-9]*")
    private String shopId;

    @Schema(description = "手机号", required = true)
    private String mobile;

    @Schema(description = "优惠券ID", required = true)
    private String couponId;

    @Schema(description = "购买类型:takein=自取,takeout=外卖,desk=扫码点餐", required = true)
    @NotBlank
    private String orderType;

    @Size(max = 200,message = "长度超过了限制")
    @Schema(description = "备注", required = true)
    private String remark;

    @Schema(description = "取餐时间", required = true)
    @NotNull
    @Min(0)
    private Integer gettime;

    @Schema(description = "秒杀产品ID", required = true)
    @NotEmpty
    private List<@NotBlank @Pattern(regexp = "[1-9][0-9]*") String> productId;

    @Schema(description = "规格", required = true)
    @NotEmpty
    private List<@NotNull String> spec;

    @Schema(description = "数量", required = true)
    @NotEmpty
    private List<@NotBlank @Pattern(regexp = "[1-9][0-9]*") String> number;

    @Schema(description = "支付类型", required = true)
    private String payType;

    @Schema(description = "支付资产：省略或CASH为现金；DRINK_CARD为水卡")
    private String payAsset;

    @Schema(description = "桌面ID", required = true)
    private Long deskId;

    @Schema(description = "桌号", required = true)
    private String deskNumber;

    @Schema(description = "就餐人数", required = true)
    private Integer deskPeople;

    @Schema(description = "订单号", required = true)
    private String orderId;

    @Schema(description = "创建请求幂等号（新客户端必填，32-64位URL安全字符）")
    @Pattern(regexp = "[A-Za-z0-9_-]{32,64}", message = "创建请求号格式错误")
    private String requestId;

}
