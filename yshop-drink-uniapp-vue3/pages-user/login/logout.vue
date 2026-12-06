<template>
	<!-- <layout> -->
		<uv-navbar
		  :fixed="false"
		  :title="title"
		  :bg-color="riverTheme.colors.ink"
		  :left-icon-color="riverTheme.colors.gold"
		  :title-style="{ color: riverTheme.colors.gold }"
		  left-arrow
		  @leftClick="$onClickLeft"
		/>
		<view class="logout-page brand-page" :style="brandStyle(riverTheme)">
			<image class="logout-page__logo" :src="riverTheme.assets.logo" mode="widthFix" />
			<button type="primary" size="default" class="logout-page__btn" @click="logout">
				确定退出登录
			</button>
			<uv-toast ref="uToast"></uv-toast>
		</view>
	<!-- </layout> -->
</template>

<script setup>
import {
  ref
} from 'vue'
import { useMainStore } from '@/store/store'
import { storeToRefs } from 'pinia'
import { riverTheme, brandStyle } from '@/config/brand-theme.js'
import { useBrandNavigation } from '@/composables/useBrandNavigation.js'
import { releaseCartOwnership } from '../../utils/bar-checkout.js'
import { VUE_APP_API_URL } from '../../config/index.js'
useBrandNavigation()
const main = useMainStore()
const { member,isLogin } = storeToRefs(main)
const uToast = ref()
const title = ref('退出')

const logout = () => {
	uni.removeStorageSync('userinfo');
	uni.removeStorageSync('accessToken');
	// #032：彻底清理登录链路状态（openid/引导记账/购物车归属），换号登录一次成功
	releaseCartOwnership({ apiScope: VUE_APP_API_URL || '' });
	main.SET_OPENID('');
	main.SET_PROFILE_PROMPT_AT(0);
	main.SET_MEMBER({});
	main.SET_TOKEN('');
	uToast.value.show({
		message: '已退出',
		type: 'success'
	});
	setTimeout(function() {
		uni.redirectTo({
			url: '/pages-user/login/login',
		})
	}, 1000);
}
	
</script>

<style lang="scss" scoped>
.logout-page {
	display: flex;
	min-height: calc(100vh - 44px);
	box-sizing: border-box;
	flex-direction: column;
	align-items: center;
	justify-content: center;
	gap: 64rpx;
	padding: 72rpx 48rpx;

	&__logo {
		width: 68%;
		max-width: 520rpx;
		filter: var(--brand-logo-filter, none);
		mix-blend-mode: var(--brand-logo-blend, normal);
	}

	&__btn {
		box-sizing: border-box;
		width: 100%;
		max-width: 600rpx;
		min-height: 88rpx;
		margin: 0;
		border-radius: var(--brand-button-radius, 10px);
	}
}
</style>
