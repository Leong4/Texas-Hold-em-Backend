package co.yixiang.yshop.module.bar.service.engine;

import co.yixiang.yshop.module.bar.dal.dataobject.BarSeatDO;

/**
 * 桌位微信小程序码的 scene 组装（批次 2）。
 * 格式约定：s{shopId}c{tableCode}n{seatNo}，例如 s1001cT1n3；seatNo=0 表示桌内自动选座。
 * 用 tableCode（非 tableId）：scan 页解析后直接调 POST /bar/tables/admission-token（收 tableCode+seatNo）换签 R1。
 * 微信 getWxaCodeUnlimit 的 scene 上限为 32 个可见字符，超限时在组装处即失败，
 * 不允许把超长 scene 发给微信后才暴露问题。
 */
public final class BarWxacodeScene {
    /** 微信小程序码 scene 参数的可见字符上限。 */
    public static final int MAX_LENGTH = 32;
    /** 小程序码落地页（uniapp 仓库 scan 页 onLoad 解析此 scene）。 */
    public static final String SCAN_PAGE = "pages-bar/scan/index";

    private BarWxacodeScene() {}

    public static String compose(long shopId, String tableCode, int seatNo) {
        if (shopId <= 0 || tableCode == null || tableCode.isBlank()
                || seatNo < 0 || seatNo > BarSeatDO.MAX_SEAT_NO) {
            throw new IllegalArgumentException("wxacode scene arguments out of range");
        }
        String scene = "s" + shopId + "c" + tableCode + "n" + seatNo;
        if (scene.length() > MAX_LENGTH) throw new IllegalArgumentException("wxacode scene too long");
        return scene;
    }
}
