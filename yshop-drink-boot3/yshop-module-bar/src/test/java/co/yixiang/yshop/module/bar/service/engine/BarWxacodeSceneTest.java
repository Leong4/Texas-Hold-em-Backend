package co.yixiang.yshop.module.bar.service.engine;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 桌位小程序码 scene 组装约定：s{shopId}c{tableCode}n{seatNo}，≤32 字符（微信上限）。 */
class BarWxacodeSceneTest {

    @Test
    void composesShopTableCodeSeatFormat() {
        assertEquals("s1001cT1n3", BarWxacodeScene.compose(1001, "T1", 3));
        assertEquals("s1cA-9n0", BarWxacodeScene.compose(1, "A-9", 0));
        assertEquals("s99999999cTABLECODE16n9", BarWxacodeScene.compose(99999999, "TABLECODE16", 9));
    }

    @Test
    void seatZeroMeansAutoSelectAndStaysWithinWechatLimit() {
        String scene = BarWxacodeScene.compose(1001, "T1", 0);
        assertEquals("s1001cT1n0", scene);
        assertTrue(scene.length() <= BarWxacodeScene.MAX_LENGTH);
        assertTrue(BarWxacodeScene.SCAN_PAGE.length() > 0);
    }

    @Test
    void rejectsOutOfRangeSeatNoShopIdAndBlankTableCode() {
        assertThrows(IllegalArgumentException.class, () -> BarWxacodeScene.compose(1001, "T1", -1));
        assertThrows(IllegalArgumentException.class, () -> BarWxacodeScene.compose(1001, "T1", 10));
        assertThrows(IllegalArgumentException.class, () -> BarWxacodeScene.compose(0, "T1", 1));
        assertThrows(IllegalArgumentException.class, () -> BarWxacodeScene.compose(-1, "T1", 1));
        assertThrows(IllegalArgumentException.class, () -> BarWxacodeScene.compose(1001, null, 1));
        assertThrows(IllegalArgumentException.class, () -> BarWxacodeScene.compose(1001, "  ", 1));
        assertThrows(IllegalArgumentException.class, () -> BarWxacodeScene.compose(1001, "", 1));
    }

    @Test
    void rejectsSceneLongerThanWechatVisibleCharacterLimit() {
        // 16 字符桌码 + 超长 shopId：拼出的 scene 超过微信 32 字符上限，必须在组装处失败。
        assertThrows(IllegalArgumentException.class,
                () -> BarWxacodeScene.compose(Long.MAX_VALUE, "TABLECODE16CHARS", 9));
    }
}
