<template>
	<layout>
		<view class="content-page brand-page" :style="brandStyle(riverTheme)">
			<uv-navbar
			  :fixed="true"
			  :placeholder="true"
			  :title="title"
			  :bg-color="riverTheme.colors.ink"
			  :left-icon-color="riverTheme.colors.gold"
			  :title-style="{ color: riverTheme.colors.gold }"
			  left-arrow
			  @leftClick="$onClickLeft"
			/>
			<view class="mine-content">
				<scroll-view scroll-x class="mine-content__body">
					<rich-text class="mine-content__rich-text" :nodes="content"></rich-text>
				</scroll-view>
			</view>
		</view>
	</layout>
</template>

<script setup>
import {
  ref
} from 'vue'
import { onLoad,onShow} from '@dcloudio/uni-app'
import {
  mineServiceContent
} from '@/pages-user/api/user'
import { riverTheme, brandStyle } from '@/config/brand-theme.js'
import { useBrandNavigation } from '@/composables/useBrandNavigation.js'
useBrandNavigation()


const title = ref('内容')
const content = ref('')

onLoad((option) => {
	if (option.name) {
		title.value = option.name
	}
	if (option.id) {
		getContent(option.id);
	}
})
const getContent = async(id) => {
	let data = await mineServiceContent({id:id});
	if (data) {
		content.value = data.content;
	}
}


</script>

<style lang="scss" scoped>

.content-page {
	box-sizing: border-box;
	width: 100%;
	min-height: 100vh;
	overflow-x: hidden;
	background-color: var(--panel, #291018);
}

.mine-content {
	box-sizing: border-box;
	width: calc(100% - 40rpx);
	max-width: 100%;
	min-width: 0;
	margin: 24rpx 20rpx 40rpx;
	padding: 32rpx;
	border-radius: 12rpx;
	background-color: var(--reading-paper, #f8f1e6);
	color: var(--reading-ink, #301a17);
	line-height: 1.8;
	word-wrap: break-word;
	overflow-wrap: anywhere;
	word-break: break-word;

	&__body {
		box-sizing: border-box;
		width: 100%;
		max-width: 100%;
		min-width: 0;
		overflow-x: auto;
	}

	&__rich-text {
		display: block;
		width: 100%;
		max-width: 100%;
		min-width: 0;
	}

	:deep(img),
	:deep(image) {
		box-sizing: border-box;
		max-width: 100% !important;
		height: auto !important;
	}
}
</style>
