package co.yixiang.yshop.module.member.service.auth;

import cn.binarywang.wx.miniapp.api.impl.WxMaServiceImpl;
import cn.binarywang.wx.miniapp.bean.WxMaPhoneNumberInfo;
import cn.binarywang.wx.miniapp.config.impl.WxMaDefaultConfigImpl;
import org.junit.jupiter.api.Test;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WxMaPhoneCryptCompatibilityTest {

    @Test
    void actualWxJavaSdkDecryptsSyntheticPhoneAuthorizationPayload() throws Exception {
        String appId = "wx-synthetic-compat-fixture";
        byte[] sessionKey = new byte[16];
        byte[] iv = new byte[16];
        Arrays.fill(sessionKey, (byte) 0x42);
        Arrays.fill(iv, (byte) 0x2a);

        String encryptedPayload = "{\"phoneNumber\":\"synthetic-phone\","
                + "\"purePhoneNumber\":\"synthetic-phone\",\"countryCode\":\"fixture\","
                + "\"watermark\":{\"timestamp\":1,\"appid\":\"" + appId + "\"}}";
        Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(sessionKey, "AES"), new IvParameterSpec(iv));
        String encryptedData = Base64.getEncoder().encodeToString(
                cipher.doFinal(encryptedPayload.getBytes(StandardCharsets.UTF_8)));

        WxMaDefaultConfigImpl config = new WxMaDefaultConfigImpl();
        config.setAppid(appId);
        WxMaServiceImpl service = new WxMaServiceImpl();
        service.setWxMaConfig(config);
        WxMaPhoneNumberInfo phone = service.getUserService().getPhoneNoInfo(
                Base64.getEncoder().encodeToString(sessionKey), encryptedData,
                Base64.getEncoder().encodeToString(iv));

        assertEquals("synthetic-phone", phone.getPhoneNumber());
        assertEquals(appId, phone.getWatermark().getAppid());
    }
}
