package co.yixiang.yshop.module.member.service.auth;

import cn.binarywang.wx.miniapp.api.WxMaService;
import cn.binarywang.wx.miniapp.config.WxMaConfig;
import cn.hutool.core.util.StrUtil;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * Identifies the one mini program allowed to establish member login provenance.
 * The WxMaService itself is configured from the dedicated wx.miniapp properties,
 * never from the mutable SocialClient table.
 */
@Component
public class WechatMiniProgramLoginConfig {

    public static final String FORMAL_APP_ID = "wx834927bdc3a49fac";

    private final WxMaService wxMaService;
    private final boolean enabled;

    public WechatMiniProgramLoginConfig(WxMaService wxMaService,
            @Value("${yshop.member.wechat-miniapp.login-enabled:false}") boolean enabled) {
        this.wxMaService = wxMaService;
        this.enabled = enabled;
    }

    /**
     * Returns the configured formal AppID only when login is enabled and the
     * SDK instance contains its matching, non-empty secret. No credential is
     * included in an error or returned to a caller.
     */
    public String configuredAppId() {
        if (!enabled) return null;
        try {
            WxMaConfig config = wxMaService.getWxMaConfig();
            String secret = config == null ? null : config.getSecret();
            if (config == null || !FORMAL_APP_ID.equals(config.getAppid()) || !usableSecret(secret)) {
                return null;
            }
            return FORMAL_APP_ID;
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    public boolean isEnabled() {
        return enabled;
    }

    private static boolean usableSecret(String secret) {
        if (StrUtil.isBlank(secret)) return false;
        String value = secret.trim().toLowerCase(Locale.ROOT);
        return !(value.startsWith("${") || value.contains("${")
                || value.equals("changeme") || value.equals("your_app_secret")
                || value.equals("your-app-secret") || value.equals("replace-me"));
    }
}
