package co.yixiang.yshop.module.member.api.user;

import co.yixiang.yshop.module.member.dal.dataobject.user.MemberUserDO;
import co.yixiang.yshop.module.member.dal.redis.order.MiniRedisDAO;
import co.yixiang.yshop.module.member.service.auth.WechatMiniProgramLoginConfig;
import co.yixiang.yshop.module.member.service.user.MemberUserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MemberUserApiImplWechatIdentityTest {

    private static final long UID = 91L;
    private static final String OPENID = "unit-test-openid";
    private final MemberUserService users = mock(MemberUserService.class);
    private final MiniRedisDAO redis = mock(MiniRedisDAO.class);
    private final WechatMiniProgramLoginConfig loginConfig = mock(WechatMiniProgramLoginConfig.class);
    private final MemberUserApiImpl api = new MemberUserApiImpl();

    @BeforeEach
    void injectDependencies() {
        ReflectionTestUtils.setField(api, "userService", users);
        ReflectionTestUtils.setField(api, "miniRedisDAO", redis);
        ReflectionTestUtils.setField(api, "miniProgramLoginConfig", loginConfig);
        when(loginConfig.configuredAppId()).thenReturn(WechatMiniProgramLoginConfig.FORMAL_APP_ID);
        MemberUserDO user = new MemberUserDO();
        user.setId(UID);
        user.setRoutineOpenid(OPENID);
        when(users.getUser(UID)).thenReturn(user);
    }

    @Test
    void onlyCurrentUserWithLiveAppBoundProofCanSupplyOpenIdToPayment() {
        when(redis.hasVerifiedOpenId(WechatMiniProgramLoginConfig.FORMAL_APP_ID, UID, OPENID)).thenReturn(true);

        assertEquals(OPENID, api.getVerifiedRoutineOpenId(UID));
        verify(redis).hasVerifiedOpenId(WechatMiniProgramLoginConfig.FORMAL_APP_ID, UID, OPENID);
    }

    @Test
    void legacyOrExpiredProofAndRedisFailureFailClosed() {
        assertNull(api.getVerifiedRoutineOpenId(UID));

        when(redis.hasVerifiedOpenId(WechatMiniProgramLoginConfig.FORMAL_APP_ID, UID, OPENID))
                .thenThrow(new IllegalStateException("redis unavailable"));
        assertNull(api.getVerifiedRoutineOpenId(UID));

        assertNull(api.getVerifiedRoutineOpenId(null));
    }

    @Test
    void anotherMemberIdCannotReuseThisMembersProof() {
        assertNull(api.getVerifiedRoutineOpenId(UID + 1));

        verify(redis, never()).hasVerifiedOpenId(WechatMiniProgramLoginConfig.FORMAL_APP_ID, UID + 1, OPENID);
    }
}
