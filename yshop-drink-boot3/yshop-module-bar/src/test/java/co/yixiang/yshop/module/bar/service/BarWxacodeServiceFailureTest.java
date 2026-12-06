package co.yixiang.yshop.module.bar.service;

import cn.binarywang.wx.miniapp.api.WxMaQrcodeService;
import cn.binarywang.wx.miniapp.api.WxMaService;
import co.yixiang.yshop.module.bar.dal.dataobject.BarTableDO;
import co.yixiang.yshop.module.bar.dal.mysql.BarTableMapper;
import co.yixiang.yshop.module.bar.enums.ErrorCodeConstants;
import co.yixiang.yshop.module.bar.service.engine.BarWxacodeScene;
import me.chanjar.weixin.common.error.WxError;
import me.chanjar.weixin.common.error.WxErrorException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.util.Base64;

import static co.yixiang.yshop.framework.test.core.util.AssertUtils.assertServiceException;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * WxMaService 可选依赖的失败分支（全 mock，不触真实微信 API）：
 * 未配置 → WXACODE_NOT_CONFIGURED；微信报错/空图 → WXACODE_GENERATE_FAILED。
 */
class BarWxacodeServiceFailureTest {

    @SuppressWarnings({"unchecked", "rawtypes"})
    private BarWxacodeService service(ObjectProvider provider, WxMaService wxMaService) {
        when(provider.getIfAvailable()).thenReturn(wxMaService);
        var tables = mock(BarTableMapper.class);
        var table = new BarTableDO();
        table.setId(1L);
        table.setShopId(1001L);
        table.setTableCode("T1");
        when(tables.selectById(1L)).thenReturn(table);
        return new BarWxacodeService(mock(BarAdmissionService.class), tables,
                mock(BarShopService.class), provider);
    }

    @Test
    void missingWxMaServiceBeanReportsClearConfigurationErrorInsteadOfStartupFailure() {
        @SuppressWarnings({"unchecked", "rawtypes"})
        ObjectProvider provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(null);
        var service = new BarWxacodeService(mock(BarAdmissionService.class), mock(BarTableMapper.class),
                mock(BarShopService.class), provider);
        assertServiceException(() -> service.admissionWxacode(1001L, 1L, 1),
                ErrorCodeConstants.WXACODE_NOT_CONFIGURED);
    }

    @Test
    void wechatApiFailureMapsToGenerateFailed() throws Exception {
        var wxMaService = mock(WxMaService.class);
        var qrcode = mock(WxMaQrcodeService.class);
        when(wxMaService.getQrcodeService()).thenReturn(qrcode);
        when(qrcode.createWxaCodeUnlimitBytes("s1001cT1n1", BarWxacodeScene.SCAN_PAGE,
                false, "release", 430, true, null, false))
                .thenThrow(new WxErrorException(WxError.builder().errorCode(-1).errorMsg("mock").build()));
        var service = service(mock(ObjectProvider.class), wxMaService);
        assertServiceException(() -> service.admissionWxacode(1001L, 1L, 1),
                ErrorCodeConstants.WXACODE_GENERATE_FAILED);
    }

    @Test
    void emptyPayloadMapsToGenerateFailed() throws Exception {
        var wxMaService = mock(WxMaService.class);
        var qrcode = mock(WxMaQrcodeService.class);
        when(wxMaService.getQrcodeService()).thenReturn(qrcode);
        when(qrcode.createWxaCodeUnlimitBytes("s1001cT1n1", BarWxacodeScene.SCAN_PAGE,
                false, "release", 430, true, null, false)).thenReturn(new byte[0]);
        var service = service(mock(ObjectProvider.class), wxMaService);
        assertServiceException(() -> service.admissionWxacode(1001L, 1L, 1),
                ErrorCodeConstants.WXACODE_GENERATE_FAILED);
    }

    @Test
    void happyPathReturnsBase64OfWechatPayload() throws Exception {
        var wxMaService = mock(WxMaService.class);
        var qrcode = mock(WxMaQrcodeService.class);
        when(wxMaService.getQrcodeService()).thenReturn(qrcode);
        when(qrcode.createWxaCodeUnlimitBytes("s1001cT1n1", BarWxacodeScene.SCAN_PAGE,
                false, "release", 430, true, null, false)).thenReturn(new byte[]{9, 8, 7});
        var service = service(mock(ObjectProvider.class), wxMaService);
        var vo = service.admissionWxacode(1001L, 1L, 1);
        assertEquals(Base64.getEncoder().encodeToString(new byte[]{9, 8, 7}), vo.imageBase64());
        assertEquals("s1001cT1n1", vo.scene());
        assertEquals(BarWxacodeScene.SCAN_PAGE, vo.page());
    }
}
