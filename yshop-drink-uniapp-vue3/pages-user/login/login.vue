<template>
	<layout>
		<uv-navbar
		  :fixed="false"
		  :title="title"
		  :bg-color="riverTheme.colors.ink"
		  :left-icon-color="riverTheme.colors.gold"
		  :title-style="{ color: riverTheme.colors.gold }"
		  left-arrow
		  @leftClick="$onClickLeft"
		/>
		<view class="login-page brand-page" :style="brandStyle(riverTheme)">
		<view class="login-page__form">
			<image class="login-page__logo" :src="riverTheme.assets.logo" mode="widthFix" />
			<view class="login-page__title">{{ riverTheme.copy.loginWelcome }}</view>
			<view class="login-page__benefits" role="group" aria-label="登录后可查看的账户功能">
				<view v-for="(label, index) in riverTheme.copy.loginBenefitLabels" :key="label" class="login-page__benefit">
					<view class="login-page__benefit-icon"><uv-icon :name="['integral', 'coupon', 'bag', 'star'][index] || 'star'" :color="riverTheme.colors.gold" size="23" /></view>
					<text class="login-page__benefit-label">{{ label }}</text>
				</view>
			</view>
			
			<!-- 短信通道未采购，登录走手机号快捷登录：短信表单整块隐藏（v-if="false"），
			     对应 methods（getCaptcha/submit/login 等）保留不删；后续采购短信服务后移除 v-if 即可恢复。 -->
			<view v-if="false">
			<input class="login-page__input" type="number" v-model="mobile" placeholder="请输入手机号" placeholder-style="color:#c3a794" />
			<view class="login-page__tips">未注册的手机号验证后自动创建账号</view>

			<view class="login-page__captcha-row">
				<view class="login-page__captcha-col">
					<input class="login-page__input" type="number" v-model="captcha" placeholder="请输入验证码" placeholder-style="color:#c3a794" />
				</view>
				<view class="login-page__captcha-col">
					<button
						class="login-page__btn login-page__btn--captcha"
						:class="{ 'login-page__btn--active': isCaptchaBtnActive }"
						@tap="getCaptcha"
					>
						{{captchaText}}
						<uv-code :seconds="seconds" @end="endCaptcha" @start="startCaptcha" ref="uCode" @change="changeCapcha"></uv-code>
					</button>
				</view>
			</view>
			
			<button @tap="submit" type="primary" class="login-page__btn login-page__btn--submit login-page__btn--active">登录</button>
			</view>

		</view>
		<view class="login-page__footer">
			<view class="login-page__oauth">
				<!-- #ifdef MP-WEIXIN -->
				<button type="primary" size="default" class="login-page__wechat-btn" open-type="getPhoneNumber" @getphonenumber="loginForWechatMini">
					手机号快捷登录
				</button>
				<!-- #endif -->
			</view>
			<view class="login-page__agreement" @tap="onChange">
				<view class="login-page__agreement-control" role="checkbox" :aria-checked="isChecked" aria-label="我已阅读并同意用户协议与隐私政策" @tap.stop="onChange"><view class="login-page__agreement-choice" :class="{ 'login-page__agreement-choice--checked': isChecked }" aria-hidden="true"><text v-if="isChecked">✓</text></view></view>
				<view class="login-page__agreement-copy">我已阅读并同意<text class="login-page__link" @tap.stop="serv(29,'用户协议')">《用户协议》</text>与<text class="login-page__link" @tap.stop="serv(30,'隐私政策')">《隐私政策》</text></view>
			</view>
		</view>
		<uv-toast ref="uToast"></uv-toast>
	</view>
	</layout>
</template>

<script setup>
import {
  ref,
  computed
} from 'vue'
import { onLoad,onShow } from '@dcloudio/uni-app'
import { useMainStore } from '@/store/store'
import { getWechatMiniLoginSession } from '@/utils/mini-login'
import {
  userLoginForWechatMini,
  smsSend,
  userLogin
} from '@/api/auth'
import { restoreAfterLogin } from '@/utils'
import * as util  from '@/utils/util'
import { mobile as testMobible } from '@/uni_modules/uv-ui-tools/libs/function/test'
import { riverTheme, brandStyle } from '@/config/brand-theme.js'
import { useBrandNavigation } from '@/composables/useBrandNavigation.js'
useBrandNavigation()
const main = useMainStore()
const title = ref('登录')
const mobile = ref('')
const captcha = ref('')
const captchaText = ref('获取验证码')	
const password = ref('')
const seconds = ref(60)
const isChecked = ref(false)
const openid = ref(main.openid)
const uToast = ref()
const uCode = ref()

const finishLogin = () => {
	// #030：登录成功立即回到 shell，由常驻欢迎弹层接管（原 2s 空等已删）
	restoreAfterLogin()
}

const isCaptchaBtnActive = computed(() => {
	return Boolean(mobile.value) && captchaText.value === '获取验证码';
});

// #020 店主口径：只有「本次登录刚刚自动注册的新会员」才询问一次头像昵称；
// 老会员再次登录一律不弹（即使此前跳过了资料设置）。newMember 由服务端权威判定。
const PHONE_LIKE_RE = /^1[3-9]\d{9}$/
const promptProfileIfNeeded = (loginResult) => {
	if (!loginResult || loginResult.newMember !== true) return
	const userInfo = loginResult.userInfo || {}
	const uid = userInfo.id
	if (!uid) return
	const nickname = typeof userInfo.nickname === 'string' ? userInfo.nickname.trim() : ''
	const avatar = typeof userInfo.avatar === 'string' ? userInfo.avatar.trim() : ''
	if (avatar && nickname && !PHONE_LIKE_RE.test(nickname)) return
	try {
		if (uni.getStorageSync(`river_profile_prompted:${uid}`)) return
	} catch (_error) {
		// 读不到记录时按未询问处理，由「我的」页弹窗再补记账
	}
	main.SET_PROFILE_PROMPT_AT(Date.now())
}

onShow(() => {
   
	// #ifdef MP-WEIXIN
	if(!openid.value){
		wechatMiniLogin();
	}
	
	// #endif
})


const wechatMiniLogin = () => {
	return getWechatMiniLoginSession().then(data => {
		// A user may finish an explicit login while the silent session request is pending.
		if (main.isLogin) return null
		if (!data) {
			main.SET_OPENID('')
			openid.value = ''
			return null
		}
		main.SET_OPENID(data.openId)
		openid.value = data.openId
		return data
	}).catch(() => {
		console.warn('[auth] 小程序静默登录失败')
		return null
	})
}



const loginForWechatMini = async (e) => {
	if (main.isLogin) return
	if(!isChecked.value){
		uToast.value.show({
			message: '请勾选下面协议',
			type: 'error'
		});
		return
	}
	const detail = e.detail || {}
	// #016 逐段打点（vConsole 可见；code/encryptedData 为一次性凭据，只记有无不记值）
	console.log('[login] getphonenumber detail:', JSON.stringify({
		errno: detail.errno, errMsg: detail.errMsg,
		hasCode: !!detail.code, hasEncryptedData: !!detail.encryptedData, hasIv: !!detail.iv,
	}))
	if (detail.errno === 1400001) {
		// 手机号快速验证组件体验额度/资源包用尽（平台半屏提示外的前端兜底）
		uToast.value.show({ message: '手机号验证次数已达上限（errno 1400001），请联系店家', type: 'error' })
		return
	}
	if (detail.errMsg && /:fail/.test(detail.errMsg)) {
		// 用户点了「拒绝」或组件调用失败——GOAL §3 要求授权取消单独给文案
		uToast.value.show({ message: '已取消手机号授权；如需登录请重新点击并允许', type: 'error' })
		return
	}
	if (detail.code) {
		// 2026-11-14 批次2：新版微信（基础库 2.21.2+）getphonenumber 只回调一次性 code，
		// encryptedData/iv 已停止下发——旧分支永远走不到导致「登录不进去」。code 5 分钟一次性，
		// 由服务端经 getuserphonenumber 换号；新方案无需 wx.login（官方文档）。
		// #016 修复：exchange 依赖 Redis verified session（10 分钟 TTL），强制先刷新 auth-session，
		// 不再依赖 openid.value 旧值判断——避免「会话过期→BAD2→登录未完成」循环。
		await wechatMiniLogin()
		if (main.isLogin) return
		const verifiedOpenId = typeof main.openid === 'string' ? main.openid.trim() : ''
		if (!verifiedOpenId) {
			console.log('[login] auth-session refresh failed, no openid')
			uToast.value.show({ message: '登录服务暂不可用（会话未建立），请稍后重试', type: 'error' })
			return
		}
		console.log('[login] submitting phoneCode exchange, openid-prefix:', verifiedOpenId.slice(0, 6))
		let data = null
		let exchangeErr = null
		try {
			data = await userLoginForWechatMini({
				openid: verifiedOpenId,
				phoneCode: detail.code
			})
		} catch (err) {
			data = null
			exchangeErr = err && (err.msg || err.errMsg || err.message) || null
		}
		console.log('[login] exchange response:', data ? (data.accessToken ? 'has-token' : 'no-token') : ('null/err:' + (exchangeErr || 'unknown')))
		// An explicit login may have completed while this request was pending.
		if (main.isLogin) return
		if (data && data.accessToken) {
			main.SET_MEMBER(data.userInfo);
			main.SET_TOKEN(data.accessToken);
			promptProfileIfNeeded(data);
			uToast.value.show({
				title: '登录成功',
				type: 'success'
			});
			finishLogin();
		} else {
			// code 已消费不可重放，刷新会话后提示用户重新点击取新 code
			main.SET_OPENID('')
			openid.value = ''
			await wechatMiniLogin()
			if (main.isLogin) return
			uToast.value.show({ message: openid.value
				? '手机号换取失败（code 已失效或后端异常），请重新点击手机号快捷登录'
				: '登录服务暂不可用（会话未建立），请稍后重试', type: 'error' })
		}
		return
	}
	if (detail.encryptedData && detail.iv) {
		// 旧方案兼容分支：encryptedData 与产生它的小程序会话绑定，禁止中途 wx.login 轮换会话密钥。
		const verifiedOpenId = typeof openid.value === 'string' ? openid.value.trim() : ''
		if (!verifiedOpenId) {
			await wechatMiniLogin()
			if (main.isLogin) return
			if (openid.value) {
				uToast.value.show({ message: '登录状态已刷新，请重新点击手机号快捷登录', type: 'error' })
			} else {
				uToast.value.show({ message: '登录服务暂不可用，请稍后重试', type: 'error' })
			}
			return
		}
		let data
		try {
			data = await userLoginForWechatMini({
				encryptedData: detail.encryptedData,
				iv: detail.iv,
				openid: verifiedOpenId
			})
		} catch (_) {
			data = null
		}
		// An explicit login may have completed while this request was pending.
		if (main.isLogin) return
		if (data && data.accessToken) {
			main.SET_MEMBER(data.userInfo);
			main.SET_TOKEN(data.accessToken);
			promptProfileIfNeeded(data);
			uToast.value.show({
				title: '登录成功',
				type: 'success'
			});
			finishLogin();
		} else {
			main.SET_OPENID('')
			openid.value = ''
			// Refresh only for the next user action. Never reuse this event's
			// encryptedData or iv with a newly rotated session key.
			await wechatMiniLogin()
			if (main.isLogin) return
			uToast.value.show({ message: openid.value
				? '登录状态已刷新，请重新点击手机号快捷登录'
				: '登录服务暂不可用，请稍后重试', type: 'error' })
		}
		return
	}
	// 既无 code 也无 encryptedData：用户拒绝授权或组件不可用
	uToast.value.show({ message: detail.errMsg && /:fail/.test(detail.errMsg)
		? '未授权手机号，登录未完成'
		: '未获取到手机号授权，请重试', type: 'error' })
}

const getCaptcha = async () => {
			
	if (testMobible(mobile.value) == false) {
		uToast.value.show({
			message: '手机号码格式不对',
			type: 'error'
		});
		return
	}
	
	let data = await smsSend({
		mobile: mobile.value,
		scene: 1
	});		
	if (data) {
		uCode.value.start();
		
	}
}

// 验证码开始计时	
const startCaptcha = () => {
	console.log('start')
}
// 验证码结束
const endCaptcha = () => {
	console.log('end')
	captchaText.value = '获取验证码';
}
const changeCapcha = (text)  => {
	console.log('change:' + text)
	captchaText.value = text;
}
// 提交
const submit = () => {
	
	if (testMobible(mobile.value) == false) {
		uToast.value.show({
			message: '手机号码格式不对',
			type: 'error'
		});
		return
	}
	
	if(!isChecked.value){
		uToast.value.show({
			message: '请勾选下面协议',
			type: 'error'
		});
		return
	}
	
	login()

}

// 登录
const login = async () => {
	let from = 'routine'
	// #ifdef H5
	from = 'h5'
	if(util.isWeixin()){
		from = 'wechat'
	}
	
	// #endif
	let data = await userLogin({
		mobile: mobile.value,
		code: captcha.value,
		from: from
	})
	if (data) {
		uni.setStorage({
			key: 'userinfo',
			data: data.userInfo
		});
		uni.setStorage({
			key: 'accessToken',
			data: data.accessToken
		});
		main.SET_MEMBER(data.userInfo);
		main.SET_TOKEN(data.accessToken);
		uToast.value.show({
			message: '登录成功',
			type: 'success'
		});
		finishLogin();
		// #030：头像昵称统一由 shell 常驻 MemberProfilePrompt（chooseAvatar 合规链路）接管；
		// 旧的微信头像双轨询问流程已删除（微信已废弃该接口，只会返回匿名灰头像）。
	}
}

const serv = (id,name) => {
	uni.navigateTo({
			url: '/pages-user/mine/content?id=' + id + '&name=' + name
	})
}

const onChange = () => {
	isChecked.value = !isChecked.value
}

</script>

<style lang="scss" scoped>
$login-content-width: 600rpx;
$login-title-size: 34rpx;
$login-title-margin-bottom: 100rpx;
$login-input-height: 100rpx;
$login-btn-font-size: 30rpx;
$login-btn-padding-y: 12rpx;
$login-submit-margin-top: 40rpx;
$login-oauth-padding: 0;
$login-wechat-btn-bg: var(--gold, #f1d99a);
$login-wechat-icon-width: 36rpx;
$login-wechat-icon-height: 30rpx;
$login-input-border: rgba(255, 255, 255, 0.18);

.login-page {
	--login-content-width: #{$login-content-width};
	--login-input-height: #{$login-input-height};
	--login-btn-font-size: #{$login-btn-font-size};

	background-color: var(--ink, #19090d);
	color: var(--gold, #f1d99a);
	font-size: $font-size-base;
	position: relative;
	box-sizing: border-box;
	min-height: calc(100vh - 88px);
	padding: 40rpx 48rpx max(40rpx, env(safe-area-inset-bottom));

	&__form {
		width: 100%;
		max-width: var(--brand-login-content-width, 420px);
		box-sizing: border-box;
		margin: 0 auto;
		padding-top: 40rpx;
	}

	&__logo {
		display: block;
		width: var(--brand-login-logo-width, 200px);
		max-width: 80%;
		margin: 0 auto;
		filter: var(--brand-logo-filter, none);
		mix-blend-mode: var(--brand-logo-blend, normal);
	}

	&__title {
		text-align: center;
		font-size: $login-title-size;
		font-weight: 500;
		padding-top: 72rpx;
		margin-bottom: 32rpx;
		line-height: 1.6;
		color: var(--gold, #f1d99a);
	}

	&__benefits {
		display: flex;
		padding: 44rpx 12rpx;
		border: 1px solid var(--line, #69412f);
		border-radius: var(--brand-login-benefit-radius, 14px);
		background: var(--subtle, #241116);
	}
	&__benefit { width: 25%; min-width: 0; text-align: center; }
	&__benefit-icon {
		display: flex;
		align-items: center;
		justify-content: center;
		width: 84rpx;
		height: 84rpx;
		margin: 0 auto 18rpx;
		border-radius: 50%;
		background: var(--raised, #351820);
	}
	&__benefit-label { font-size: 24rpx; line-height: 1.5; color: var(--muted, #c3a794); white-space: nowrap; }

	/* 输入框可见边界：描边 + 深色填充底（比 --ink 亮一档）+ 圆角；
	   聚焦态描边变品牌金（H5/App 支持 :focus；小程序 WXSS 不支持伪类，
	   短信表单恢复且需小程序聚焦反馈时改为 focus/blur 事件切 class） */
	&__input {
		text-align: left;
		height: var(--login-input-height);
		margin-bottom: 24rpx;
		padding: 0 24rpx;
		box-sizing: border-box;
		color: var(--gold, #f1d99a);
		background-color: var(--subtle, #241116);
		border: 1px solid $login-input-border;
		border-radius: 16rpx;
		transition: border-color 0.2s ease;

		&:focus {
			border-color: var(--gold, #f1d99a);
		}
	}

	&__tips {
		color: var(--muted, #c3a794);
		margin: 8rpx 0 64rpx;
	}

	&__captcha-row {
		display: flex;
		gap: 16rpx;
	}

	&__captcha-col {
		width: calc(50% - 8rpx);
		min-width: 0;
	}

	&__btn {
		height: var(--login-input-height);
		border: none;
		border-radius: 16rpx;
		font-size: var(--login-btn-font-size);
		padding: $login-btn-padding-y 0;
		background-color: var(--raised, #351820);
		color: var(--gold, #f1d99a);

		&::after {
			border: none;
		}

		&--active {
			background-color: var(--accent, #8f3225);
			color: var(--gold, #f1d99a);
		}

		&--submit {
			margin-top: $login-submit-margin-top;
		}
	}

	&__footer {
		width: 100%;
		max-width: var(--brand-login-content-width, 420px);
		margin: 144rpx auto 0;
	}

	&__oauth {
		padding: $login-oauth-padding 0 0;
	}

	/* 手机号快捷登录＝主按钮（视觉最强调）：品牌金底 + 墨色文字，深色页上对比最强 */
	&__wechat-btn {
		width: 100%;
		height: var(--login-input-height);
		min-height: 48px;
		padding: 0 24rpx;
		border-radius: var(--brand-login-button-radius, 999px) !important;
		display: flex;
		align-items: center;
		justify-content: center;
		text-align: center;
		background-color: $login-wechat-btn-bg !important;
		color: var(--ink, #19090d) !important;
		font-size: 32rpx;
		font-weight: 600;
		box-shadow: none;
		&::after { border: none; }

		image {
			width: $login-wechat-icon-width;
			height: $login-wechat-icon-height;
			margin-right: 10rpx;
			vertical-align: middle;
		}
	}

	&__agreement {
		display: flex;
		align-items: flex-start;
		justify-content: flex-start;
		gap: 0;
		min-height: 44px;
		margin-top: 8px;
		padding: 0;
		font-size: 24rpx;
		color: var(--muted, #c3a794);
		line-height: 22px;
	}
	&__agreement-control {
		display: flex; align-items: center; justify-content: center;
		width: 44px; height: 44px; flex-shrink: 0;
	}
	&__agreement-choice {
		display: flex; align-items: center; justify-content: center;
		box-sizing: border-box; width: 18px; height: 18px;
		flex-shrink: 0; border: 1px solid var(--copper, #b98550);
		border-radius: 50%; color: var(--ink, #19090d); font-size: 13px; line-height: 1;
		&--checked { background: var(--gold, #f1d99a); border-color: var(--gold, #f1d99a); }
	}

	&__agreement-copy {
		flex: 1;
		min-width: 0;
		padding: 11px 0;
		text-align: left;
	}

	&__link {
		white-space: nowrap;
		color: var(--gold, #f1d99a);
	}
}

@media (max-height: 700px) {
	.login-page { padding-top: 16rpx; }
	.login-page__form { padding-top: 16rpx; }
	.login-page__logo { width: 320rpx; }
	.login-page__title { padding-top: 40rpx; margin-bottom: 24rpx; }
	.login-page__benefits { padding: 32rpx 8rpx; }
	.login-page__footer { margin-top: 80rpx; }
}
</style>
