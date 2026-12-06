package co.yixiang.yshop.module.bar.service;

import cn.binarywang.wx.miniapp.api.WxMaService;
import co.yixiang.yshop.module.bar.dal.dataobject.BarSeatDO;
import co.yixiang.yshop.module.bar.dal.dataobject.BarTableDO;
import co.yixiang.yshop.module.bar.dal.mysql.BarTableMapper;
import co.yixiang.yshop.module.bar.service.engine.BarWxacodeScene;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import me.chanjar.weixin.common.error.WxErrorException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.Base64;
import java.util.List;

import static co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.INVALID_ARGUMENT;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.TABLE_NOT_FOUND;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.WXACODE_GENERATE_FAILED;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.WXACODE_NOT_CONFIGURED;

/**
 * 座位码批次 2：R1 桌位的微信小程序码签发与桌编码换签 token。
 * 顾客用微信「扫一扫」扫码直达小程序 scan 页，页内再凭 R1 token 走既有 claim-with-ticket 入座。
 * WxMaService 为可选依赖（ObjectProvider）：未配置 wx.miniapp 时服务照常装配，仅签发图片时报明确错误码。
 */
@Service
@RequiredArgsConstructor
public class BarWxacodeService {

    /** 管理端签发结果：scene 供核对，imageBase64 为 PNG 的 base64。 */
    public record WxacodeVO(String scene, String page, String imageBase64) {}

    /** 会员端换签结果： freshly signed R1 token + 桌位展示信息。 */
    public record AdmissionTokenVO(String token, String tableCode, int seatNo, String tableName) {}

    private final BarAdmissionService admission;
    private final BarTableMapper tables;
    private final BarShopService shops;
    private final ObjectProvider<WxMaService> wxMaServices;

    /** 管理端：复用 R1 签发校验（门店/桌位/座位存在且在 0-9 范围），再生成小程序码 PNG。 */
    public WxacodeVO admissionWxacode(Long shopId, Long tableId, int seatNo) {
        // 依赖缺失是最早可判定失败：先于任何数据访问给出明确配置错误（而非 TABLE_NOT_FOUND 干扰排查）
        if (wxMaServices.getIfAvailable() == null) throw exception(WXACODE_NOT_CONFIGURED);
        admission.longLivedToken(shopId, tableId, seatNo);
        BarTableDO table = tables.selectById(tableId);
        if (table == null || table.getShopId() == null
                || !String.valueOf(shopId).equals(String.valueOf(table.getShopId()))) {
            throw exception(TABLE_NOT_FOUND);
        }
        // scene 用 tableCode（scan 页解析后直接走 admission-token 的 tableCode 契约）
        String scene = scene(shopId, table.getTableCode(), seatNo);
        return new WxacodeVO(scene, BarWxacodeScene.SCAN_PAGE,
                Base64.getEncoder().encodeToString(createWxaCodePng(scene)));
    }

    /**
     * 会员端：桌编码 + 座位号换一份现签 R1 token（只读签发，无幂等键）。
     * shopId 缺省时要求桌编码在全部营业门店中全局唯一，避免把顾客签到错误门店。
     */
    public AdmissionTokenVO admissionToken(Long shopId, String tableCode, int seatNo) {
        if (tableCode == null || !tableCode.matches("[A-Z0-9-]{1,16}")
                || seatNo < 0 || seatNo > BarSeatDO.MAX_SEAT_NO) {
            throw exception(INVALID_ARGUMENT);
        }
        BarTableDO table = resolveTable(shopId, tableCode);
        String token = admission.longLivedToken(table.getShopId(), table.getId(), seatNo);
        return new AdmissionTokenVO(token, table.getTableCode(), seatNo,
                table.getName() == null ? "" : table.getName());
    }

    private BarTableDO resolveTable(Long shopId, String tableCode) {
        if (shopId != null) {
            shops.requireShop(shopId);
            BarTableDO table = tables.selectOne(new LambdaQueryWrapper<BarTableDO>()
                    .eq(BarTableDO::getShopId, shopId)
                    .eq(BarTableDO::getTableCode, tableCode)
                    .last("LIMIT 1"));
            if (table == null) throw exception(TABLE_NOT_FOUND);
            return table;
        }
        List<Long> activeShopIds = shops.shops().stream()
                .filter(row -> row.get("id") instanceof Number)
                .map(row -> ((Number) row.get("id")).longValue())
                .toList();
        List<BarTableDO> matches = activeShopIds.isEmpty() ? List.of()
                : tables.selectList(new LambdaQueryWrapper<BarTableDO>()
                        .in(BarTableDO::getShopId, activeShopIds)
                        .eq(BarTableDO::getTableCode, tableCode));
        if (matches.isEmpty()) throw exception(TABLE_NOT_FOUND);
        if (matches.size() > 1) throw exception(INVALID_ARGUMENT);
        return matches.get(0);
    }

    private String scene(Long shopId, String tableCode, int seatNo) {
        try {
            return BarWxacodeScene.compose(shopId, tableCode, seatNo);
        } catch (IllegalArgumentException e) {
            throw exception(INVALID_ARGUMENT);
        }
    }

    private byte[] createWxaCodePng(String scene) {
        WxMaService service = wxMaServices.getIfAvailable();
        if (service == null) throw exception(WXACODE_NOT_CONFIGURED);
        try {
            // envVersion：当前小程序处于体验版阶段（0.2.3，未正式发布），真机扫「release」码会提示小程序不存在——
            // 用 trial 使微信可唤起体验版。**正式发布当天改回 "release"**（唯一一处，见 HANDBOOK 发布窗口清单）。
            byte[] png = service.getQrcodeService().createWxaCodeUnlimitBytes(
                    scene, BarWxacodeScene.SCAN_PAGE, false, "trial", 430, true, null, false);
            if (png == null || png.length == 0) throw exception(WXACODE_GENERATE_FAILED);
            return png;
        } catch (WxErrorException e) {
            throw exception(WXACODE_GENERATE_FAILED);
        }
    }
}
