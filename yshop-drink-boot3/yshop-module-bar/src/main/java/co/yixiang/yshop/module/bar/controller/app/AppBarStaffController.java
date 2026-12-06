package co.yixiang.yshop.module.bar.controller.app;

import co.yixiang.yshop.framework.common.pojo.CommonResult;
import co.yixiang.yshop.framework.common.pojo.PageParam;
import co.yixiang.yshop.framework.common.pojo.PageResult;
import co.yixiang.yshop.framework.security.core.annotations.PreAuthenticated;
import co.yixiang.yshop.module.bar.service.BarStaffReadService;
import co.yixiang.yshop.module.order.api.StaffOrderReadApi;
import co.yixiang.yshop.module.product.api.product.StaffInventoryReadApi;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import static co.yixiang.yshop.framework.common.pojo.CommonResult.success;

@Tag(name = "用户 APP - 店员只读工作台")
@RestController
@RequestMapping("/bar/staff")
@Validated
@RequiredArgsConstructor
public class AppBarStaffController {
    private final BarStaffReadService staff;

    @GetMapping("/context")
    @PreAuthenticated
    public CommonResult<BarStaffReadService.Context> context() { return success(staff.context()); }

    @GetMapping("/orders")
    @PreAuthenticated
    public CommonResult<PageResult<StaffOrderReadApi.Row>> orders(@RequestParam("shopId") @Positive Long shopId,
                                                                 @Valid PageParam page) {
        return success(staff.orders(shopId, page));
    }

    @GetMapping("/inventory")
    @PreAuthenticated
    public CommonResult<PageResult<StaffInventoryReadApi.Row>> inventory(@RequestParam("shopId") @Positive Long shopId,
                                                                       @Valid PageParam page) {
        return success(staff.inventory(shopId, page));
    }
}
