package co.yixiang.yshop.module.member.service.auth;

import cn.binarywang.wx.miniapp.api.WxMaService;
import cn.binarywang.wx.miniapp.config.WxMaConfig;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WechatMiniProgramLoginConfigTest {

    @Test
    void disabledByDefaultDoesNotInspectTheSdkConfig() {
        WxMaService service = mock(WxMaService.class);

        assertNull(new WechatMiniProgramLoginConfig(service, false).configuredAppId());

        verify(service, never()).getWxMaConfig();
    }

    @Test
    void onlyFormalAppIdWithResolvedSecretIsAccepted() {
        WxMaService service = mock(WxMaService.class);
        WxMaConfig config = mock(WxMaConfig.class);
        when(service.getWxMaConfig()).thenReturn(config);
        when(config.getAppid()).thenReturn(WechatMiniProgramLoginConfig.FORMAL_APP_ID);
        when(config.getSecret()).thenReturn("resolved-secret");

        assertEquals(WechatMiniProgramLoginConfig.FORMAL_APP_ID,
                new WechatMiniProgramLoginConfig(service, true).configuredAppId());

        when(config.getAppid()).thenReturn("wx-other-app");
        assertNull(new WechatMiniProgramLoginConfig(service, true).configuredAppId());
        when(config.getAppid()).thenReturn(WechatMiniProgramLoginConfig.FORMAL_APP_ID);
        when(config.getSecret()).thenReturn("${YSHOP_MP_APP_SECRET}");
        assertNull(new WechatMiniProgramLoginConfig(service, true).configuredAppId());
        when(config.getSecret()).thenReturn(" ");
        assertNull(new WechatMiniProgramLoginConfig(service, true).configuredAppId());
    }
}
