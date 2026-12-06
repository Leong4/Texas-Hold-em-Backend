<template>
	<uv-navbar
	  :fixed="false"
	  :title="title"
	  :bg-color="riverTheme.colors.ink"
	  :left-icon-color="riverTheme.colors.gold"
	  :title-style="{ color: riverTheme.colors.gold }"
	  left-arrow
	  @leftClick="$onClickLeft"
	/>
	<view class="userinfo-page brand-page d-flex flex-column" :style="brandStyle(riverTheme)">
		<view class="userinfo-page__form">
			<list-cell :hover="false" :bgcolor="riverTheme.colors.panel" :color="riverTheme.colors.gold">
				<view class="userinfo-page__field w-100 d-flex align-items-center">
					<view class="userinfo-page__label">头像</view>
					<view class="userinfo-page__input flex-fill">
						<view class="userinfo-page__field userinfo-page__field--relative w-100 d-flex align-items-center">
							<view class="userinfo-page__avatar-row d-flex align-items-center">
								<view class="mr-1">
									<uv-avatar :src="member.avatar" size="60"></uv-avatar>
								</view>
								<view v-if="!member.avatar" class="flex-1 userinfo-page__change-avatar">
									<button size='mini' open-type="chooseAvatar" @chooseavatar="chooseavatar" type="success">更改头像</button>
								</view>
							</view>
						</view>
					</view>
				</view>
				
			</list-cell>
			<list-cell :hover="false" :bgcolor="riverTheme.colors.panel" :color="riverTheme.colors.gold">
				<view class="userinfo-page__field w-100 d-flex align-items-center">
					<view class="userinfo-page__label">昵称</view>
					<view class="userinfo-page__input flex-fill">
						<input type="nickname" placeholder="请填写昵称" placeholder-class="text-color-assist font-size-base" 
						v-model="member.nickname">
					</view>
				</view>
			</list-cell>
			<list-cell :hover="false" :bgcolor="riverTheme.colors.panel" :color="riverTheme.colors.gold">
				<view class="userinfo-page__field w-100 d-flex align-items-center">
					<view class="userinfo-page__label">性别</view>
					<view class="userinfo-page__input flex-fill">
						<view class="userinfo-page__radio-group">
							<view
								class="userinfo-page__radio"
								:class="{ 'userinfo-page__radio--checked': member.gender == '0' }"
								@tap="member.gender=0"
							>先生</view>
							<view
								class="userinfo-page__radio"
								:class="{ 'userinfo-page__radio--checked': member.gender == '1' }"
								@tap="member.gender=1"
							>女士</view>
						</view>
					</view>
				</view>
			</list-cell>
			<list-cell :hover="false" :arrow="!member.birthday" :bgcolor="riverTheme.colors.panel" :color="riverTheme.colors.gold">
				<view class="userinfo-page__field w-100 d-flex align-items-center">
					<view class="userinfo-page__label">生日</view>
					<view class="userinfo-page__input flex-fill">
						<picker mode="date" :value="member.birthday" :start="startDate" :end="endDate" @change="handleDateChange">
							{{member.birthday ? member.birthday : '无'}}
						</picker>
					</view>
				</view>
			</list-cell>
			<list-cell :hover="false" last :bgcolor="riverTheme.colors.panel" :color="riverTheme.colors.gold">
				<view class="userinfo-page__field w-100 d-flex align-items-center">
					<view class="userinfo-page__label">加入时间</view>
					<view class="userinfo-page__input flex-fill">
						<input type="text" v-model="member.createTime" disabled>
					</view>
				</view>
			</list-cell>
		</view>
		<view class="userinfo-page__actions d-flex align-items-center just-content-center">
			<button type="primary" class="userinfo-page__save-btn" @tap="save">保存</button>
		</view>

	</view>
</template>

<script setup>
import {
  ref,
  computed
} from 'vue'
import { useMainStore } from '@/store/store'
import { storeToRefs } from 'pinia'
import { onLoad,onShow} from '@dcloudio/uni-app'
import { formatDateTime } from '@/utils/util'
import {
  userEdit
} from '@/pages-user/api/user'
import { VUE_APP_UPLOAD_URL } from '@/config';
import cookie from '@/utils/cookie'
import { handleLoginFailure } from '@/utils'
import { riverTheme, brandStyle } from '@/config/brand-theme.js'
import { useBrandNavigation } from '@/composables/useBrandNavigation.js'
useBrandNavigation()
const main = useMainStore()
const { openid, lang } = storeToRefs(main)

const title = ref('用户设置')
//const currentDate = ref('')
const date = ref('')
const member = ref({})

onLoad(() => {
	member.value = main.member;
	//this.$util
	member.value.createTime = formatDateTime(member.value.createTime);
})	
onShow(() => {
	date.value = getDate({format: true})
})

const startDate = computed(() => { 
	return getDate('start');
})
const endDate = computed(() => { 
	return getDate('end');
})

const showUploadError = (message) => {
	uni.showToast({
		title: message,
		icon: 'none',
		duration: 2000,
	})
}

const isUploadSessionCurrent = (token) => {
	try {
		return cookie.get('accessToken') === token
	} catch (_error) {
		return false
	}
}

const chooseavatar = (e) => {
	const uploadUrl = typeof VUE_APP_UPLOAD_URL === 'string' ? VUE_APP_UPLOAD_URL.trim() : ''
	const token = cookie.get('accessToken')
	if (!uploadUrl) {
		showUploadError('头像上传服务尚未配置')
		return
	}
	if (!token) {
		showUploadError('请先登录后上传头像')
		return
	}

	uni.uploadFile({
		url: uploadUrl,
		filePath: e.detail.avatarUrl,
		name: 'file',
		header: {
			Authorization: 'Bearer ' + token,
			lang: lang.value,
			'content-type': 'application/x-www-form-urlencoded;charset=UTF-8'
		},
		success(uploadFileResult){
			if (!isUploadSessionCurrent(token)) return
			const statusCode = Number(uploadFileResult && uploadFileResult.statusCode)
			if (!Number.isInteger(statusCode) || statusCode < 200 || statusCode >= 300) {
				if (statusCode === 401) handleLoginFailure()
				showUploadError(statusCode === 401 ? '登录已失效，请重新登录' : '头像上传失败，请稍后重试')
				return
			}

			let upload
			try {
				upload = typeof uploadFileResult.data === 'string'
					? JSON.parse(uploadFileResult.data)
					: uploadFileResult.data
			} catch (_error) {
				showUploadError('头像上传返回格式错误')
				return
			}

			const rawCode = upload && typeof upload === 'object' ? upload.code : undefined
			const code = typeof rawCode === 'number'
				? rawCode
				: typeof rawCode === 'string' && rawCode.trim() !== '' ? Number(rawCode) : NaN
			if (!upload || typeof upload !== 'object' || Array.isArray(upload) || !Number.isFinite(code)) {
				showUploadError('头像上传返回格式错误')
				return
			}
			if (code === 401 || code === 1004003004) {
				handleLoginFailure()
				showUploadError('登录已失效，请重新登录')
				return
			}
			if (code !== 0) {
				showUploadError(upload && upload.msg ? upload.msg : '头像上传失败')
				return
			}

			const avatarUrl = upload && typeof upload.data === 'string' ? upload.data.trim() : ''
			if (!avatarUrl) {
				showUploadError('头像上传返回格式错误')
				return
			}
			member.value.avatar = avatarUrl
		}, 
		fail(error){
			if (!isUploadSessionCurrent(token)) return
			if (Number(error && error.statusCode) === 401) {
				handleLoginFailure()
				showUploadError('登录已失效，请重新登录')
				return
			}
			showUploadError('网络请求失败，请稍后重试')
		}
	});
}
const getDate = (type) => {
	const date = new Date();
	let year = date.getFullYear();
	let month = date.getMonth() + 1;
	let day = date.getDate();

	if (type === 'start') {
		year = year - 60;
	} else if (type === 'end') {
		year = year + 2;
	}
	month = month > 9 ? month : '0' + month;;
	day = day > 9 ? day : '0' + day;
	return `${year}-${month}-${day}`;
}
const handleDateChange = (e) => {
	member.value.birthday = e.target.value
}
const save = async() => {
	let data = await userEdit({
		nickname: member.value.nickname,
		mobile: member.value.mobile,
		gender: member.value.gender,
		birthday: member.value.birthday,
		avatar: member.value.avatar
	});
	if (data) {
		const member2 = Object.assign(main.member, member.value)
		main.SET_MEMBER(member2)	
	}
	
}
	
</script>

<style lang="scss" scoped>
// 用户设置页局部 token（与 uni.scss 全局变量配合）
$userinfo-padding-y: 20rpx;
$userinfo-padding-x: $spacing-row-lg;
$userinfo-form-radius: 8rpx;
$userinfo-label-width: 160rpx;
$userinfo-radio-gap: 10rpx;
$userinfo-radio-padding-y: 10rpx;
$userinfo-radio-padding-x: 18rpx;
$userinfo-radio-border-width: 2rpx;
$userinfo-avatar-btn-height: 60rpx;
$userinfo-save-btn-width: 90%;
$userinfo-save-btn-radius: 50rem;

page {
	height: 100%;
}

.userinfo-page {
	--userinfo-padding-y: #{$userinfo-padding-y};
	--userinfo-padding-x: #{$userinfo-padding-x};
	--userinfo-label-width: #{$userinfo-label-width};
	--userinfo-radio-gap: #{$userinfo-radio-gap};
	--userinfo-avatar-btn-height: #{$userinfo-avatar-btn-height};
	--userinfo-save-btn-width: #{$userinfo-save-btn-width};

	padding: var(--userinfo-padding-y) var(--userinfo-padding-x);
	min-width: 0;

	&__form {
		border-radius: $userinfo-form-radius;
		min-width: 0;
	}

	&__field {
		width: 100%;
		min-width: 0;

		&--relative {
			position: relative;
		}
	}

	&__label {
		flex: 0 0 var(--userinfo-label-width);
		font-size: $font-size-base;
		line-height: 1.4;
		color: var(--muted, #c3a794);
	}

	&__input {
		min-width: 0;
		color: var(--gold, #f1d99a);

		input {
			min-width: 0;
			color: var(--gold, #f1d99a);
		}

		picker {
			display: flex;
			align-items: center;
			min-height: 88rpx;
		}
	}

	&__avatar-row {
		gap: 12rpx;
		min-width: 0;
		flex-wrap: wrap;
	}

	&__radio-group {
		display: flex;
		justify-content: flex-start;
		gap: var(--userinfo-radio-gap);
	}

	&__radio {
		box-sizing: border-box;
		min-width: 88rpx;
		min-height: 88rpx;
		display: flex;
		align-items: center;
		justify-content: center;
		padding: $userinfo-radio-padding-y $userinfo-radio-padding-x;
		border-radius: $border-radius-base;
		border: $userinfo-radio-border-width solid var(--line, #69412f);
		color: var(--muted, #c3a794);
		font-size: $font-size-base;

		&--checked {
			background-color: var(--accent, #8f3225);
			color: var(--gold, #f1d99a);
			border-color: var(--highlight, #d8883e);
		}
	}

	&__actions {
		flex: 0 0 auto;
		padding: 24rpx 0 32rpx;
	}

	&__save-btn {
		width: var(--userinfo-save-btn-width);
		min-height: 88rpx;
		border-radius: $userinfo-save-btn-radius !important;
		font-size: $font-size-lg;
	}

	&__change-avatar {
		display: flex;
		flex: 0 1 auto;
		align-items: center;
		min-width: 0;
		height: var(--userinfo-avatar-btn-height);

		button {
			box-sizing: border-box;
			max-width: 100%;
			padding-left: 12rpx;
			padding-right: 12rpx;
			white-space: normal;
			background-color: var(--accent, #8f3225);
			color: var(--gold, #f1d99a);
		}
	}
}

@media screen and (max-width: 360px) {
	.userinfo-page {
		--userinfo-padding-x: 20rpx;
		--userinfo-label-width: 124rpx;
		--userinfo-radio-gap: 8rpx;
	}

	.userinfo-page__radio {
		padding-right: 12rpx;
		padding-left: 12rpx;
	}
}
</style>
