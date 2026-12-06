package co.yixiang.yshop.module.order.controller.admin.storeorder;

import co.yixiang.yshop.framework.common.pojo.CommonResult;
import co.yixiang.yshop.framework.common.pojo.PageParam;
import co.yixiang.yshop.framework.common.pojo.PageResult;
import co.yixiang.yshop.framework.excel.core.util.ExcelUtils;
import co.yixiang.yshop.module.order.controller.admin.storeorder.vo.*;
import co.yixiang.yshop.module.order.convert.storeorder.StoreOrderConvert;
import co.yixiang.yshop.module.order.dal.dataobject.storeorder.StoreOrderDO;
import co.yixiang.yshop.module.order.dal.dataobject.storeorderstatus.StoreOrderStatusDO;
import co.yixiang.yshop.framework.security.core.util.SecurityFrameworkUtils;
import co.yixiang.yshop.module.order.enums.AdminShopScope;
import co.yixiang.yshop.module.order.service.storeorder.DefaultAdminShopScope;
import co.yixiang.yshop.module.order.dal.redis.order.AsyncCountRedisDAO;
import co.yixiang.yshop.module.order.service.storeorder.AsyncStoreOrderService;
import co.yixiang.yshop.module.order.service.storeorder.StoreOrderService;
import co.yixiang.yshop.module.order.service.storeorder.dto.OrderTimeDataDto;
import co.yixiang.yshop.module.order.service.storeorderstatus.StoreOrderStatusService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static co.yixiang.yshop.framework.common.exception.enums.GlobalErrorCodeConstants.BAD_REQUEST;
import static co.yixiang.yshop.framework.common.exception.enums.GlobalErrorCodeConstants.FORBIDDEN;
import static co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception;
import static co.yixiang.yshop.framework.common.pojo.CommonResult.success;

@Tag(name = "管理后台 - 订单")
@RestController
@RequestMapping("/order/store-order")
@Validated
public class StoreOrderController {

    @Resource
    private StoreOrderService storeOrderService;
    @Resource
    private StoreOrderStatusService storeOrderStatusService;
    @Resource
    private AsyncCountRedisDAO asyncCountRedisDAO;
    @Resource
    private AsyncStoreOrderService asyncStoreOrderService;
    @Resource
    private List<AdminShopScope> adminShopScopes;
    @Resource
    private co.yixiang.yshop.module.order.dal.mysql.storeorder.StoreOrderMapper scopeOrders;
    @Resource
    private co.yixiang.yshop.module.order.dal.mysql.storeorder.StoreOrderRefundLogMapper refundLogMapper;
    @Resource
    private co.yixiang.yshop.module.order.dal.mysql.storeorder.WechatV3OrderRefundMapper wechatV3RefundMapper;


    @PostMapping("/create")
    @Operation(summary = "创建订单")
    @PreAuthorize("@ss.hasPermission('order:store-order:create')")
    public CommonResult<Long> createStoreOrder(@Valid @RequestBody StoreOrderCreateReqVO createReqVO) {
        requireGlobalOrderAccess(); // Legacy admin creation may set paid fields; never grant it to store staff.
        return success(storeOrderService.createStoreOrder(createReqVO));
    }

    @PutMapping("/update")
    @Operation(summary = "更新订单")
    @PreAuthorize("@ss.hasPermission('order:store-order:update')")
    @org.springframework.transaction.annotation.Transactional(rollbackFor=Exception.class)
    public CommonResult<Boolean> updateStoreOrder(@Valid @RequestBody StoreOrderUpdateReqVO updateReqVO) {
        StoreOrderDO existing = requireOrderScope(updateReqVO.getId(), true);
        if ((updateReqVO.getShopId() != null && !updateReqVO.getShopId().equals(existing.getShopId()))
                || (updateReqVO.getUid() != null && !updateReqVO.getUid().equals(existing.getUid()))
                || (updateReqVO.getOrderId() != null && !updateReqVO.getOrderId().equals(existing.getOrderId()))) throw exception(FORBIDDEN);
        storeOrderService.updateStoreOrder(updateReqVO);
        return success(true);
    }

    @DeleteMapping("/delete")
    @Operation(summary = "删除订单")
    @Parameter(name = "id", description = "编号", required = true)
    @PreAuthorize("@ss.hasPermission('order:store-order:delete')")
    @org.springframework.transaction.annotation.Transactional(rollbackFor=Exception.class)
    public CommonResult<Boolean> deleteStoreOrder(@RequestParam("id") Long id) {
        requireOrderScope(id, true);
        storeOrderService.deleteStoreOrder(id);
        return success(true);
    }

    @GetMapping("/pay")
    @Operation(summary = "订单线下支付")
    @Parameter(name = "id", description = "编号", required = true)
    @PreAuthorize("@ss.hasPermission('order:store-order:delete')")
    @org.springframework.transaction.annotation.Transactional(rollbackFor=Exception.class)
    public CommonResult<Boolean> payStoreOrder(@RequestParam("id") Long id) {
        requireOrderScope(id, true);
        storeOrderService.payStoreOrder(id);
        return success(true);
    }

    @GetMapping("/take")
    @Operation(summary = "确认收货")
    @Parameter(name = "id", description = "编号", required = true)
    @PreAuthorize("@ss.hasPermission('order:store-order:delete')")
    @org.springframework.transaction.annotation.Transactional(rollbackFor=Exception.class)
    public CommonResult<Boolean> takeStoreOrder(@RequestParam("id") Long id) {
        requireOrderScope(id, true);
        storeOrderService.takeStoreOrder(id);
        return success(true);
    }

    @GetMapping("/get")
    @Operation(summary = "获得订单")
    @Parameter(name = "id", description = "编号", required = true, example = "1024")
    @PreAuthorize("@ss.hasPermission('order:store-order:query')")
    public CommonResult<StoreOrderRespVO> getStoreOrder(@RequestParam("id") Long id) {
        requireOrderScope(id, false);
        return success(storeOrderService.getStoreOrder(id));
    }

    @GetMapping("/list")
    @Operation(summary = "获得订单列表")
    @Parameter(name = "ids", description = "编号列表", required = true, example = "1024,2048")
    @PreAuthorize("@ss.hasPermission('order:store-order:query')")
    public CommonResult<List<StoreOrderRespVO>> getStoreOrderList(@RequestParam("ids") Collection<Long> ids) {
        for (Long id : ids) requireOrderScope(id, false);
        List<StoreOrderDO> list = storeOrderService.getStoreOrderList(ids);
        return success(StoreOrderConvert.INSTANCE.convertList(list));
    }

    @GetMapping("/page")
    @Operation(summary = "获得订单分页")
    @PreAuthorize("@ss.hasPermission('order:store-order:query')")
    public CommonResult<PageResult<StoreOrderRespVO>> getStoreOrderPage(@Valid StoreOrderPageReqVO pageVO) {
        Long shop = resolveOrderListShop(pageVO.getShopId());
        if (shop != null) pageVO.setShopId(String.valueOf(shop));
        return success(storeOrderService.getStoreOrderPage(pageVO));
    }

    @GetMapping("/record-list")
    @Operation(summary = "获得订单记录列表")
    @Parameter(name = "id", description = "编号", required = true, example = "1024")
    @PreAuthorize("@ss.hasPermission('order:store-order:query')")
    public CommonResult<List<StoreOrderStatusDO>> getStoreOrderRecordList(@RequestParam("id") Long id) {
        requireOrderScope(id, false);
        List<StoreOrderStatusDO> list = storeOrderStatusService.list(new LambdaQueryWrapper<StoreOrderStatusDO>()
                .eq(StoreOrderStatusDO::getOid,id));
        return success(list);
    }

    @GetMapping("/export-excel")
    @Operation(summary = "导出订单 Excel")
    @PreAuthorize("@ss.hasPermission('order:store-order:export')")
    public void exportStoreOrderExcel(@Valid StoreOrderExportReqVO exportReqVO,
              HttpServletResponse response) throws IOException {
        Long shop = resolveOrderListShop(exportReqVO.getShopId() == null ? null : String.valueOf(exportReqVO.getShopId()));
        if (shop != null) exportReqVO.setShopId(shop);
        List<StoreOrderDO> list = storeOrderService.getStoreOrderList(exportReqVO);
        // 导出 Excel
        List<StoreOrderExcelVO> datas = StoreOrderConvert.INSTANCE.convertList02(list);
        ExcelUtils.write(response, "订单.xls", "数据", StoreOrderExcelVO.class, datas);
    }



    @GetMapping("/count")
    @Operation(summary = "获得订单统计")
    @PreAuthorize("@ss.hasPermission('order:store-order:query')")
    public CommonResult<OrderTimeDataDto> getStoreOrderCount() {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        AdminShopScope scope = adminShopScopes.isEmpty() ? null : adminShopScopes.get(0);
        if (scope == null || !scope.canReadGlobal(userId)) {
            throw exception(FORBIDDEN);
        }
        asyncStoreOrderService.getOrderTimeData();
        return success(asyncCountRedisDAO.get());
    }

    @GetMapping("/shop-count")
    @Operation(summary = "按店订单统计（方案二：口径可追溯；非超管仅限授权门店，缺省shopId时唯一授权店自动选定）")
    @PreAuthorize("@ss.hasPermission('order:store-order:query')")
    public CommonResult<Map<String, Object>> getShopOrderCount(
            @RequestParam(value = "shopId", required = false) Long shopId) {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        AdminShopScope scope = adminShopScopes.isEmpty() ? null : adminShopScopes.get(0);
        boolean superAdmin = scope != null && scope.isSuperAdmin(userId);
        Long authorizedBarId = shopId;
        if (authorizedBarId == null) {
            if (superAdmin) {
                throw exception(BAD_REQUEST);
            }
            Set<Long> allowed = scope == null ? Set.of() : scope.allowedShops(userId);
            if (allowed.size() != 1) {
                throw exception(FORBIDDEN);
            }
            authorizedBarId = allowed.iterator().next();
        }
        if (!superAdmin && (scope == null || !scope.canManageShop(userId, authorizedBarId))) {
            throw exception(FORBIDDEN);
        }
        if (scope == null) {
            throw exception(FORBIDDEN);
        }
        Long mallShopId = scope.resolveMallShopId(authorizedBarId);
        if (mallShopId == null || mallShopId <= 0) {
            throw exception(FORBIDDEN);
        }
        Map<String, Object> result = storeOrderService.getShopOrderCount(
                mallShopId, LocalDate.now(ZoneId.of("Asia/Shanghai")));
        result.put("shopId", authorizedBarId);
        result.put("mallShopId", mallShopId);
        return success(result);
    }

    @GetMapping("/shop-status-count")
    @Operation(summary = "按店订单状态分布（复合状态分组计数+待核对退款单数；门店范围口径与 shop-count 一致）")
    @PreAuthorize("@ss.hasPermission('order:store-order:query')")
    public CommonResult<Map<String, Object>> getShopStatusCount(
            @RequestParam(value = "shopId", required = false) Long shopId) {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        AdminShopScope scope = adminShopScopes.isEmpty() ? null : adminShopScopes.get(0);
        boolean superAdmin = scope != null && scope.isSuperAdmin(userId);
        Long authorizedBarId = shopId;
        if (authorizedBarId == null) {
            if (superAdmin) {
                throw exception(BAD_REQUEST);
            }
            Set<Long> allowed = scope == null ? Set.of() : scope.allowedShops(userId);
            if (allowed.size() != 1) {
                throw exception(FORBIDDEN);
            }
            authorizedBarId = allowed.iterator().next();
        }
        if (!superAdmin && (scope == null || !scope.canManageShop(userId, authorizedBarId))) {
            throw exception(FORBIDDEN);
        }
        if (scope == null) {
            throw exception(FORBIDDEN);
        }
        Long mallShopId = scope.resolveMallShopId(authorizedBarId);
        if (mallShopId == null || mallShopId <= 0) {
            throw exception(FORBIDDEN);
        }
        Map<String, Object> result = storeOrderService.getShopStatusCount(mallShopId);
        result.put("shopId", authorizedBarId);
        result.put("mallShopId", mallShopId);
        return success(result);
    }

    @GetMapping("/shop-daily-trend")
    @Operation(summary = "按店订单日趋势（账期口径：单数/有效/毛额/退款/净额按订单创建日分桶；days=7/15/30 或 from/to 自定义区间，跨度 1..90）")
    @PreAuthorize("@ss.hasPermission('order:store-order:query')")
    public CommonResult<Map<String, Object>> getShopDailyTrend(
            @RequestParam(value = "shopId", required = false) Long shopId,
            @RequestParam(value = "days", required = false) Integer days,
            @RequestParam(value = "from", required = false) String from,
            @RequestParam(value = "to", required = false) String to) {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        AdminShopScope scope = adminShopScopes.isEmpty() ? null : adminShopScopes.get(0);
        boolean superAdmin = scope != null && scope.isSuperAdmin(userId);
        Long authorizedBarId = shopId;
        if (authorizedBarId == null) {
            if (superAdmin) {
                throw exception(BAD_REQUEST);
            }
            Set<Long> allowed = scope == null ? Set.of() : scope.allowedShops(userId);
            if (allowed.size() != 1) {
                throw exception(FORBIDDEN);
            }
            authorizedBarId = allowed.iterator().next();
        }
        if (!superAdmin && (scope == null || !scope.canManageShop(userId, authorizedBarId))) {
            throw exception(FORBIDDEN);
        }
        if (scope == null) {
            throw exception(FORBIDDEN);
        }
        Long mallShopId = scope.resolveMallShopId(authorizedBarId);
        if (mallShopId == null || mallShopId <= 0) {
            throw exception(FORBIDDEN);
        }
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Shanghai"));
        LocalDate fromDate;
        LocalDate toDate;
        if (from != null && !from.isBlank() && to != null && !to.isBlank()) {
            try {
                fromDate = LocalDate.parse(from);
                toDate = LocalDate.parse(to);
            } catch (java.time.format.DateTimeParseException e) {
                throw exception(BAD_REQUEST);
            }
            // 德酒同款口径：跨度天数 = to-from+1 ∈ [1,90]
            if (fromDate.isAfter(toDate) || fromDate.plusDays(89).isBefore(toDate)) {
                throw exception(BAD_REQUEST);
            }
        } else {
            int effectiveDays = days == null ? 7 : days;
            if (effectiveDays != 7 && effectiveDays != 15 && effectiveDays != 30) {
                effectiveDays = 7;
            }
            toDate = today;
            fromDate = today.minusDays(effectiveDays - 1L);
        }
        Map<String, Object> result = storeOrderService.getShopDailyTrend(mallShopId, fromDate, toDate);
        result.put("shopId", authorizedBarId);
        result.put("mallShopId", mallShopId);
        return success(result);
    }

    @GetMapping("/shop-product-ranking")
    @Operation(summary = "按店商品排行（已付订单聚合：period_by_quantity/period_by_sales 双口径 top10；days=7/15/30 或 from/to 跨度1..90）")
    @PreAuthorize("@ss.hasPermission('order:store-order:query')")
    public CommonResult<Map<String, Object>> getShopProductRanking(
            @RequestParam(value = "shopId", required = false) Long shopId,
            @RequestParam(value = "days", required = false) Integer days,
            @RequestParam(value = "from", required = false) String from,
            @RequestParam(value = "to", required = false) String to) {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        AdminShopScope scope = adminShopScopes.isEmpty() ? null : adminShopScopes.get(0);
        boolean superAdmin = scope != null && scope.isSuperAdmin(userId);
        Long authorizedBarId = shopId;
        if (authorizedBarId == null) {
            if (superAdmin) {
                throw exception(BAD_REQUEST);
            }
            Set<Long> allowed = scope == null ? Set.of() : scope.allowedShops(userId);
            if (allowed.size() != 1) {
                throw exception(FORBIDDEN);
            }
            authorizedBarId = allowed.iterator().next();
        }
        if (!superAdmin && (scope == null || !scope.canManageShop(userId, authorizedBarId))) {
            throw exception(FORBIDDEN);
        }
        if (scope == null) {
            throw exception(FORBIDDEN);
        }
        Long mallShopId = scope.resolveMallShopId(authorizedBarId);
        if (mallShopId == null || mallShopId <= 0) {
            throw exception(FORBIDDEN);
        }
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Shanghai"));
        LocalDate fromDate;
        LocalDate toDate;
        if (from != null && !from.isBlank() && to != null && !to.isBlank()) {
            try {
                fromDate = LocalDate.parse(from);
                toDate = LocalDate.parse(to);
            } catch (java.time.format.DateTimeParseException e) {
                throw exception(BAD_REQUEST);
            }
            if (fromDate.isAfter(toDate) || fromDate.plusDays(89).isBefore(toDate)) {
                throw exception(BAD_REQUEST);
            }
        } else {
            int effectiveDays = days == null ? 7 : days;
            if (effectiveDays != 7 && effectiveDays != 15 && effectiveDays != 30) {
                effectiveDays = 7;
            }
            toDate = today;
            fromDate = today.minusDays(effectiveDays - 1L);
        }
        Map<String, Object> result = storeOrderService.getShopProductRanking(mallShopId, fromDate, toDate);
        result.put("shopId", authorizedBarId);
        result.put("mallShopId", mallShopId);
        return success(result);
    }


    @Operation(summary = "发起退款（全额/部分，金额用分，原因必填，写审计）")
    @PostMapping(value = "/refund/apply")
    @PreAuthorize("@ss.hasPermission('order:store-order:refund')")
    public CommonResult<Boolean> refundApply(@Validated @RequestBody StoreOrderRefundApplyVO reqVO) {
        StoreOrderDO authorizedOrder = requireOrderScope(reqVO.getId(), false);
        Long operatorId = SecurityFrameworkUtils.getLoginUserId();
        String operatorName = operatorId == null ? null : "管理员#" + operatorId;
        storeOrderService.orderRefundPartialScoped(reqVO.getId(), reqVO.getRefundAmountFen(),
                reqVO.getRefundReason(), reqVO.getRefundReasonRemark(), operatorId, operatorName,
                authorizedOrder.getShopId());
        return success(true);
    }

    @Operation(summary = "退款预览（实付/已退/退款中/可退余额）")
    @GetMapping(value = "/refund/preview")
    @PreAuthorize("@ss.hasPermission('order:store-order:query')")
    public CommonResult<StoreOrderRefundPreviewVO> refundPreview(@RequestParam("id") Long id) {
        StoreOrderDO order = requireOrderScope(id, false);
        StoreOrderRefundPreviewVO vo = new StoreOrderRefundPreviewVO();
        vo.setId(order.getId());
        vo.setOrderId(order.getOrderId());
        long totalFen = order.getPayPrice() == null ? 0L
                : order.getPayPrice().movePointRight(2).longValueExact();
        long succeededFen = order.getRefundedFen() == null ? 0L : order.getRefundedFen();
        long occupiedFen = "DRINK_CARD".equals(order.getPayAsset()) ? succeededFen
                : wechatV3RefundMapper.sumActiveFenByOrder(order.getOrderId());
        vo.setPayPriceFen(totalFen);
        vo.setPayPrice(order.getPayPrice());
        vo.setRefundedFen(succeededFen);
        vo.setRefundingFen(Math.max(0L, occupiedFen - succeededFen));
        vo.setRefundableFen(Math.max(0L, totalFen - occupiedFen));
        vo.setPayAsset(order.getPayAsset());
        vo.setPayType(order.getPayType());
        vo.setRefundStatus(order.getRefundStatus());
        vo.setPaid(order.getPaid());
        return success(vo);
    }

    @Operation(summary = "退款审计记录列表（分页，最新在前；可按订单筛选）")
    @GetMapping(value = "/refund/log-page")
    @PreAuthorize("@ss.hasPermission('order:store-order:query')")
    public CommonResult<PageResult<co.yixiang.yshop.module.order.dal.dataobject.storeorder.StoreOrderRefundLogDO>> refundLogPage(
            @Valid PageParam pageParam,
            @RequestParam(value = "id", required = false) Long orderIdPk) {
        List<co.yixiang.yshop.module.order.dal.dataobject.storeorder.StoreOrderRefundLogDO> rows;
        if (orderIdPk != null) {
            StoreOrderDO order = requireOrderScope(orderIdPk, false);
            rows = refundLogMapper.selectByOrderId(order.getOrderId());
        } else {
            requireGlobalOrderAccess();
            rows = refundLogMapper.selectAll();
        }
        int from = (int) Math.min((long) Math.max(pageParam.getPageNo() - 1, 0) * pageParam.getPageSize(), rows.size());
        int to = Math.min(from + pageParam.getPageSize(), rows.size());
        return success(new PageResult<>(rows.subList(from, to), (long) rows.size()));
    }

    @Operation(summary = "退款审计记录导出（CSV：时间/订单/金额/渠道/原因/操作人/退款单号/结果，无手机号）")
    @GetMapping(value = "/refund/log-export")
    @PreAuthorize("@ss.hasPermission('order:store-order:query')")
    public void refundLogExport(HttpServletResponse response) throws IOException {
        List<co.yixiang.yshop.module.order.dal.dataobject.storeorder.StoreOrderRefundLogDO> rows = refundLogMapper.selectAll();
        StringBuilder csv = new StringBuilder("\uFEFF退款时间,订单号,退款金额(元),渠道,退款原因,退款备注,操作人,退款单号,微信退款单号,状态,结果\n");
        java.time.format.DateTimeFormatter fmt = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
        for (var row : rows) {
            csv.append(csvCell(row.getCreateTime() == null ? "" : row.getCreateTime().format(fmt))).append(',')
                    .append(csvCell(row.getOrderId())).append(',')
                    .append(csvCell(row.getRefundAmountFen() == null ? ""
                            : java.math.BigDecimal.valueOf(row.getRefundAmountFen(), 2).toPlainString())).append(',')
                    .append(csvCell(row.getChannel())).append(',')
                    .append(csvCell(row.getRefundReason())).append(',')
                    .append(csvCell(row.getRefundReasonRemark())).append(',')
                    .append(csvCell(row.getOperatorName())).append(',')
                    .append(csvCell(row.getOutRefundNo())).append(',')
                    .append(csvCell(row.getWechatRefundId())).append(',')
                    .append(csvCell(row.getStatus())).append(',')
                    .append(csvCell(row.getResultMsg())).append('\n');
        }
        response.setContentType("text/csv;charset=UTF-8");
        response.setHeader("Content-Disposition", "attachment; filename=refund-logs.csv");
        response.getOutputStream().write(csv.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private String csvCell(Object value) {
        String text = value == null ? "" : String.valueOf(value);
        return '"' + text.replace("\"", "\"\"") + '"';
    }

    @Operation(summary = "订单通知")
    @GetMapping(value = "/notice")
    @PreAuthorize("@ss.hasPermission('order:store-order:query')")
    public CommonResult<Long> refund() {
        Long shop = resolveOrderListShop(null);
        var query = new LambdaQueryWrapper<StoreOrderDO>().eq(StoreOrderDO::getPaid,1)
                .ge(StoreOrderDO::getCreateTime,java.time.LocalDateTime.now(ZoneId.of("Asia/Shanghai")).minusSeconds(30));
        if (shop != null) query.eq(StoreOrderDO::getShopId,shop);
        return success(scopeOrders.selectCount(query));
    }



    private AdminShopScope orderScope() {
        if (SecurityFrameworkUtils.getLoginUserId() == null || adminShopScopes == null || adminShopScopes.isEmpty()) throw exception(FORBIDDEN);
        return adminShopScopes.get(0);
    }

    private void requireGlobalOrderAccess() {
        if (!orderScope().isSuperAdmin(SecurityFrameworkUtils.getLoginUserId())) throw exception(FORBIDDEN);
    }

    private java.util.Set<Long> allowedMallShops() {
        var scope=orderScope();
        Long uid=SecurityFrameworkUtils.getLoginUserId();
        var mapped=new java.util.HashSet<Long>();
        for (Long barId:scope.allowedShops(uid)) {
            if (!scope.canManageShop(uid,barId)) throw exception(FORBIDDEN);
            Long mallId=scope.resolveMallShopId(barId);
            if (mallId==null || mallId<=0) throw exception(FORBIDDEN);
            mapped.add(mallId);
        }
        return mapped;
    }

    private Long resolveOrderListShop(String requested) {
        var scope=orderScope();
        Long shop=null;
        if (requested!=null && !requested.isBlank()) {
            try { shop=Long.valueOf(requested); } catch (NumberFormatException e) { throw exception(BAD_REQUEST); }
            if (shop<=0) throw exception(BAD_REQUEST);
        }
        if (scope.isSuperAdmin(SecurityFrameworkUtils.getLoginUserId())) return shop;
        var allowed=allowedMallShops();
        if (shop==null && allowed.size()==1) return allowed.iterator().next();
        if (shop==null || !allowed.contains(shop)) throw exception(FORBIDDEN);
        return shop;
    }

    private StoreOrderDO requireOrderScope(Long id, boolean lock) {
        var scope=orderScope();
        if (id==null || id<=0) throw exception(BAD_REQUEST);
        var query=new LambdaQueryWrapper<StoreOrderDO>().eq(StoreOrderDO::getId,id);
        if (lock) query.last("FOR UPDATE");
        StoreOrderDO row=scopeOrders.selectOne(query);
        if (row==null) throw exception(co.yixiang.yshop.module.order.enums.ErrorCodeConstants.STORE_ORDER_NOT_EXISTS);
        if (!scope.isSuperAdmin(SecurityFrameworkUtils.getLoginUserId()) && !allowedMallShops().contains(row.getShopId())) throw exception(FORBIDDEN);
        return row;
    }

}
